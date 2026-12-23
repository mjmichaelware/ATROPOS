#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
"""Names every address the web app calls that no server of this repository answers.

The web app once called about ten engine addresses that did not exist, and its pages filled the
gap with invented values. Addresses are compared by path; what a page does with the answer is for
the web app's own tests.
"""
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WEB = "apps/web/src/"
FOUNDRY = "apps/specgraph-foundry/openapi/specgraph-v1.yaml"
GENERATED = WEB + "lib/api/generated.ts"

# Loaded by no page. Its addresses were never built; whether it is removed is the owner's decision.
UNUSED = {WEB + "lib/specgraph/client.ts"}

ROUTE = re.compile(r'HttpRoute\(\s*"[A-Z]+",\s*(?:"([^"]+)"|(\w+))')
CONSTANT = re.compile(r'const val (\w+) = "(/v1/[^"]+)"')
COMPARED = re.compile(r'path == "(/v1/[^"]+)"')
PREFIX = re.compile(r'path\.startsWith\("(/v1/[^"]+)"')
CALLED = re.compile(r"""[`'"}](/v1/[^`'"?\s]*)""")
COMMENT = re.compile(r"/\*.*?\*/|^\s*//.*$", re.S | re.M)


def engine_addresses(sources):
    constants, named, paths, prefixes = {}, set(), set(), set()
    for text in sources:
        constants.update(CONSTANT.findall(text))
        for literal, name in ROUTE.findall(text):
            (paths if literal else named).add(literal or name)
        paths.update(COMPARED.findall(text))
        prefixes.update(PREFIX.findall(text))
    return paths | {constants[name] for name in named if name in constants}, prefixes


def foundry_addresses(contract):
    return {re.sub(r"\{[^}]*\}", "*", path) for path in json.loads(contract)["paths"]}


def called_addresses(text):
    """Addresses in one file. A value after a slash is one part of the path; anywhere else it is a query."""
    for address in CALLED.findall(COMMENT.sub("", text)):
        address = re.sub(r"(?<=/)\$\{[^}]*\}", "*", address)
        yield address.split("${", 1)[0].rstrip("/")


def unanswered(web, paths, prefixes):
    for name, text in sorted(web.items()):
        for address in sorted(set(called_addresses(text))):
            if address not in paths and not any(address.startswith(prefix) for prefix in prefixes):
                yield name, address


def tracked(folder, *endings):
    names = subprocess.run(["git", "ls-files", folder], cwd=ROOT, capture_output=True, text=True, check=True).stdout
    return {name: (ROOT / name).read_text() for name in names.splitlines() if name.endswith(endings)}


def main():
    paths, prefixes = engine_addresses(tracked("src/main/kotlin", ".kt").values())
    foundry = foundry_addresses((ROOT / FOUNDRY).read_text())
    if not paths or not foundry:
        sys.exit("No server addresses were found, so nothing can be compared.")
    web = {name: text for name, text in tracked(WEB, ".ts", ".tsx").items()
           if ".test." not in name and name != GENERATED and name not in UNUSED}
    missing = list(unanswered(web, paths | foundry, prefixes))
    for name, address in missing:
        print(f"{name}: no server answers {address}")
    print(f"{len(paths)} engine and {len(foundry)} Foundry addresses, {len(missing)} called that neither has")
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main())
