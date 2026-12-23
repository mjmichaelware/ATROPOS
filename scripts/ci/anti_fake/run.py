#!/usr/bin/env python3
"""Anti-faking gate entry point. Run from the repository root:

    ANTI_FAKE_BASE=<base sha> python3 scripts/ci/anti_fake/run.py

Exits 1 when any check reports an error. Warnings never fail the build.
"""
import re
import sys

import charter_census
import charter_expiry
import charters
import duplicate_owners
import embedded_keys
import comment_only_atoms
import ledger_claims
import loc_limits
import orphan_files
import placeholders
import prose_claims
import purpose_tree
import test_frameworks
import test_reality
import unused_imports
from diff_range import changed_files, git, resolve_base
from report import Report

CHECKS = (charters, charter_expiry, charter_census, loc_limits, comment_only_atoms, placeholders, ledger_claims, orphan_files, test_frameworks, purpose_tree, prose_claims, duplicate_owners, test_reality, unused_imports, embedded_keys)


def write_keys(path: str, report: Report) -> None:
    """SD12-AF-08 comparison format, shared with the engine's RangeAuditReport.keysText()."""
    keys = sorted({re.sub(r"^::error file=(.*?),title=(.*?)::.*$", r"\2|\1", e, flags=re.S) for e in report.errors})
    with open(path, "w", encoding="utf-8") as out:
        out.writelines(f"module {c.__name__}\n" for c in sorted(CHECKS, key=lambda c: c.__name__))
        out.writelines(f"error {k}\n" for k in keys)


def main() -> int:
    head = git("rev-parse", "HEAD").strip()
    base = resolve_base(head)
    files = changed_files(base, head)
    print(f"anti-fake gate: range {base[:12]}..{head[:12]}, {len(files)} changed file(s)")
    report = Report()
    for check in CHECKS:
        check.check(report, base, head, files)
    if "--keys" in sys.argv:
        write_keys(sys.argv[sys.argv.index("--keys") + 1], report)
    return report.emit()


if __name__ == "__main__":
    sys.exit(main())
