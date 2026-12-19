"""Reads Kotlin test sources: masks comments and strings, finds @Test functions, helper functions
and class-level properties, and indexes the production declarations a test can reach."""
import os
import re

PROD_ROOTS = ("src/main/kotlin", "core/src/commonMain/kotlin", "core/src/jvmMain/kotlin", "core/src/androidMain/kotlin")
TOP_DECL = re.compile(
    r"^(?:(?:@\w+(?:\([^)]*\))?|public|internal|private|protected|data|enum|sealed|abstract|open|inline|value|annotation"
    r"|operator|infix|suspend|const|tailrec|expect|actual)\s+)*"
    r"(?:fun\s+interface|fun|class|object|interface|val|var|typealias)\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(\w+)", re.M)
FUN_HEADER = re.compile(r"\bfun\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(`[^`]+`|\w+)\s*\(")
PROPERTY = re.compile(r"^\s*(?:(?:private|internal|protected|lateinit|override|open|val|var)\s+)*(?:val|var)\s+(\w+)", re.M)


def mask(source: str) -> tuple[str, str]:
    """(code, usage) views of equal length. code blanks comments and string contents; usage blanks
    comments only. Newlines survive so line numbers stay true."""
    code, usage = list(source), list(source)
    i, n = 0, len(source)

    def blank(view: list[str], a: int, b: int) -> None:
        for k in range(a, b):
            if view[k] != "\n":
                view[k] = " "

    while i < n:
        if source.startswith("//", i):
            j = source.find("\n", i)
            j = n if j < 0 else j
            blank(code, i, j); blank(usage, i, j); i = j
        elif source.startswith("/*", i):
            j = source.find("*/", i + 2)
            j = n if j < 0 else j + 2
            blank(code, i, j); blank(usage, i, j); i = j
        elif source.startswith('"""', i):
            j = source.find('"""', i + 3)
            j = n if j < 0 else j
            blank(code, i + 3, j); i = j + 3
        elif source[i] in "\"'":
            q, j = source[i], i + 1
            while j < n and source[j] != q and source[j] != "\n":
                j += 2 if source[j] == "\\" else 1
            blank(code, i + 1, min(j, n)); i = j + 1
        else:
            i += 1
    return "".join(code), "".join(usage)


def _close(code: str, open_at: int) -> int:
    depth = 0
    for k in range(open_at, len(code)):
        if code[k] in "{(":
            depth += 1
        elif code[k] in "})":
            depth -= 1
            if depth == 0:
                return k + 1
    return len(code)


def _body(code: str, after_params: int) -> tuple[int, int]:
    """Span of a function body starting at the close of its parameter list."""
    k = after_params
    while k < len(code) and code[k] not in "{=\n":
        k += 1
    if k < len(code) and code[k] == "{":
        return k, _close(code, k)
    if k < len(code) and code[k] == "=":
        start, j, depth, seen = k + 1, k + 1, 0, False
        while j < len(code):
            c = code[j]
            if c in "{(":
                depth += 1
            elif c in "})":
                depth -= 1
            elif c == "\n" and depth == 0 and seen:
                break
            if not c.isspace():
                seen = True
            j += 1
        return start, j
    return k, k


def _annotations(code: str, fun_at: int) -> str:
    """The modifiers on the header's own line plus the annotation-only lines directly above it."""
    line_start = code.rfind("\n", 0, fun_at) + 1
    parts = [code[line_start:fun_at]]
    k = line_start - 1
    while k > 0:
        prev = code.rfind("\n", 0, k) + 1
        line = code[prev:k].strip()
        if not line.startswith("@"):
            break
        parts.append(line)
        k = prev - 1
    return " ".join(parts)


def functions(code: str) -> list[dict]:
    """Every `fun` in the file: name, body span, line range, whether it carries @Test."""
    out = []
    for m in FUN_HEADER.finditer(code):
        params_end = _close(code, m.end() - 1)
        a, b = _body(code, params_end)
        annotations = _annotations(code, m.start())
        out.append({
            "name": m.group(1).strip("`"),
            "test": bool(re.search(r"@(?:\w+\.)*Test\b", annotations)),
            "span": (a, b),
            "decl": (m.start(), b),
            "lines": (code.count("\n", 0, m.start()) + 1, code.count("\n", 0, b) + 1),
        })
    return out


def properties(code: str, funs: list[dict]) -> list[tuple[str, str]]:
    """(name, declaration line) for vals/vars outside every function body."""
    inside = [f["span"] for f in funs]
    out = []
    for m in PROPERTY.finditer(code):
        if any(a <= m.start() < b for a, b in inside):
            continue
        end = code.find("\n", m.end())
        line = code[m.start():len(code) if end < 0 else end]
        out.append((m.group(1), line))
    return out


_INDEX: dict[str, set[str]] | None = None


def production_index() -> dict[str, set[str]]:
    """package -> top-level names declared in production sources."""
    global _INDEX
    if _INDEX is None:
        _INDEX = {}
        for root in PROD_ROOTS:
            for d, _, names in os.walk(root):
                for name in names:
                    if not name.endswith(".kt"):
                        continue
                    with open(os.path.join(d, name), encoding="utf-8", errors="replace") as handle:
                        text = handle.read()
                    pkg = re.search(r"^\s*package\s+([\w.]+)", text, re.M)
                    key = pkg.group(1) if pkg else ""
                    _INDEX.setdefault(key, set()).update(TOP_DECL.findall(mask(text)[0]))
    return _INDEX


def names_in_scope(source: str, index: dict[str, set[str]]) -> set[str]:
    """Production names a test file can reach: explicit imports, wildcard imports, its own package."""
    names: set[str] = set()
    pkg = re.search(r"^\s*package\s+([\w.]+)", source, re.M)
    if pkg:
        names |= index.get(pkg.group(1), set())
    for m in re.finditer(r"^\s*import\s+([\w.]+)(\.\*)?(?:\s+as\s+(\w+))?", source, re.M):
        path, star, alias = m.groups()
        if star:
            names |= index.get(path, set())
        else:
            owner, _, last = path.rpartition(".")
            if last in index.get(owner, set()) or (path.startswith("atropos.") and last[:1].isupper()):
                names.add(alias or last)
    return names
