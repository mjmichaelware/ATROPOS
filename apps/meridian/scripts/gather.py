"""Package public source only. Keep data, credentials and compiled files outside the archive."""
import argparse
from pathlib import Path
import shutil
import subprocess
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[1]
PUBLIC = """README.md
.gitignore
__main__.py
drizzle/schema.sql
scripts/assemble.mjs
scripts/build.sh
scripts/gather.py
scripts/validate-artifact.mjs
src/attention/craft.js
src/attention/horizon.js
src/attention/parallels.js
src/attention/practice.js
src/attention/present.js
src/attention/response.js
src/form/appearance.css
src/form/entry.html
src/form/horizon.b64
src/form/order.json
src/form/questions.js
src/form/seal.svg
src/form/signs-LICENSE.txt
src/form/signs.js
src/form/signs.json
src/memory/beginnings.json
src/memory/continuity.js
src/memory/sources.js
src/memory/witness.js
src/threshold/channels.js
src/threshold/channels.json
src/threshold/choices.js
src/threshold/keeper.js
tests/continuity.py
tests/discernment.mjs""".splitlines()


def gather(target, license_path):
    paths = {key: ROOT / key for key in PUBLIC}
    paths["LICENSE"] = license_path
    for name, path in paths.items():
        if path.is_symlink() or not path.is_file():
            raise ValueError("Missing regular file " + name)
    with ZipFile(target, mode="x", compression=ZIP_DEFLATED, compresslevel=9) as package:
        for key, path in paths.items():
            package.write(path, key)
    if target.parent == Path.home() / "storage" / "downloads" and shutil.which("termux-media-scan"):
        subprocess.run(["termux-media-scan", str(target)], check=False, timeout=30)
    print(target)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Gather a runnable copy of Meridian")
    parser.add_argument("--output", type=Path, default=Path.home() / "storage/downloads/Meridian-Termux.zip")
    parser.add_argument("--license", type=Path,
                        default=ROOT / "LICENSE" if (ROOT / "LICENSE").exists() else ROOT.parents[1] / "LICENSE")
    args = parser.parse_args()
    gather(args.output, args.license)
