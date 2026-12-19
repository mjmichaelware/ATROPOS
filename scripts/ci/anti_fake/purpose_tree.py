"""SD12-TT-04: every production file in the purpose tree's scope is owned by exactly one purpose
node, and the tree obeys its span rules. Mirrors VerificationTree.kt and TreeOwnership.kt."""
import fnmatch
import glob
import json
import os
import re

TREE = ".atropos/verification-tree.json"
MAX_CHILDREN, MAX_OVERSIGHT = 5, 150


def _flatten(node: dict) -> list[dict]:
    out = [node]
    for child in node.get("children", []):
        out += _flatten(child)
    return out


def _matches(pattern: str, path: str) -> bool:
    if pattern.endswith("/**"):
        return path.startswith(pattern[:-2])
    if "*" in pattern:
        return fnmatch.fnmatch(path, pattern)
    return path == pattern


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    if not os.path.exists(TREE):
        report.error("purpose-tree", TREE, "the purpose tree is missing")
        return
    with open(TREE, encoding="utf-8") as handle:
        tree = json.load(handle)
    nodes = _flatten(tree["root"])
    ids = [n["id"] for n in nodes]
    for dup in {i for i in ids if ids.count(i) > 1}:
        report.error("purpose-tree", TREE, f"duplicate node id {dup}")
    for node in nodes:
        if len(node.get("children", [])) > MAX_CHILDREN:
            report.error("purpose-tree", TREE, f"{node['id']} has more than {MAX_CHILDREN} children")
        if len(_flatten(node)) - 1 > MAX_OVERSIGHT:
            report.error("purpose-tree", TREE, f"{node['id']} oversees more than {MAX_OVERSIGHT} nodes")
        if not node.get("statement", "").lstrip().lower().startswith(("if ", "given ")):
            report.error("purpose-tree", TREE, f"{node['id']} charter is not an if-then sentence")
    _duties(report, nodes)
    owners = [(p, n["id"]) for n in nodes for p in n.get("owns", [])]
    production = set()
    for pattern in tree.get("scope", []):
        production.update(p.replace(os.sep, "/") for p in glob.glob(pattern, recursive=True))
    unowned, contested = [], []
    for path in sorted(production):
        hits = [i for p, i in owners if _matches(p, path)]
        (unowned if not hits else contested if len(hits) > 1 else []).append(path)
    for path in unowned[:20]:
        report.error("purpose-tree-unowned", path, "no purpose node owns this production file; add it to one in " + TREE)
    if len(unowned) > 20:
        report.error("purpose-tree-unowned", TREE, f"{len(unowned) - 20} more unowned production file(s)")
    for path in contested[:20]:
        report.error("purpose-tree-contested", path, "more than one purpose node owns this file")


DRILL = re.compile(r'override\s+val\s+nodeId\s*=\s*"([^"]+)"')


def _duties(report, nodes: list[dict]) -> None:
    """SD12-TT-06: each parent's duties cover every child; parents without a drill only warn."""
    drilled = set()
    for path in glob.glob("src/main/kotlin/**/*Drill.kt", recursive=True):
        with open(path, encoding="utf-8") as handle:
            drilled.update(DRILL.findall(handle.read()))
    undrilled = []
    for node in nodes:
        kids = {c["id"] for c in node.get("children", [])}
        if not kids:
            continue
        duties = node.get("duties", [])
        if not duties:
            report.error("parent-duties", TREE, f"{node['id']} lists no duties covering its children")
            continue
        for duty in duties:
            if duty.get("by") not in kids:
                report.error("parent-duties", TREE, f"{node['id']} duty assigned to {duty.get('by')}, not a child")
        for kid in sorted(kids - {d.get("by") for d in duties}):
            report.error("parent-duties", TREE, f"{node['id']} child {kid} carries no duty")
        if node["id"] not in drilled:
            undrilled.append(node["id"])
    if undrilled:
        report.warning("parent-drill", TREE, f"parents without an assembled drill: {', '.join(undrilled)}")
