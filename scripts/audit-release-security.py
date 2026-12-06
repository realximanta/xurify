#!/usr/bin/env python3
"""Report merged release manifest and resolved Maven runtime advisories.
No signing, secrets, personal data, or APK generation. Fail on incomplete evidence
or any untriaged vulnerability; a zero-result OSV scan is not a security guarantee.
"""
import json
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

A = "{http://schemas.android.com/apk/res/android}"
REPORT = Path("app/build/reports/security")
REPORT.mkdir(parents=True, exist_ok=True)
violations = []
manifests = sorted(Path("app/build/intermediates/merged_manifest/release").rglob("AndroidManifest.xml"))
if not manifests:
    manifests = sorted(Path("app/build/intermediates/merged_manifests/release").rglob("AndroidManifest.xml"))
if len(manifests) != 1:
    sys.exit("Expected exactly one merged release manifest; got " + repr(manifests))
root = ET.parse(manifests[0]).getroot()
app = root.find("application")
if app is None or app.get(A+"allowBackup") != "false" or app.get(A+"usesCleartextTraffic") != "false":
    violations.append("Missing backup/cleartext safeguards")
if app is None or app.get(A+"debuggable", "false") != "false":
    violations.append("Release manifest debuggable")
permissions = sorted({node.get(A+"name", "") for node in root if node.tag.startswith("uses-permission")})
for permission in permissions:
    if (permission in {
        "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.MANAGE_EXTERNAL_STORAGE", "android.permission.QUERY_ALL_PACKAGES",
        "android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.GET_ACCOUNTS",
        "android.permission.CAMERA", "android.permission.RECORD_AUDIO",
        "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION", "com.google.android.gms.permission.AD_ID",
        "android.permission.READ_CONTACTS"
    } or permission.startswith("android.permission.READ_MEDIA_")):
        violations.append("Unexpected permission: " + permission)

components = []
allowed = {"com.xurify.music.MainActivity", "com.xurify.music.playback.PlaybackService"}
if app is not None:
    for component in app:
        if component.tag not in {"activity", "activity-alias", "service", "receiver", "provider"}:
            continue
        name = component.get(A+"name", "")
        if name.startswith("."):
            name = "com.xurify.music" + name
        exported = component.get(A+"exported")
        if exported is None:
            exported = "true" if component.find("intent-filter") is not None else "false"
        permission = component.get(A+"permission", app.get(A+"permission", ""))
        components.append({"kind": component.tag, "name": name, "exported": exported, "permission": permission})
        if exported == "true" and not permission and name not in allowed:
            violations.append("Unexpected unprotected exported component: " + name)

manifest_report = {"source": str(manifests[0]), "permissions": permissions, "components": components, "violations": violations}
(REPORT/"manifest-audit.json").write_text(json.dumps(manifest_report, indent=2)+"\n")
print(json.dumps(manifest_report, indent=2))

coords = sorted(set((REPORT/"release-dependencies.txt").read_text().splitlines()))
if not coords:
    sys.exit("Empty dependency graph")
queries = []
for coord in coords:
    group, artifact, version = coord.split(":", 2)
    if not all((group, artifact, version)):
        sys.exit("Invalid coordinate")
    queries.append({"package": {"ecosystem": "Maven", "name": group+":"+artifact}, "version": version})

def batch_query(queries):
    data = json.dumps({"queries": queries}).encode()
    request = urllib.request.Request("https://api.osv.dev/v1/querybatch", data=data, headers={"Content-Type":"application/json"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                result = json.load(response)["results"]
            if len(result) != len(queries) or any(item.get("next_page_token") for item in result):
                raise ValueError("Incomplete or paginated OSV response; manual scan required")
            return result
        except (urllib.error.URLError, TimeoutError):
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)

findings = []
for offset in range(0, len(queries), 50):
    batch = batch_query(queries[offset:offset+50])
    for coord, result in zip(coords[offset:offset+50], batch):
        for vuln in result.get("vulns", []):
            findings.append({"coordinate": coord, "id": vuln["id"], "modified": vuln.get("modified")})
report = {"scanner": "OSV querybatch / Maven", "coordinates": len(coords), "findings": findings}
(REPORT/"osv-audit.json").write_text(json.dumps(report, indent=2)+"\n")
print(json.dumps(report, indent=2))
if violations or findings:
    sys.exit("Security review required: inspect manifest violations and every dependency advisory")
