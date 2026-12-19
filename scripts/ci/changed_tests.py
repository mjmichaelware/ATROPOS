#!/usr/bin/env python3
"""Selects only the Kotlin tests affected by the push or PR range, for `./gradlew :test`.

Prints `filters=<--tests args>` for $GITHUB_OUTPUT; empty when no Kotlin test is affected.
A changed test file selects itself; a changed production file selects the test classes in its
own package directory (not subpackages). Packages with no test directory select nothing.
"""
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "anti_fake"))
from diff_range import changed_files, git, resolve_base  # noqa: E402

MAIN = "src/main/kotlin/"
TEST = "src/test/kotlin/"


def selectors(paths: list[str]) -> list[str]:
    picked: set[str] = set()
    for path in paths:
        if not path.endswith(".kt"):
            continue
        if path.startswith(TEST):
            picked.add(path[len(TEST):-3].replace("/", "."))
        elif path.startswith(MAIN):
            package_dir = os.path.dirname(path[len(MAIN):])
            test_dir = os.path.join(TEST, package_dir)
            if os.path.isdir(test_dir):
                # Exact classes in the same package only; a `pkg.*` pattern would also pull in subpackages.
                picked.update(f"{package_dir.replace('/', '.')}.{f[:-3]}" for f in os.listdir(test_dir) if f.endswith(".kt"))
    return sorted(picked)


def main() -> int:
    head = git("rev-parse", "HEAD").strip()
    base = resolve_base(head)
    chosen = selectors([p for _, p in changed_files(base, head)])
    print(f"filters={' '.join(f'--tests {s!r}' for s in chosen)}")
    print(f"count={len(chosen)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
