# SPDX-License-Identifier: AGPL-3.0-only
"""Reads a Python file without running it and prints what cannot work, one line for each fault.

Python has no compiler that would say so: a name nobody defined, or a part of the standard
library that does not exist, only fails when the line is reached.
"""
import ast
import builtins
import importlib
import importlib.util
import re
import symtable
import sys
import unittest

MODULE_NAMES = {"__name__", "__file__", "__doc__", "__spec__", "__package__", "__loader__", "__builtins__", "__path__", "__annotations__", "__debug__"}
# Whoever writes one of these may well know that the name can be missing.
NAMES_ON_PURPOSE = {"NameError", "exec", "globals", "locals", "vars", "global_enum", "_convert_", "version_info"}
PARTS_ON_PURPOSE = {"AttributeError", "hasattr", "platform", "setattr", "version_info"}
# Importing these does something, or their parts only appear once they run.
NOT_TO_BE_IMPORTED = {"antigravity", "this", "__main__", "curses"}
TEST_TOOLS = {"pytest", "hypothesis", "mock"}


def scopes(table):
    yield table
    for child in table.get_children():
        yield from scopes(child)


def bound(symbol):
    return symbol.is_assigned() or symbol.is_imported() or symbol.is_namespace() or symbol.is_parameter()


def mentions(tree, names):
    return any(getattr(node, "id", None) in names or getattr(node, "attr", None) in names for node in ast.walk(tree))


def first_use(tree, table, name):
    """The first line that reads [name] where nothing defines it, or None when it is never read."""
    reads = [n.lineno for n in ast.walk(tree) if isinstance(n, ast.Name) and isinstance(n.ctx, ast.Load) and n.id == name]
    starts = {scope.get_lineno() for scope in scopes(table) if scope is not table and name in scope.get_identifiers()
              and not scope.lookup(name).is_global()}
    known = []
    for node in ast.walk(tree):
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef, ast.Lambda)) and node.lineno in starts:
            known.append((node.lineno, node.end_lineno))
        for loop in getattr(node, "generators", ()):
            if any(isinstance(part, ast.Name) and part.id == name for part in ast.walk(loop.target)):
                known.append((node.lineno, node.end_lineno))
    unknown = [line for line in reads if not any(start <= line <= end for start, end in known)]
    return min(unknown or reads, default=None)


def undefined_names(tree, table):
    if mentions(tree, NAMES_ON_PURPOSE) or any(isinstance(n, ast.ImportFrom) and n.names[0].name == "*" for n in ast.walk(tree)):
        return
    known = {s.get_name() for s in table.get_symbols() if bound(s)} | set(dir(builtins)) | MODULE_NAMES
    inner = [scope for scope in scopes(table) if scope is not table]
    known |= {s.get_name() for scope in inner for s in scope.get_symbols() if s.is_declared_global() and s.is_assigned()}
    missing = {s.get_name() for s in table.get_symbols() if s.is_referenced()}
    missing |= {s.get_name() for scope in inner for s in scope.get_symbols() if s.is_referenced() and s.is_global()}
    for name in missing - known:
        line = first_use(tree, table, name)
        if line is not None:
            yield line, f"'{name}' is used but never imported or defined"


def library(name):
    """The module when it belongs to the standard library, else None."""
    if name.split(".")[0] not in getattr(sys, "stdlib_module_names", ()) or name in NOT_TO_BE_IMPORTED:
        return None
    try:
        return importlib.import_module(name)
    except Exception:
        return None


def exists(name):
    try:
        return importlib.util.find_spec(name) is not None
    except Exception:
        return False


def missing_parts(tree, table):
    if mentions(tree, PARTS_ON_PURPOSE):
        return
    expected = [n for n in ast.walk(tree) if isinstance(n, ast.Try) or isinstance(n, ast.If) and mentions(n.test, {"TYPE_CHECKING"})]
    guarded = {id(inner) for node in expected for inner in ast.walk(node)}
    modules = {}
    for node in ast.walk(tree):
        if id(node) in guarded:
            continue
        if isinstance(node, ast.Import):
            for alias in node.names:
                module = library(alias.name)
                if module is None and alias.name.split(".")[0] in getattr(sys, "stdlib_module_names", ()) and not exists(alias.name):
                    yield node.lineno, f"there is no module '{alias.name}'"
                name = alias.name if alias.asname else alias.name.split(".")[0]
                modules[alias.asname or name] = name
        elif isinstance(node, ast.ImportFrom) and node.level == 0 and node.names[0].name != "*":
            module = library(node.module)
            for alias in node.names if module else ():
                if not hasattr(module, alias.name) and not exists(f"{node.module}.{alias.name}"):
                    yield node.lineno, f"the module '{node.module}' has no '{alias.name}'"
    rebound = {s.get_name() for scope in scopes(table) for s in scope.get_symbols() if (s.is_assigned() or s.is_parameter() or s.is_namespace())}
    for node in ast.walk(tree):
        if not (isinstance(node, ast.Attribute) and isinstance(node.value, ast.Name)):
            continue
        name = modules.get(node.value.id)
        if name is None or node.value.id in rebound or id(node) in guarded or not isinstance(node.ctx, ast.Load):
            continue
        module = library(name)
        if module is None or hasattr(module, node.attr):
            continue
        if exists(f"{name}.{node.attr}"):
            yield node.lineno, f"'{name}.{node.attr}' is used without 'import {name}.{node.attr}'"
        else:
            yield node.lineno, f"the module '{name}' has no '{node.attr}'"


def calls_that_do_not_fit(tree, table):
    """Calls of a function of this file with values it does not take."""
    defs = [node for node in ast.walk(tree) if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef))]
    names = [node.name for node in defs]
    inner = {s.get_name() for scope in scopes(table) if scope is not table for s in scope.get_symbols() if s.is_local() or s.is_parameter()}
    assigned = {s.get_name() for s in table.get_symbols() if s.is_imported() or s.is_assigned() and names.count(s.get_name()) != 1}
    stored = {node.id for node in ast.walk(tree) if isinstance(node, ast.Name) and not isinstance(node.ctx, ast.Load)}
    known = {node.name: node.args for node in tree.body if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef))
             and not node.decorator_list and names.count(node.name) == 1 and node.name not in inner | assigned | stored}
    if mentions(tree, {"TypeError", "global_enum", "exec"}):
        return
    for call in ast.walk(tree):
        takes = known.get(getattr(call.func, "id", None)) if isinstance(call, ast.Call) else None
        if takes is None or any(isinstance(value, ast.Starred) for value in call.args) or any(k.arg is None for k in call.keywords):
            continue
        name, given = call.func.id, {k.arg for k in call.keywords}
        by_place = [arg.arg for arg in takes.posonlyargs + takes.args]
        by_name = {arg.arg for arg in takes.args + takes.kwonlyargs}
        for word in sorted(given - by_name) if takes.kwarg is None else ():
            yield call.lineno, f"'{name}' takes no '{word}'"
        if len(call.args) > len(by_place) and takes.vararg is None:
            yield call.lineno, f"'{name}' is called with {len(call.args)} values, but takes {len(by_place)}"
        needed = by_place[len(call.args):len(by_place) - len(takes.defaults)]
        needed += [arg.arg for arg, default in zip(takes.kwonlyargs, takes.kw_defaults) if default is None]
        for word in needed:
            if word not in given:
                yield call.lineno, f"'{name}' is called without '{word}'"


def unknown_assertions(tree):
    """Assertions that sound right, but that unittest does not have."""
    own = {node.name for node in ast.walk(tree) if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef))}
    own |= {node.attr for node in ast.walk(tree) if isinstance(node, ast.Attribute) and not isinstance(node.ctx, ast.Load)}
    own |= {node.id for node in ast.walk(tree) if isinstance(node, ast.Name) and not isinstance(node.ctx, ast.Load)}
    for case in ast.walk(tree):
        if not isinstance(case, ast.ClassDef) or [ast.unparse(base) for base in case.bases] not in (["unittest.TestCase"], ["TestCase"]):
            continue
        for call in ast.walk(case):
            part = call.func if isinstance(call, ast.Call) else None
            if not (isinstance(part, ast.Attribute) and getattr(part.value, "id", None) == "self" and part.attr.startswith("assert")):
                continue
            if part.attr not in own and not hasattr(unittest.TestCase, part.attr):
                yield call.lineno, f"unittest.TestCase has no '{part.attr}'"


def without_the_program(tree, program):
    """A test that would pass or fail in the same way if the program were not there."""
    imported = {part for node in ast.walk(tree) if isinstance(node, ast.Import) for alias in node.names for part in alias.name.split(".")}
    for node in ast.walk(tree):
        if isinstance(node, ast.ImportFrom):
            imported |= {alias.name for alias in node.names} | set((node.module or "").split("."))
            if node.level or node.module.split(".")[0] not in sys.stdlib_module_names | TEST_TOOLS:
                return
        elif isinstance(node, ast.Import) and any(a.name.split(".")[0] not in sys.stdlib_module_names | TEST_TOOLS for a in node.names):
            return
    said = {word for node in ast.walk(tree) if isinstance(node, ast.Constant) and isinstance(node.value, str) for word in re.split(r"\W+", node.value)}
    if not program & (imported | said):
        yield 1, f"it never touches the program: import from {' or '.join(sorted(program))}, or run it"


def never_run(tree):
    """Tests that 'python3 -m unittest' passes over without a word."""
    form = "tests are methods named test_... in a class based on unittest.TestCase"
    defs = (ast.FunctionDef, ast.AsyncFunctionDef)
    if any(isinstance(node, defs) and node.name == "load_tests" for node in tree.body):
        return
    for node in tree.body:
        if isinstance(node, defs) and node.name.startswith("test"):
            yield node.lineno, f"'{node.name}' is never run: {form}"
    # A class with a base from somewhere else may well be a TestCase.
    classes = [node for node in ast.walk(tree) if isinstance(node, ast.ClassDef)]
    cases = [node for node in classes if any(getattr(base, "id", None) != "object" for base in node.bases)]
    for node in classes:
        tests = [part for part in node.body if isinstance(part, defs) and part.name.startswith("test")]
        if tests and node not in cases and not any(node.name == getattr(base, "id", None) for case in cases for base in case.bases):
            yield node.lineno, f"the tests of '{node.name}' are never run: {form}"
        for first, later in ((a, b) for i, a in enumerate(tests) for b in tests[i + 1:] if a.name == b.name):
            if not first.decorator_list and not later.decorator_list:
                yield first.lineno, f"'{first.name}' is never run: line {later.lineno} defines the same name again"
    imported = any(isinstance(node, ast.ImportFrom) for node in tree.body)
    if not cases and not imported and not any(isinstance(node, defs) and node.name.startswith("test") for node in ast.walk(tree)):
        yield 1, f"there is no test in this file: {form}"


def faults(source, as_tests, program):
    try:
        tree = ast.parse(source)
        table = symtable.symtable(source, "file", "exec")
    except (SyntaxError, ValueError) as error:
        return [(getattr(error, "lineno", None) or 1, f"{type(error).__name__}: {getattr(error, 'msg', None) or error}")]
    found = set(undefined_names(tree, table)) | set(missing_parts(tree, table)) | set(calls_that_do_not_fit(tree, table))
    found |= set(unknown_assertions(tree)) | set(never_run(tree) if as_tests else ())
    return sorted(found | set(without_the_program(tree, program) if program else ()))


if __name__ == "__main__":
    code = sys.stdin.buffer.read().decode("utf-8")
    modules = ""
    if "of" in sys.argv[1:]:
        # The first line names what the file is there to test. The rest is the file.
        modules, _, code = code.partition("\n")
    found = faults(code, "tests" in sys.argv[1:], set(modules.split()))
    seen = set()
    for line, fault in found:
        if fault not in seen:
            seen.add(fault)
            print(f"line {line}: {fault}")
