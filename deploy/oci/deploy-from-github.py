#!/usr/bin/env python3
"""Install a successful Shelf main build on the OCI host."""

import hashlib
import json
import logging
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import time
from urllib.request import Request, urlopen
import zipfile

ROOT = Path("/opt/shelf/releases")
GITHUB = "https://api.github.com/repos/Shivaanshtyagii"
SITE = "shelfhub.in"
APPS = {
    "frontend": ("shelf-web", "tar.gz", ("3000/", "3000/api/shelf/explore")),
    "backend": ("shelf-api", "jar", ("8080/api/health", "8080/api/explore")),
}


def github_json(url):
    request = Request(url, headers={
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
    })
    with urlopen(request, timeout=15) as response:
        return json.load(response)


def download(root, repo, name, asset):
    archive = root / name
    url = f"https://github.com/Shivaanshtyagii/{repo}/releases/download/oci-builds/{name}"
    digest = hashlib.sha256()
    size = 0
    with urlopen(url, timeout=30) as response, archive.open("wb") as output:
        while chunk := response.read(1024 * 1024):
            size += len(chunk)
            if size > asset["size"]:
                raise ValueError("Release asset is larger than expected")
            digest.update(chunk)
            output.write(chunk)
    if size != asset["size"] or f"sha256:{digest.hexdigest()}" != asset["digest"]:
        raise ValueError("Release asset did not match the GitHub checksum")
    return archive


def prepare_release(app, root, repo, name, asset):
    with tempfile.TemporaryDirectory(dir=root.parent) as temporary:
        stage = Path(temporary)
        archive = download(stage, repo, name, asset)
        payload = stage / "payload"
        payload.mkdir(mode=0o755)
        if app == "frontend":
            with tarfile.open(archive, "r:gz") as bundle:
                bundle.extractall(payload, filter="data")
            (payload / "server.js").resolve(strict=True).relative_to(payload)
            cache = payload / ".next" / "cache"
            cache.mkdir(exist_ok=True)
            cache.resolve(strict=True).relative_to(payload)
            shutil.chown(cache, user="shelf-web", group="shelf-web")
        else:
            with zipfile.ZipFile(archive) as jar:
                if "BOOT-INF/classes/com/shelf/api/ShelfApiApplication.class" not in jar.namelist():
                    raise ValueError("Release asset is missing the Spring Boot application")
            archive.rename(payload / "shelf-api.jar")
        payload.rename(root)


def override(app, release):
    if app == "frontend":
        command = f"/usr/local/bin/node {release}/server.js"
        extra = "Environment=HOSTNAME=127.0.0.1 PORT=3000\n"
    else:
        command = (f"/usr/bin/java -jar {release}/shelf-api.jar "
                   "--server.address=127.0.0.1 --server.port=8080")
        extra = ""
    return f"[Service]\nWorkingDirectory={release}\n{extra}ExecStart=\nExecStart={command}\n"


def atomic_write(path, value):
    temporary = path.with_suffix(".tmp")
    temporary.write_text(value)
    temporary.replace(path)


def restart(service):
    subprocess.run(["systemctl", "daemon-reload"], check=True, timeout=20)
    subprocess.run(["systemctl", "restart", service], check=True, timeout=35)


def wait_until_healthy(endpoints):
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        try:
            for endpoint in endpoints:
                request = Request(f"http://127.0.0.1:{endpoint}", headers={"Host": SITE})
                with urlopen(request, timeout=8) as response:
                    if "/api/" in endpoint:
                        json.load(response)
            return
        except (OSError, ValueError):
            time.sleep(3)
    raise RuntimeError("Service health checks timed out")


def activate(app, service, endpoints, release, failed_attempt, attempt):
    dropin = Path(f"/etc/systemd/system/{service}.service.d/90-oci-release.conf")
    dropin.parent.mkdir(mode=0o755, exist_ok=True)
    previous = dropin.read_text() if dropin.exists() else None
    atomic_write(dropin, override(app, release))
    try:
        restart(service)
        wait_until_healthy(endpoints)
    except Exception:
        logging.exception("Release failed health checks. Restoring the prior release")
        if previous is None:
            dropin.unlink()
        else:
            atomic_write(dropin, previous)
        restart(service)
        wait_until_healthy(endpoints)
        atomic_write(failed_attempt, attempt)
        raise


def deploy(app):
    service, extension, endpoints = APPS[app]
    releases = ROOT / app
    releases.mkdir(mode=0o755, parents=True, exist_ok=True)
    repo = f"shelf_{app}"
    api = f"{GITHUB}/{repo}"
    runs = github_json(f"{api}/actions/workflows/ci.yml/runs?branch=main&event=push&per_page=1")
    if not runs["workflow_runs"]:
        return
    run = runs["workflow_runs"][0]
    if run["conclusion"] != "success":
        return

    commit = run["head_sha"]
    if not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise ValueError("Invalid GitHub commit SHA")
    current = releases / "current"
    failed_attempt = releases / "failed-attempt"
    attempt = f'{run["id"]}:{run["run_attempt"]}'
    if current.is_symlink() and current.readlink() == Path(commit):
        return
    if failed_attempt.exists() and failed_attempt.read_text() == attempt:
        return
    if github_json(f"{api}/branches/main")["commit"]["sha"] != commit:
        return

    name = f"{app}-{commit}.{extension}"
    assets = github_json(f"{api}/releases/tags/oci-builds")["assets"]
    asset = next((entry for entry in assets if entry["name"] == name), None)
    if asset is None or not re.fullmatch(r"sha256:[0-9a-f]{64}", asset.get("digest") or ""):
        raise ValueError("The successful workflow has no verifiable release asset")

    release = releases / commit
    if not release.exists():
        prepare_release(app, release, repo, name, asset)
    activate(app, service, endpoints, release, failed_attempt, attempt)
    previous = current.readlink() if current.is_symlink() else None
    pending = releases / "current.next"
    pending.unlink(missing_ok=True)
    pending.symlink_to(commit)
    pending.replace(current)
    logging.info("%s is healthy on %s", service, commit)

    for path in releases.iterdir():
        if re.fullmatch(r"[0-9a-f]{40}", path.name) and path.name != commit and Path(path.name) != previous:
            shutil.rmtree(path)


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(message)s")
    if len(sys.argv) != 2 or sys.argv[1] not in APPS:
        sys.exit("Usage: deploy-from-github.py frontend|backend")
    deploy(sys.argv[1])
