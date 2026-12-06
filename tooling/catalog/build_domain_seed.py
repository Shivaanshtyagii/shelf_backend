"""Print SQL seed rows from Hipo and VarthanV JSON files, using the bundled AISHE snapshot."""
import csv
import gzip
import json
import re
import sys
from collections import defaultdict
from pathlib import Path


def name_key(name):
    return " ".join(re.findall(r"\w+", name.casefold()))


def load_json(path):
    with open(path, encoding="utf-8") as source:
        return json.load(source)


names = defaultdict(set)
places = {}
campus_names = defaultdict(set)


def index_name(name, code):
    names[name_key(name)].add(code)
    # Location-qualified campuses can make an otherwise unique short name ambiguous.
    campus_names[name_key(name.split(",")[0])].add(code)

catalog = Path(__file__).resolve().parents[2] / "src/main/resources/catalog/aishe.tsv.gz"
with gzip.open(catalog, "rt", encoding="utf-8") as snapshot:
    for code, name, district, state in csv.reader(snapshot, delimiter="\t"):
        places[code] = {name_key(state), name_key(district)}
        index_name(name, code)

for row in load_json(sys.argv[2]):
    for field in ("college", "university"):
        match = re.fullmatch(r"(.*?)\s*\(Id: ([CU]-\d+)\)", row.get(field) or "")
        if match and match[2] in places:
            index_name(match[1], match[2])

domains = defaultdict(set)
for row in load_json(sys.argv[1]):
    if row["alpha_two_code"] == "IN":
        for domain in row["domains"]:
            domain = domain.lower()
            if re.fullmatch(r"[a-z0-9-]+(?:\.[a-z0-9-]+)+", domain):
                domains[domain].add((name_key(row["name"]), name_key(row.get("state-province") or "")))

rows = []
for domain, institutions in sorted(domains.items()):
    if len(institutions) == 1:
        name, location = next(iter(institutions))
        candidates = names[name] | campus_names[name]
        if location:
            candidates = {code for code in candidates if location in places[code]}
        if len(candidates) == 1:
            code = next(iter(candidates))
            if code in names[name]:
                rows.append(f" ('{domain}', '{code}', 'HIPO')")
print("insert into institutions.college_domain(domain, code, source) values")
print(",\n".join(rows) + "\non conflict (domain) do nothing;")
