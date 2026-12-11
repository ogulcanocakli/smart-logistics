#!/usr/bin/env python3
"""Surefire/Failsafe raporlarindan basarisiz testleri GitHub Actions annotation'i ve ozet olarak yazar.
Log indirmek kimlik gerektirir; annotation'lar ise Checks API'de herkese aciktir ve tani koymayi hizlandirir."""
import glob, os, sys
import xml.etree.ElementTree as ET

failures = []
for path in glob.glob("backend/**/target/surefire-reports/TEST-*.xml", recursive=True) + \
            glob.glob("backend/**/target/failsafe-reports/TEST-*.xml", recursive=True):
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError:
        continue
    module = path.split("/target/")[0].split("/")[-1]
    for case in root.iter("testcase"):
        for kind in ("failure", "error"):
            node = case.find(kind)
            if node is not None:
                msg = (node.get("message") or node.text or "").strip().splitlines()
                failures.append((module, case.get("classname"), case.get("name"), kind, msg[0][:300] if msg else ""))

for module, cls, name, kind, msg in failures:
    print(f"::error title={module}: {cls.split('.')[-1]}#{name} ({kind})::{msg}".replace("\n", " "))

summary = os.environ.get("GITHUB_STEP_SUMMARY")
if summary:
    with open(summary, "a", encoding="utf-8") as f:
        f.write(f"### Failing tests ({len(failures)})\n\n")
        for module, cls, name, kind, msg in failures:
            f.write(f"- **{module}** `{cls}#{name}` ({kind}): {msg}\n")
print(f"{len(failures)} failing test case(s)")
sys.exit(0)
