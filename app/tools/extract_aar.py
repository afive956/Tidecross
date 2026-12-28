"""Extract classes.jar from the pinned libxposed API AAR after its SHA-256 was verified."""
from pathlib import Path
import sys
import zipfile

if len(sys.argv) != 3:
    raise SystemExit("usage: extract_aar.py api.aar output-classes.jar")
aar, target = map(Path, sys.argv[1:])
target.parent.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(aar) as archive:
    target.write_bytes(archive.read("classes.jar"))
print(f"extracted {target}")
