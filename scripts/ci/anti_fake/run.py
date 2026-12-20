#!/usr/bin/env python3
"""Anti-faking gate entry point. Run from the repository root:

    ANTI_FAKE_BASE=<base sha> python3 scripts/ci/anti_fake/run.py

Exits 1 when any check reports an error. Warnings never fail the build.
"""
import sys

import charter_census
import charter_expiry
import charters
import duplicate_owners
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

CHECKS = (charters, charter_expiry, charter_census, loc_limits, comment_only_atoms, placeholders, ledger_claims, orphan_files, test_frameworks, purpose_tree, prose_claims, duplicate_owners, test_reality, unused_imports)


def main() -> int:
    head = git("rev-parse", "HEAD").strip()
    base = resolve_base(head)
    files = changed_files(base, head)
    print(f"anti-fake gate: range {base[:12]}..{head[:12]}, {len(files)} changed file(s)")
    report = Report()
    for check in CHECKS:
        check.check(report, base, head, files)
    return report.emit()


if __name__ == "__main__":
    sys.exit(main())
