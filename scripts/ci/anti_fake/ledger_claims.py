"""Ledger completion claims must balance against the commits in the range (SD12-AF-07).

1. A range that claims completion in a ledger must change code.
2. Every atom id named on a claiming ledger line must also be named in the message of a commit in
   the range that changes code: a claim with no matching entry on the other side is refused.
The engine's ClaimBalancer goes further (territory, named symbols, red-then-green checks).
"""
import re

from diff_range import added_lines, git, is_code

LEDGERS = ("docs/PROGRESS_LEDGER.md", ".atropos/ledger/events.jsonl")
CLAIM = re.compile(r"\b(VERIFIED|COMPLETE[D]?|certified|GREEN|100\s?%)\b", re.IGNORECASE)
ATOM = re.compile(r"\bSD\d+-[A-Z]{1,4}\d?-\d{2,3}\b")


def _code_commit_messages(base: str, head: str) -> str:
    messages = []
    for sha in git("rev-list", f"{base}..{head}").split():
        changed = git("diff-tree", "--no-commit-id", "--name-only", "-r", "--root", sha).split()
        if any(is_code(p) for p in changed):
            messages.append(git("log", "-1", "--format=%B", sha))
    return "\n".join(messages)


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    paths = [p for _, p in files]
    claims = {p: [l for l in added_lines(base, head, p) if CLAIM.search(l)] for p in paths if p in LEDGERS}
    claimed = [p for p, lines in claims.items() if lines]
    if claimed and not any(is_code(p) for p in paths):
        for path in claimed:
            report.error("ledger-claim-without-code", path,
                         "completion claimed in the ledger, but this range changes no code file; a claim needs the code that earns it")
        return
    if not claimed:
        return
    messages = _code_commit_messages(base, head)
    for path in claimed:
        atoms = sorted({a for line in claims[path] for a in ATOM.findall(line)})
        for atom in (a for a in atoms if not re.search(rf"\b{re.escape(a)}\b", messages)):
            report.error("ledger-claim-unbalanced", path,
                         f"{atom} is claimed done, but no commit in this range that changes code names it")
