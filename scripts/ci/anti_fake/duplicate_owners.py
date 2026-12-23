"""SD12-AF-09: one owner per responsibility. Two production top-level classes, objects or
interfaces with the same name in different packages fail when either was added or renamed in
the range; existing pairs are reported as warnings until they are merged."""
import os
import re
from collections import defaultdict

from kotlin_tests import mask

ROOTS = ("src/main/kotlin", "core/src/commonMain/kotlin")
DECL = re.compile(r"^(?:(?:public|internal|sealed|abstract|open|data|value|annotation|enum|inline)\s+)*"
                  r"(?:class|object|interface)\s+(\w+)", re.M)
PACKAGE = re.compile(r"^package\s+([\w.]+)", re.M)


def owners() -> dict[str, list[tuple[str, str]]]:
    found: dict[str, list[tuple[str, str]]] = defaultdict(list)
    for root in ROOTS:
        for directory, _, names in os.walk(root):
            for name in names:
                if not name.endswith(".kt"):
                    continue
                path = os.path.join(directory, name).replace(os.sep, "/")
                with open(path, encoding="utf-8", errors="replace") as handle:
                    text = handle.read()
                pkg = (PACKAGE.search(text) or [None, ""])[1]
                for decl in DECL.findall(text):
                    found[decl].append((pkg, path))
    # A generator keeps the code it writes in strings; that text declares nothing here. Masking is
    # slow, so only names that look shared are read again.
    really: dict[str, list[tuple[str, str]]] = {}
    for name, places in found.items():
        if len({pkg for pkg, _ in places}) > 1:
            kept = [(pkg, path) for pkg, path in places if name in _declared(path)]
            if len({pkg for pkg, _ in kept}) > 1:
                really[name] = kept
    return really


def _declared(path: str) -> set[str]:
    with open(path, encoding="utf-8", errors="replace") as handle:
        return set(DECL.findall(mask(handle.read())[0]))


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    touched = {path for status, path in files if status in ("A", "R", "M", "C")}
    legacy = 0
    for name, places in sorted(owners().items()):
        paths = sorted(p for _, p in places)
        if any(p in touched for p in paths):
            report.error("duplicate-owner", paths[0], f"{name} is declared in {len(paths)} packages: {', '.join(paths)}; merge into one owner")
        else:
            legacy += 1
    if legacy:
        report.warning("duplicate-owner", "src/main/kotlin", f"{legacy} class name(s) are still declared in more than one package")
