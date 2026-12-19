"""Refuses ledger completion claims in a range that changed no code at all."""
import re

from diff_range import added_lines, is_code

LEDGERS = ("docs/PROGRESS_LEDGER.md", ".atropos/ledger/events.jsonl")
CLAIM = re.compile(r"\b(VERIFIED|COMPLETE[D]?|certified|GREEN|100\s?%)\b", re.IGNORECASE)


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    paths = [p for _, p in files]
    claimed = [p for p in paths if p in LEDGERS and any(CLAIM.search(l) for l in added_lines(base, head, p))]
    if claimed and not any(is_code(p) for p in paths):
        for path in claimed:
            report.error("ledger-claim-without-code", path,
                         "completion claimed in the ledger, but this range changes no code file; a claim needs the code that earns it")
