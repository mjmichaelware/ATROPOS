# SPDX-License-Identifier: AGPL-3.0-only
"""Reads a Python file without running it and prints what cannot work, one line for each fault.

Python has no compiler that would say so: a name nobody defined, or a part of the standard
library that does not exist, only fails when the line is reached.
"""
import ast
import builtins
import importlib
import importlib.util
import symtable
import sys

MODULE_NAMES = {"__name__", "__file__", "__doc__", "__spec__", "__package__", "__loader__", "__builtins__", "__path__", "__annotations__", "__debug__"}
# Whoever writes one of these may well know that the name can be missing.
NAMES_ON_PURPOSE = {"NameError", "exec", "globals", "locals", "vars", "global_enum", "_convert_", "version_info"}
PARTS_ON_PURPOSE = {"AttributeError", "hasattr", "platform", "setattr", "version_info"}
# Importing these does something, or their parts only appear once they run.
NOT_TO_BE_IMPORTED = {"antigravity", "this", "__main__", "curses"}


def scopes(table):
    yield table
    for child in table.get_children():
        yield from scopes(child)


def bound(symbol):
    return symbol.is_assigned() or symbol.is_imported() or symbol.is_namespace() or symbol.is_parameter()


def mentions(tree, names):
    return any(getattr(node, "id", None) in names or getattr(node, "attr", None) in names for node in ast.walk(tree))


def undefined_names(tree, table):
    reads = [node for node in ast.walk(tree) if isinstance(node, ast.Name) and isinstance(node.ctx, ast.Load)]
    used = {node.id: node.lineno for node in sorted(reads, key=lambda node: -node.lineno)}
    if mentions(tree, NAMES_ON_PURPOSE) or any(isinstance(n, ast.ImportFrom) and n.names[0].name == "*" for n in ast.walk(tree)):
        return
    known = {s.get_name() for s in table.get_symbols() if bound(s)} | set(dir(builtins)) | MODULE_NAMES
    inner = [scope for scope in scopes(table) if scope is not table]
    known |= {s.get_name() for scope in inner for s in scope.get_symbols() if s.is_declared_global() and s.is_assigned()}
    missing = {s.get_name() for s in table.get_symbols() if s.is_referenced()}
    missing |= {s.get_name() for scope in inner for s in scope.get_symbols() if s.is_referenced() and s.is_global()}
    for name in sorted((missing - known) & set(used), key=used.get):
        yield used[name], f"'{name}' is used but never imported or defined"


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


def faults(source, as_tests):
    try:
        tree = ast.parse(source)
        table = symtable.symtable(source, "file", "exec")
    except (SyntaxError, ValueError) as error:
        return [(getattr(error, "lineno", None) or 1, f"{type(error).__name__}: {getattr(error, 'msg', None) or error}")]
    return sorted(set(undefined_names(tree, table)) | set(missing_parts(tree, table)) | set(never_run(tree) if as_tests else ()))


if __name__ == "__main__":
    found = faults(sys.stdin.buffer.read().decode("utf-8"), "tests" in sys.argv[1:])
    seen = set()
    for line, fault in found:
        if fault not in seen:
            seen.add(fault)
            print(f"line {line}: {fault}")
