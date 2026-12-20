"""SD12-AF-06: imports nothing uses (Kotlin, TypeScript, Python). Mirrors the engine's
UnusedImportScanner. An unused import the range added is an error; unused imports already in a
changed file are a warning (the custodian clears those in its quiet-window cleanup)."""
import re

from diff_range import added_lines, git
from kotlin_tests import mask as kotlin_mask

KT_IMPORT = re.compile(r"^\s*import\s+([\w.`]+)(?:\s+as\s+(\w+))?\s*;?\s*$")
TS_IMPORT = re.compile(r"^\s*import\s+(type\s+)?([^;'\"]*?)\s+from\s+['\"]([^'\"]+)['\"]\s*;?", re.M | re.S)
PY_IMPORT = re.compile(r"^import\s+(.+)$")
PY_FROM = re.compile(r"^from\s+([\w.]+)\s+import\s+(\([^)]*\)|[^\n]+)", re.M)
KOTLIN_IMPLICIT = {
    "plus", "minus", "times", "div", "rem", "mod", "rangeTo", "rangeUntil", "contains", "get", "set", "invoke",
    "iterator", "next", "hasNext", "compareTo", "equals", "inc", "dec", "not", "unaryPlus", "unaryMinus",
    "plusAssign", "minusAssign", "timesAssign", "divAssign", "remAssign", "getValue", "setValue", "provideDelegate",
} | {f"component{i}" for i in range(1, 10)}
TS_ALWAYS_KEEP = {"React"}
EXCLUDED = re.compile(r"(^|/)(node_modules|build|dist|\.next|generated|vendor)/")


def _hash_mask(text: str) -> str:
    """Python: blank # comments and string contents, keep newlines."""
    out, i, n = list(text), 0, len(text)
    while i < n:
        if text[i] == "#":
            while i < n and text[i] != "\n":
                out[i] = " "; i += 1
        elif text.startswith(('"""', "'''"), i):
            q = text[i:i + 3]; j = text.find(q, i + 3); j = n if j < 0 else j
            for k in range(i + 3, j):
                if out[k] != "\n": out[k] = " "
            i = j + 3
        elif text[i] in "\"'":
            q, j = text[i], i + 1
            while j < n and text[j] not in (q, "\n"):
                j += 2 if text[j] == "\\" else 1
            for k in range(i + 1, min(j, n)): out[k] = " "
            i = j + 1
        else:
            i += 1
    return "".join(out)


def _line(text: str, offset: int) -> int:
    return text.count("\n", 0, offset) + 1


def _mentions(text: str, name: str) -> bool:
    return re.search(rf"(?<![\w$]){re.escape(name)}(?![\w$])", text) is not None


def _without(masked: str, spans: list[tuple[int, int]]) -> str:
    skip = {n for a, b in spans for n in range(a, b + 1)}
    return "\n".join(l for i, l in enumerate(masked.split("\n"), 1) if i not in skip)


def unused(path: str, text: str) -> list[tuple[int, str]]:
    """(line, name) for every imported name the file never uses."""
    if path.endswith((".kt", ".kts")):
        found, code = [], kotlin_mask(text)[0].split("\n")
        for i, line in enumerate(text.split("\n"), 1):
            m = KT_IMPORT.match(line) if code[i - 1].strip().startswith("import") else None
            if m and not m.group(1).endswith("*"):
                p = m.group(1).replace("`", "")
                found.append((i, m.group(2) or p.rsplit(".", 1)[-1]))
        body = _without(kotlin_mask(text)[0], [(i, i) for i, _ in found])
        return [(i, n) for i, n in found if n not in KOTLIN_IMPLICIT and not _mentions(body, n)
                and not re.search(rf"\[{re.escape(n)}[\].]", text)]
    if path.endswith((".ts", ".tsx")):
        stmts, code = [], kotlin_mask(text)[0]
        for m in TS_IMPORT.finditer(text):
            if not code[m.start():m.end()].lstrip().startswith("import"):
                continue
            first = _line(text, m.start() + len(m.group(0)) - len(m.group(0).lstrip()))
            clause, names = m.group(2), []
            braces = re.search(r"\{([^}]*)\}", clause)
            if braces:
                for spec in braces.group(1).split(","):
                    spec = spec.strip().removeprefix("type ").strip()
                    if spec:
                        names.append(spec.split(" as ")[-1].strip())
                clause = clause[:braces.start()] + clause[braces.end():]
            names += [s.strip().split(" as ")[-1].strip() for s in clause.split(",") if s.strip()]
            stmts.append((first, _line(text, m.end() - 1), names))
        body = _without(kotlin_mask(text)[0], [(a, b) for a, b, _ in stmts])
        templates = " ".join(re.findall(r"\$\{([^}]*)\}", text))
        return [(a, n) for a, _, names in stmts for n in names
                if n not in TS_ALWAYS_KEEP and not _mentions(body, n) and not _mentions(templates, n)]
    if path.endswith(".py") and not path.endswith("__init__.py"):
        stmts, code = [], _hash_mask(text)
        code_lines = code.split("\n")
        for i, line in enumerate(text.split("\n"), 1):
            m = PY_IMPORT.match(line) if code_lines[i - 1].startswith("import") else None
            if m:
                for part in m.group(1).split("#")[0].split(","):
                    part = part.strip()
                    if part:
                        stmts.append((i, i, part.split(" as ")[-1].strip() if " as " in part else part.split(".")[0]))
        for m in PY_FROM.finditer(text):
            if m.group(1) == "__future__" or not code[m.start():m.end()].startswith("from"):
                continue
            a, b = _line(text, m.start()), _line(text, m.end() - 1)
            for part in m.group(2).strip("() \n").split("#")[0].split(","):
                part = part.strip()
                if part and part != "*":
                    stmts.append((a, b, part.split(" as ")[-1].strip()))
        body = _without(_hash_mask(text), [(a, b) for a, b, _ in stmts])
        exported = re.search(r"__all__\s*=\s*[\[(](.*?)[\])]", text, re.S)
        exported = exported.group(1) if exported else ""
        module = path.rsplit("/", 1)[-1][:-3]
        return [(a, n) for a, _, n in stmts if not _mentions(body, n) and not re.search(rf"['\"]{re.escape(n)}['\"]", exported)
                and (module, n) not in python_reexports()]
    return []


_REEXPORTS: set[tuple[str, str]] | None = None


def python_reexports() -> set[tuple[str, str]]:
    """(module basename, name) for every `from <...module> import name` anywhere in the repository,
    so a module that imports a name only to hand it on is not told the name is unused."""
    global _REEXPORTS
    if _REEXPORTS is None:
        _REEXPORTS = set()
        for path in git("ls-files", "*.py").split("\n"):
            try:
                with open(path, encoding="utf-8", errors="replace") as handle:
                    text = handle.read()
            except OSError:
                continue
            for m in PY_FROM.finditer(text):
                base = m.group(1).rsplit(".", 1)[-1]
                for part in m.group(2).strip("() \n").split("#")[0].split(","):
                    if part.strip():
                        _REEXPORTS.add((base, part.strip().split(" as ")[0].strip()))
    return _REEXPORTS


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    for status, path in files:
        if status == "D" or EXCLUDED.search(path) or not path.endswith((".kt", ".kts", ".ts", ".tsx", ".py")):
            continue
        found = unused(path, git("show", f"{head}:{path}"))
        if not found:
            continue
        added = set(added_lines(base, head, path))
        text_lines = git("show", f"{head}:{path}").split("\n")
        new = [(i, n) for i, n in found if text_lines[i - 1] in added]
        for i, name in new:
            report.error("unused-import", path, f"line {i}: `{name}` is imported but never used")
        if len(found) > len(new):
            report.warning("unused-import", path, f"{len(found) - len(new)} older unused import(s); the custodian clears them in its quiet-window cleanup")
