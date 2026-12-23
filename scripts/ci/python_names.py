#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
"""Names what cannot work in any tracked Python file, without running one.

A Python file that parses can still be unable to run: when the SpecGraph Foundry was split into
smaller files, eight of them kept using names that had stayed behind, and its server could not
start for four months. This is the same check ATROPOS holds the programs it writes to.
"""
import importlib.util
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CHECK = ROOT / "src/main/resources/atropos/python/source_check.py"


def check():
    spec = importlib.util.spec_from_file_location("source_check", CHECK)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def main():
    faults = check().faults
    listed = subprocess.run(["git", "-C", str(ROOT), "ls-files", "-z", "*.py"], capture_output=True, text=True, check=True)
    files = [name for name in listed.stdout.split("\0") if name]
    found = [(name, line, fault) for name in files for line, fault in faults((ROOT / name).read_text(encoding="utf-8"), False, set())]
    for name, line, fault in found:
        print(f"::error file={name},line={line}::{fault}")
    print(f"python names: {len(files)} files, {len(found)} fault(s)")
    return 1 if found or not files else 0


if __name__ == "__main__":
    sys.exit(main())
