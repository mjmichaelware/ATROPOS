"""SD12-TT-03: reports how many test files still carry no charter. Warning only: the count is
the triage's progress measure, and it reaches zero only through one real charter per test."""
import os

from charters import TEST_ROOTS, parse


def uncharted_files() -> list[str]:
    missing = []
    for root in TEST_ROOTS:
        for dirpath, _, names in os.walk(root):
            for name in sorted(names):
                if not name.endswith(".kt"):
                    continue
                path = os.path.join(dirpath, name)
                with open(path, encoding="utf-8", errors="replace") as handle:
                    found, uncharted = parse(handle.read())
                if uncharted or (not found and "@Test" in open(path, encoding="utf-8", errors="replace").read()):
                    missing.append(path)
    return missing


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    missing = uncharted_files()
    if missing:
        report.warning("charter-census", missing[0], f"{len(missing)} test file(s) still carry no charter")


if __name__ == "__main__":
    remaining = uncharted_files()
    print(f"{len(remaining)} uncharted test file(s)")
    for path in remaining:
        print(path)
