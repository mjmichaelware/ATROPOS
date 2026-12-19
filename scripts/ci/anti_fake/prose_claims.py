"""SD12-TT-05: prose claims must map every glossary term to a real code symbol, must never be
linked by keyword, and must never be confirmed by their own proposer. Unconfirmed links and
missing behavioural checks are open work and only warn. Mirrors ClaimRegistry.kt."""
import json
import os
import re

CLAIMS = "src/main/resources/atropos/registry/claims.json"
ID = re.compile(r"^[A-Z][A-Z0-9]{1,5}-C-\d{3}$")
EVIDENCE = {"DEFINES_GLOSSARY_SYMBOL", "CALLS_GLOSSARY_SYMBOL"}
ROOTS = ("src/main/kotlin", "core/src/commonMain/kotlin")


def _source_for(qualified: str) -> str | None:
    """Text of the file declaring the outermost class or function named by `qualified`."""
    parts = qualified.split(".")
    for cut in range(len(parts) - 1, 0, -1):
        pkg, name = parts[:cut], parts[cut]
        for root in ROOTS:
            directory = os.path.join(root, *pkg)
            if not os.path.isdir(directory):
                continue
            for entry in sorted(os.listdir(directory)):
                if not entry.endswith(".kt"):
                    continue
                with open(os.path.join(directory, entry), encoding="utf-8") as handle:
                    text = handle.read()
                if re.search(rf"^package {re.escape('.'.join(pkg))}\s*$", text, re.M) and re.search(
                        rf"\b(class|object|interface|fun|val)\s+{re.escape(name)}\b", text):
                    return text if cut == len(parts) - 1 else _member(text, parts[cut + 1:])
    return None


def _member(text: str, rest: list[str]) -> str | None:
    return text if all(re.search(rf"\b(fun|val|var|class|object)\s+`?{re.escape(r)}`?\b", text) for r in rest) else None


def resolves(symbol: str) -> bool:
    return _source_for(symbol) is not None


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    if not os.path.exists(CLAIMS):
        return
    with open(CLAIMS, encoding="utf-8") as handle:
        claims = json.load(handle).get("claims", [])
    seen = set()
    open_items = 0
    for claim in claims:
        cid = claim.get("id", "?")
        if cid in seen:
            report.error("prose-claim", CLAIMS, f"{cid} is used more than once")
        seen.add(cid)
        if not ID.match(cid):
            report.error("prose-claim", CLAIMS, f"{cid} is not a <DOC>-C-<nnn> id")
        glossary = claim.get("glossary") or {}
        if not glossary:
            report.error("prose-claim", CLAIMS, f"{cid} maps no variable to code")
        for term, symbol in glossary.items():
            if not resolves(symbol):
                report.error("prose-claim", CLAIMS, f"{cid}: '{term}' -> {symbol} does not exist in code")
        links = claim.get("links") or []
        for link in links:
            if link.get("evidence") not in EVIDENCE:
                report.error("prose-claim", CLAIMS, f"{cid}: link to {link.get('target')} has evidence "
                             f"{link.get('evidence')!r}; keyword links are forbidden")
            if not os.path.exists(link.get("target", "")) and not re.match(r"^[A-Z0-9]+(-[A-Z0-9.]+)+$", link.get("target", "")):
                report.error("prose-claim", CLAIMS, f"{cid}: link target {link.get('target')} is neither a file nor an atom id")
            if link.get("confirmedBy") and link.get("confirmedBy") == link.get("proposedBy"):
                report.error("prose-claim", CLAIMS, f"{cid}: {link.get('target')} confirmed by its own proposer")
            if not link.get("confirmedBy"):
                open_items += 1
        if not links or not claim.get("check"):
            open_items += 1
    if open_items:
        report.warning("prose-claim", CLAIMS, f"{open_items} claim item(s) await confirmation or a behavioural check")
