"""Assemble aapt2 output + DEX + Xposed metadata without pulling in third-party ZIP tools."""
from pathlib import Path
import sys
import zipfile

if len(sys.argv) != 5:
    raise SystemExit("usage: package_apk.py resources.apk classes.dex metadata_resource_dir output.unsigned.apk")

resources, dex, metadata, output = map(Path, sys.argv[1:])
with zipfile.ZipFile(resources, "r") as src, zipfile.ZipFile(output, "w") as out:
    for item in src.infolist():
        if item.is_dir():
            continue
        out.writestr(item.filename, src.read(item.filename))
    out.write(dex, "classes.dex")
    for path in sorted(metadata.rglob("*")):
        if path.is_file():
            out.write(path, path.relative_to(metadata).as_posix())
print(f"packaged {output}")
