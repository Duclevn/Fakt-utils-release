"""Checks every Maven library of a CycloneDX SBOM against osv.dev and fails on high or critical vulnerabilities.

Usage: osv-audit.py <bom.json> <accepted file> <report file>
Only public library names and versions are sent. The accepted file holds one reviewed vulnerability id per line;
text after # is the reason and the review date.
"""
import json
import sys
import urllib.request

API = "https://api.osv.dev/v1/"


def load(path, body=None):
    data = None if body is None else json.dumps(body).encode()
    request = urllib.request.Request(API + path, data, {"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response)


def main(bom_file, accepted_file, report_file):
    with open(bom_file, encoding="utf-8") as source:
        components = json.load(source)["components"]
    purls = sorted({c["purl"].split("?")[0] for c in components
                    if c.get("purl", "").startswith("pkg:maven/") and "/com.facturxutils/" not in c["purl"]})
    if not purls:
        sys.exit("The SBOM lists no Maven library")
    with open(accepted_file, encoding="utf-8") as source:
        accepted = {line.split("#")[0].strip() for line in source} - {""}
    results = load("querybatch", {"queries": [{"package": {"purl": purl}} for purl in purls]})["results"]
    if len(results) != len(purls):
        sys.exit("osv.dev did not answer for every library")
    lines, blocking = [f"{len(purls)} libraries checked against osv.dev"], 0
    for purl, result in zip(purls, results):
        for found in result.get("vulns", []):
            entry = load("vulns/" + found["id"])
            ids = {entry["id"], *entry.get("aliases", [])}
            # An entry without a rating counts as high until someone has read it.
            severity = str(entry.get("database_specific", {}).get("severity", "UNRATED")).upper()
            known = bool(ids & accepted)
            stops = not known and severity not in ("LOW", "MODERATE", "MEDIUM")
            blocking += stops
            lines.append(f"{'FAIL' if stops else 'accepted' if known else 'note'}  {severity}  {purl}  "
                         f"{', '.join(sorted(ids))}  {entry.get('summary', '')}")
    lines.append(f"{len(lines) - 1} known vulnerabilities, {blocking} blocking")
    report = "\n".join(lines)
    print(report)
    with open(report_file, "w", encoding="utf-8") as target:
        target.write(report + "\n")
    return 1 if blocking else 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:4]))
