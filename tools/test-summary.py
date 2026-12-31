"""Collect only test names and outcomes, omitting stdout, stack traces and fixture data."""
import json
from pathlib import Path
import subprocess
import sys
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parent.parent
project = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else root
summary = {"revision": subprocess.check_output(
    ["git", "-c", f"safe.directory={project.as_posix()}", "rev-parse", "HEAD"],
    cwd=project, text=True
).strip(), "modules": {}}
for module, task in [("protocol", "test"), ("ts3j", "test"), ("app", "testDebugUnitTest")]:
    source = project / module / "build" / "test-results" / task
    cases = []
    counts = dict(passed=0, skipped=0, failure=0, error=0)
    for report in sorted(source.glob("TEST-*.xml")):
        for case in ET.parse(report).getroot().findall("testcase"):
            status = next((child.tag for child in case if child.tag in counts), "passed")
            counts[status] += 1
            cases.append(dict(name=case.get("classname") + "." + case.get("name"), status=status))
    if not cases:
        raise SystemExit(f"Missing test results in {source}")
    summary["modules"][module] = dict(counts=counts, cases=cases)

print(json.dumps(summary, indent=2, ensure_ascii=True))
