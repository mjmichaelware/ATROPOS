"""SD12-AF-05: a test only counts if it touches reality. Three refusals, for Kotlin tests:

  assertion-free-test     the test (with the local helpers it calls) asserts nothing
  tautological-assertion  it asserts true, or compares an expression with itself
  mock-only-test          after mock set-up is stripped, it reaches no production symbol

Tests whose lines the range touched are errors; other tests in a changed file are warnings."""
import re

from diff_range import git
from kotlin_tests import functions, mask, names_in_scope, production_index, properties

TEST_ROOTS = ("src/test/", "core/src/commonTest/", "core/src/jvmTest/", "core/src/androidUnitTest/")
ASSERTS = re.compile(
    r"\b(?:assert\w*|expect\w*|fail|check|checkNotNull|require|requireNotNull|verify|coVerify|confirmVerified"
    r"|should\w*)\s*[({<]|\s(?:should\w*)\s")
MOCK_BLOCK = re.compile(r"\b(?:every|coEvery|verify|coVerify|whenever|given)\s*(?:\([^)]*\))?\s*\{")
MOCK_CALL = re.compile(r"\b(?:mockk|mock|relaxedMock|slot|mockkObject|mockkStatic|mockkConstructor)\s*(?:<[^>]*>)?\s*\(")
QUALIFIED = re.compile(r"\batropos\.(?:\w+\.)*[A-Z]\w*")
# Reading the shipped classes or source tree is reality too: architecture and absence tests.
REPO_PROBE = re.compile(r'Class\.forName\([\s\S]*"atropos\.|"atropos\.[\w.]+"[\s\S]*Class\.forName\(|\bFile\(\s*"(?:src|core|scripts)/|\bPaths?\.(?:of|get)\(\s*"(?:src|core|scripts)/')
SOURCE_PATH = re.compile(r'"(?:src/main|core/src)/')
FILE_READ = re.compile(r"\b(?:readString|readText|readLines|readAllLines|walkTopDown|walk)\s*\(")
IDENT = re.compile(r"\b[A-Za-z_]\w*\b")


def _hunk_lines(base: str, head: str, path: str) -> set[int]:
    lines: set[int] = set()
    for m in re.finditer(r"^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@", git("diff", "-U0", base, head, "--", path), re.M):
        start, count = int(m.group(1)), int(m.group(2) or 1)
        lines.update(range(start, start + count))
    return lines


def _args(text: str, open_at: int) -> list[str]:
    """Top-level comma-separated arguments of the call whose '(' is at open_at."""
    depth, cur, out = 0, [], []
    for c in text[open_at + 1:]:
        if c in "([{":
            depth += 1
        if c in ")]}":
            if depth == 0:
                out.append("".join(cur)); break
            depth -= 1
        if c == "," and depth == 0:
            out.append("".join(cur)); cur = []; continue
        cur.append(c)
    return [re.sub(r"\s+", "", a) for a in out if a.strip()]


def tautologies(code: str, usage: str) -> list[str]:
    found = []
    for m in re.finditer(r"\b(assertTrue|assertFalse|assert|assertEquals|assertSame|assertNotNull|assertContentEquals)\s*\(", code):
        args = _args(usage, m.end() - 1)
        name = m.group(1)
        if name in ("assertTrue", "assert") and args and args[0] == "true":
            found.append(f"{name}(true)")
        elif name == "assertFalse" and args and args[0] == "false":
            found.append("assertFalse(false)")
        elif name in ("assertEquals", "assertSame", "assertContentEquals") and len(args) >= 2 and args[0] == args[1] \
                and "(" not in args[0]:
            found.append(f"{name}({args[0]}, {args[1]})")
        elif name == "assertNotNull" and args and re.fullmatch(r'"[^"]*"|\d[\w.]*|true|false', args[0]):
            found.append(f"assertNotNull({args[0]})")
    for m in re.finditer(r"([\w.()]+)\s+shouldBe\s+([\w.()]+)", usage):
        if m.group(1) == m.group(2):
            found.append(f"{m.group(1)} shouldBe {m.group(2)}")
    return found


def _strip_mocks(code: str) -> str:
    text = list(code)
    for rx in (MOCK_BLOCK, MOCK_CALL):
        for m in rx.finditer(code):
            depth, k = 0, m.end() - 1
            while k < len(code):
                depth += code[k] in "({"
                depth -= code[k] in ")}"
                if depth == 0:
                    break
                k += 1
            for j in range(m.start(), min(k + 1, len(code))):
                if text[j] != "\n":
                    text[j] = " "
    return "".join(text)


def analyse(source: str, scope: set[str]) -> list[tuple[str, int, int, str]]:
    """(check, first line, last line, message) for every failing @Test in the source."""
    code, usage = mask(source)
    funs = functions(code)
    stripped = _strip_mocks(code)
    asserting = {f["name"] for f in funs if not f["test"] and ASSERTS.search(code[slice(*f["span"])])}
    real = set(scope)
    reads_repo = bool(SOURCE_PATH.search(usage))
    changed = True
    while changed:
        changed = False
        for f in funs:
            if f["test"] or f["name"] in real:
                continue
            seg = code[slice(*f["span"])]
            if f["name"] not in asserting and any(re.search(rf"\b{re.escape(h)}\s*\(", seg) for h in asserting):
                asserting.add(f["name"]); changed = True
            seen = stripped[slice(*f["decl"])]
            if set(IDENT.findall(seen)) - {f["name"]} & real or QUALIFIED.search(seen) \
                    or REPO_PROBE.search(usage[slice(*f["decl"])]) or (reads_repo and FILE_READ.search(seen)):
                real.add(f["name"]); changed = True
        for name, line in properties(stripped, funs):
            if name not in real and (set(IDENT.findall(line)) - {name}) & real:
                real.add(name); changed = True
    findings = []
    for f in funs:
        if not f["test"]:
            continue
        seg, first, last = code[slice(*f["span"])], *f["lines"]
        calls = {h for h in asserting if re.search(rf"\b{re.escape(h)}\s*\(", seg)}
        if not ASSERTS.search(seg) and not calls:
            findings.append(("assertion-free-test", first, last, f"`{f['name']}` asserts nothing"))
        for t in tautologies(seg, usage[slice(*f["span"])]):
            findings.append(("tautological-assertion", first, last, f"`{f['name']}`: `{t}` can never fail"))
        reach = stripped[slice(*f["span"])]
        if scope and not set(IDENT.findall(reach)) & real and not QUALIFIED.search(reach) \
                and not REPO_PROBE.search(usage[slice(*f["span"])]) and not (reads_repo and FILE_READ.search(reach)):
            findings.append(("mock-only-test", first, last, f"`{f['name']}` reaches no real production symbol once mocks and fakes are set aside"))
    return findings


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    index = None
    for status, path in files:
        if status == "D" or not path.endswith(".kt") or not path.startswith(TEST_ROOTS):
            continue
        source = git("show", f"{head}:{path}")
        if "@Test" not in source:
            continue
        index = index if index is not None else production_index()
        touched = _hunk_lines(base, head, path)
        for name, first, last, message in analyse(source, names_in_scope(source, index)):
            hit = any(first <= n <= last for n in touched)
            (report.error if hit else report.warning)(name, path, f"line {first}: {message}")
