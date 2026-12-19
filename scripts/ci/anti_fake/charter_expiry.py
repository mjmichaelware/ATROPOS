"""SD12-TT-03: every kept charter carries a reviewBy date. A charter past its date warns; one
more than 30 days past fails. Scans the whole test tree, because dates expire without edits."""
import datetime
import os
import re

from charters import CHARTER, TEST_ROOTS

REVIEW_BY = re.compile(r'reviewBy\s*=\s*"(\d{4}-\d{2}-\d{2})"')
GRACE_DAYS = 30


def check(report, base: str, head: str, files: list[tuple[str, str]], today: datetime.date | None = None) -> None:
    today = today or datetime.date.today()
    for root in TEST_ROOTS:
        for dirpath, _, names in os.walk(root):
            for name in names:
                if not name.endswith(".kt"):
                    continue
                path = os.path.join(dirpath, name)
                with open(path, encoding="utf-8", errors="replace") as handle:
                    source = handle.read()
                for match in CHARTER.finditer(source):
                    due = REVIEW_BY.search(match.group(1))
                    if not due:
                        continue
                    overdue = (today - datetime.date.fromisoformat(due.group(1))).days
                    if overdue > GRACE_DAYS:
                        report.error("charter-expired", path, f"charter review was due {due.group(1)}, {overdue} days ago")
                    elif overdue >= 0:
                        report.warning("charter-expired", path, f"charter review is due ({due.group(1)})")
