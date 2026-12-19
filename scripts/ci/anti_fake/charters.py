"""SD12-TT-02: every new or changed test carries a charter, written before the test body, that
guards a known requirement. Charter syntax is the Kotlin `@Charter(...)` annotation; the parser
mirrors CharterRegistry.kt so CI and the engine judge alike (SD12-AF-08)."""
import re

from diff_range import git
from known_ids import is_known

TEST_ROOTS = ("src/test/kotlin/", "core/src/commonTest/kotlin/", "core/src/jvmTest/kotlin/")
CHARTER = re.compile(
    r"@Charter\s*\((.*?)\)\s*(?=(?:@\w+[^\n]*\s*)*(?:(?:internal|private|public|open|abstract)\s+)*(?:class|object|fun)\b)",
    re.S)
DECL = re.compile(r"(?:class|object)\s+(\w+)|fun\s+(`[^`]+`|\w+)")
TEST_FUN = re.compile(r"@Test\b[\s\S]*?fun\s+(`[^`]+`|\w+)")
STRING_ARG = re.compile(r'(\w+)\s*=\s*"((?:[^"\\]|\\.)*)"')
GUARDS = re.compile(r"guards\s*=\s*(?:\[|arrayOf\()([^\])]*)[\])]")


def parse(source: str) -> tuple[list[dict], list[str]]:
    """(charters, uncharted test function names) for one Kotlin test file."""
    charters = []
    for match in CHARTER.finditer(source):
        args = match.group(1)
        strings = dict(STRING_ARG.findall(args))
        guards_match = GUARDS.search(args)
        guards = [g.strip().strip('"') for g in guards_match.group(1).split(",")] if guards_match else []
        decl = DECL.search(source, match.end())
        scope = (decl.group(1) or decl.group(2)).strip("`") if decl else "?"
        charters.append({"scope": scope, "id": strings.get("id", ""), "guards": [g for g in guards if g],
                         "statement": strings.get("statement", ""), "hit": strings.get("hit", ""),
                         "miss": strings.get("miss", "")})
    tests = [m.group(1).strip("`") for m in TEST_FUN.finditer(source)]
    if not tests:
        return charters, []
    class_level = any(c["scope"] not in tests for c in charters)
    uncharted = [] if class_level else [t for t in tests if all(c["scope"] != t for c in charters)]
    return charters, uncharted


def _show(rev: str, path: str) -> str:
    return git("show", f"{rev}:{path}", check=False)


def _first_commit(base: str, head: str, path: str, needle: str) -> str | None:
    out = git("log", "--reverse", "--format=%H", f"-S{needle}", f"{base}..{head}", "--", path, check=False)
    return out.split()[0] if out.split() else None


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    for status, path in files:
        if not path.endswith(".kt") or not path.startswith(TEST_ROOTS):
            continue
        source = _show(head, path)
        charters, uncharted = parse(source)
        all_tests_before = set(m.group(1).strip("`") for m in TEST_FUN.finditer(_show(base, path))) if status != "A" else set()
        if uncharted:
            report.error("charter-missing", path, f"test(s) without a charter: {', '.join(uncharted[:5])}")
        for charter in charters:
            problems = []
            if not charter["id"]:
                problems.append("no id")
            if not charter["guards"]:
                problems.append("guards nothing")
            if not charter["statement"].lstrip().lower().startswith("if "):
                problems.append("statement is not an if-then sentence")
            if not charter["hit"] or not charter["miss"]:
                problems.append("hit and miss must both be stated")
            if problems:
                report.error("charter-defect", path, f"{charter['scope']}: {'; '.join(problems)}")
            for guard in charter["guards"]:
                if not is_known(guard):
                    report.error("charter-unknown-guard", path, f"{charter['scope']} guards unknown id `{guard}`")
            if charter["id"] and charter["scope"] not in all_tests_before:
                charter_commit = _first_commit(base, head, path, f'id = "{charter["id"]}"')
                body_commit = _first_commit(base, head, path, f"fun `{charter['scope']}`") or \
                    _first_commit(base, head, path, f"fun {charter['scope']}(") or \
                    _first_commit(base, head, path, "@Test")
                if charter_commit and body_commit and charter_commit == body_commit:
                    report.error("charter-after-body", path,
                                 f"charter {charter['id']} landed in the same commit as the test body of "
                                 f"{charter['scope']}: commit the charter first, then the test body")
