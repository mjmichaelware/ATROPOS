"""File-size law: 350 lines is the soft cap (warning), 500 lines is the hard cap (failure).

Ratchet semantics so legacy files never block unrelated work: a file fails when it is new and
over 500, crosses 500 in this range, or is already over 500 and grows. An over-cap file that
is touched without growing gets a warning asking for a split.
"""
from diff_range import is_code, line_count

SOFT_CAP = 350
HARD_CAP = 500


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    for status, path in files:
        if not is_code(path):
            continue
        after = line_count(head, path)
        if after is None or after <= SOFT_CAP:
            continue
        before = line_count(base, path) if status != "A" else None
        if after > HARD_CAP and (before is None or before <= HARD_CAP or after > before):
            report.error("loc-hard-cap", path, f"{after} lines exceeds the {HARD_CAP}-line hard cap; split it into decoupled files")
        elif after > HARD_CAP:
            report.warning("loc-hard-cap", path, f"legacy file at {after} lines is over the {HARD_CAP}-line hard cap; split it when you next work here")
        else:
            report.warning("loc-soft-cap", path, f"{after} lines exceeds the {SOFT_CAP}-line soft cap; plan a split before {HARD_CAP}")
