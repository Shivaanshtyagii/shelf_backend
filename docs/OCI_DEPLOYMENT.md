# Deploy Shelf on one OCI VM

Shelf runs as two native Linux services behind Caddy. The public URL is `https://shelfhub.in`. Next.js talks to Spring on localhost. Production uses a separate Neon PostgreSQL and Auth project, with R2 storage and ClamAV configured when uploads are ready.

## 1. Prepare the server

Use an Always Free Ampere A1 VM in the OCI tenancy's home region if the shape has capacity. Use a supported Ubuntu Arm64 image and a public IPv4 address. In OCI and the guest firewall, allow TCP 80 and 443 and restrict SSH on TCP 22 to your administrative source IP. Keep ports 3000 and 8080 on loopback. Use an SSH key and confirm the server fingerprint before the first connection.

Install a system-wide Node.js LTS release supported by the frontend, Java 21, Maven if building the JAR on the VM, and Caddy. The unit files use `/usr/local/bin/node` and `/usr/bin/java`. Confirm both paths and the installed versions before enabling the services.

## 2. Build and configure the apps

Create separate system users and groups named `shelf-api` and `shelf-web`. Use a deployment user to build releases. Keep source checkouts and Git credentials with that user. The service users need read access to their releases. Give `shelf-web` write access to its Next.js cache directory if the deployment uses runtime caching.

1. In the backend checkout, run `mvn -B -DskipTests package` for a revision that passed CI. Install the executable JAR as `/opt/shelf/backend/shelf-api.jar` and copy [shelf-api.service](../deploy/oci/shelf-api.service) to `/etc/systemd/system/`.
2. In the frontend release directory at `/opt/shelf/frontend`, run `npm ci` and `NEXT_PUBLIC_SHELF_NEON_AUTH=true npm run build`. Copy `deploy/oci/shelf-web.service` from the frontend repository to `/etc/systemd/system/`.
3. Create root-owned `/etc/shelf/api.env` and `/etc/shelf/web.env` with permissions `0600`. Enter production values on the VM or using an approved secrets store. Use the production Neon project for both apps.

| File | Required configuration |
| --- | --- |
| `api.env` | `SPRING_PROFILES_ACTIVE=neon,prod`, `SHELF_WEB_ORIGIN=https://shelfhub.in`, pooled `SHELF_DB_URL`, `SHELF_DB_USER`, `SHELF_DB_PASSWORD`, direct `SHELF_DB_DIRECT_URL`, `SHELF_DB_DIRECT_USER`, `SHELF_DB_DIRECT_PASSWORD`, `SHELF_AUTH_BASE_URL`, and `SHELF_AUTH_JWKS_URL` |
| `web.env` | `NEXT_PUBLIC_SHELF_NEON_AUTH=true`, `SHELF_WEB_ORIGIN=https://shelfhub.in`, `SHELF_API_ORIGIN=http://127.0.0.1:8080`, `NEON_AUTH_BASE_URL`, and a generated `NEON_AUTH_COOKIE_SECRET` |

Generate the cookie secret with `openssl rand -base64 32`. Use certificate-verified PostgreSQL JDBC URLs. Configure `https://shelfhub.in` as a production Neon Auth trusted origin and verify signup delivery with the production SMTP provider. Keep `SHELF_ASSETS_ENABLED=false` until private R2 and a reachable scanner are ready.

Load the units with `sudo systemctl daemon-reload` and start them with `sudo systemctl enable --now shelf-api shelf-web`. Verify both `http://127.0.0.1:8080/api/health` and `http://127.0.0.1:8080/api/explore` before publishing DNS. The Explore request verifies database access. Check each service's journal if startup fails.

## 3. Connect DNS and HTTPS

Keep Hostinger as the registrar. Review its current DNS records and preserve any active MX and TXT records before delegating the domain to Cloudflare. Add the domain as a Cloudflare Free zone and use the two nameservers assigned to that zone in Hostinger. Add an apex A record for the VM and a `www` CNAME for the apex. Follow Cloudflare's DNSSEC transition instructions if the existing domain has a DS record. [Cloudflare full DNS setup](https://developers.cloudflare.com/dns/zone-setups/full-setup/setup/)

Start with both web records set to DNS only. Install the frontend repository's `deploy/oci/Caddyfile` as `/etc/caddy/Caddyfile`. Validate it with `caddy validate --config /etc/caddy/Caddyfile` and reload Caddy. Once both hostnames work over HTTPS and `www` redirects to the apex, set Cloudflare TLS mode to Full (strict) and enable proxying. Cache public static assets and bypass caching on `/api/*` and `/account/*`. [Caddy automatic HTTPS](https://caddyserver.com/docs/automatic-https) · [Cloudflare Full (strict)](https://developers.cloudflare.com/ssl/origin-configuration/ssl-modes/full-strict/)

## 4. Verify the launch

Check HTTPS, the `www` redirect, and Explore on the live domain. Test signup, email verification, sign-in, profile loading and sign-out in a fresh browser. Verify that the auth and profile APIs bypass the CDN cache. Enable uploads only after confirming that the private scanner and storage are ready, then test upload and authorized retrieval with a sample PDF. Keep the last working application artifacts for rollback and confirm migration compatibility before redeploying an older JAR.

## 5. Enable automatic deployment from GitHub

Both public GitHub repos build on pull requests and pushes to `main`. A successful push publishes a commit-named package to the repo's `oci-builds` prerelease. GitHub retains the five most recent packages per repo. The VM checks the latest push run and branch SHA, verifies the package digest, starts the corresponding service, and checks it on loopback. It restores the previous service configuration if startup or the checks fail. This rolls back application code. Any Flyway migrations already applied remain in the database, so use backward-compatible migrations.

Install the deployment script and systemd units from the backend checkout on the OCI VM as an administrator.

```sh
sudo install -d -m 755 /usr/local/lib/shelf
sudo install -m 644 deploy/oci/deploy-from-github.py /usr/local/lib/shelf/
sudo install -m 644 deploy/oci/shelf-deploy@.service deploy/oci/shelf-deploy@.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now shelf-deploy@frontend.timer shelf-deploy@backend.timer
```

The timers need outbound HTTPS access to GitHub and its release asset storage. Production environment files stay on the VM. Keep repository visibility public for this configuration and use a separate read-only credential if you later switch to private repositories.

Check GitHub Actions for build failures and the VM journal for deployment failures. The `current` symlink records each app's last healthy commit. Rerunning a successful GitHub workflow creates a new attempt if the same release previously failed on the VM.

```sh
sudo systemctl start shelf-deploy@frontend.service shelf-deploy@backend.service
sudo journalctl -u shelf-deploy@frontend.service -u shelf-deploy@backend.service -n 60
readlink /opt/shelf/releases/{frontend,backend}/current
```
