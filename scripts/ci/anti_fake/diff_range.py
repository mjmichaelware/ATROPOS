"""Resolves the commit range under review and exposes its changed files and added lines."""
import os
import re
import subprocess

ZERO_SHA = "0" * 40
CODE_EXT = (".kt", ".kts", ".java", ".ts", ".tsx", ".js", ".jsx", ".mjs", ".py", ".rs", ".go", ".swift", ".sh")
EXCLUDED_DIRS = re.compile(r"(^|/)(node_modules|vendor|dist|build|\.next|generated|gradle/wrapper)/")


def git(*args: str, check: bool = True) -> str:
    result = subprocess.run(["git", *args], capture_output=True, text=True)
    if check and result.returncode != 0:
        raise RuntimeError(f"git {' '.join(args)} failed: {result.stderr.strip()}")
    return result.stdout


def commit_exists(sha: str) -> bool:
    return bool(sha) and sha != ZERO_SHA and subprocess.run(
        ["git", "cat-file", "-e", f"{sha}^{{commit}}"], capture_output=True).returncode == 0


def resolve_base(head: str = "HEAD") -> str:
    """Push `before` sha or PR base sha; falls back to merge-base with main, then HEAD^."""
    candidate = os.environ.get("ANTI_FAKE_BASE", "").strip()
    if commit_exists(candidate):
        return git("merge-base", candidate, head).strip() or candidate
    for ref in ("origin/main", "main"):
        if commit_exists(git("rev-parse", "--verify", "-q", ref, check=False).strip()):
            base = git("merge-base", ref, head).strip()
            if base and base != git("rev-parse", head).strip():
                return base
    return git("rev-parse", f"{head}^").strip()


def is_code(path: str) -> bool:
    return path.endswith(CODE_EXT) and not EXCLUDED_DIRS.search(path) and not path.endswith(".min.js")


def is_test(path: str) -> bool:
    return bool(re.search(r"(^|/)(src/test|tests?|__tests__)/|(\.|_)(test|spec)\.[a-z]+$|Test\.kt$|_test\.py$|(^|/)test_[^/]*$", path))


def changed_files(base: str, head: str) -> list[tuple[str, str]]:
    """(status letter, path at head) for every file changed in the range; deletions excluded."""
    rows = []
    for line in git("diff", "--name-status", "-M", base, head).splitlines():
        parts = line.split("\t")
        status = parts[0][0]
        if status != "D":
            rows.append((status, parts[-1]))
    return rows


def added_lines(base: str, head: str, path: str) -> list[str]:
    out = git("diff", "-U0", base, head, "--", path)
    return [l[1:] for l in out.splitlines() if l.startswith("+") and not l.startswith("+++")]


def line_count(rev: str, path: str) -> int | None:
    result = subprocess.run(["git", "show", f"{rev}:{path}"], capture_output=True)
    if result.returncode != 0:
        return None
    return result.stdout.decode("utf-8", "replace").count("\n")
