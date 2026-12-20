#!/usr/bin/env python3
"""SD12-AF-08: compare the engine's range audit with this gate.

    python3 agreement.py <gate-keys> <engine-keys>

Both files hold "module <name>" lines (the rules each side runs) and "error <title>|<path>" lines.
Errors are compared only for modules both sides run. Exit 1 if they disagree there. Modules only
the gate runs are listed as not yet in the engine; the gate cannot retire while any remain.
"""
import sys


def load(path: str) -> tuple[set[str], set[str]]:
    modules, errors = set(), set()
    with open(path, encoding="utf-8") as f:
        for line in f:
            kind, _, value = line.rstrip("\n").partition(" ")
            (modules if kind == "module" else errors if kind == "error" else set()).add(value)
    return modules, errors


TITLES = {
    "loc_limits": {"loc-hard-cap"}, "placeholders": {"placeholder-code"}, "comment_only_atoms": {"comment-only-atom"},
    "test_frameworks": {"foreign-test-framework"}, "ledger_claims": {"ledger-claim-without-code", "ledger-claim-unbalanced"},
}


def compare(gate: tuple[set[str], set[str]], engine: tuple[set[str], set[str]]) -> tuple[list[str], list[str], list[str]]:
    shared = gate[0] & engine[0]
    titles = set().union(*(TITLES.get(m, set()) for m in shared)) if shared else set()
    def scoped(errors: set[str]) -> set[str]:
        return {e for e in errors if e.split("|", 1)[0] in titles}
    only_gate = sorted(scoped(gate[1]) - scoped(engine[1]))
    only_engine = sorted(scoped(engine[1]) - scoped(gate[1]))
    missing = sorted(gate[0] - engine[0])
    return only_gate, only_engine, missing


def main() -> int:
    only_gate, only_engine, missing = compare(load(sys.argv[1]), load(sys.argv[2]))
    for e in only_gate:
        print(f"::error title=engine-disagrees::gate reports {e}, engine does not")
    for e in only_engine:
        print(f"::error title=engine-disagrees::engine reports {e}, gate does not")
    print(f"agreement: {'DISAGREE' if only_gate or only_engine else 'AGREE'}; "
          f"rule modules not yet in the engine ({len(missing)}): {', '.join(missing) or 'none'}")
    return 1 if only_gate or only_engine else 0


if __name__ == "__main__":
    sys.exit(main())
