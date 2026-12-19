"""Runs the existing scripts/find-orphans.py over the whole range, not just the last commit."""
import os
import subprocess


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    env = dict(os.environ, ATROPOS_ORPHAN_BASE=base)
    result = subprocess.run(["python3", "scripts/find-orphans.py", "--fail-on-new"],
                            capture_output=True, text=True, env=env)
    if result.returncode == 0:
        return
    added = {p for s, p in files if s == "A"}
    for line in result.stdout.splitlines():
        parts = line.split()
        if len(parts) >= 2 and parts[1] in added:
            report.error("orphan-file", parts[1], "new production file is referenced by no other production code; wire it in or remove it")
    if not any("orphan-file" in e for e in report.errors):
        report.error("orphan-file", "scripts/find-orphans.py", (result.stderr or result.stdout).strip()[-300:])
