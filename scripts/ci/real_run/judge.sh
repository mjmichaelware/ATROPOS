#!/usr/bin/env bash
# Runs the generated program on texts whose counts are known. It never looks at the project's own tests.
set -uo pipefail
cd "$1" || exit 1
main="$(ls main.py src/main.py */main.py */__main__.py 2> /dev/null | head -1)"
[ -n "$main" ] || { echo "no program to start"; exit 1; }
expect() {
    local got
    got="$(printf "$1" | timeout 20 python3 "$main" 2>&1)"
    [ "$got" = "$2" ] && return 0
    printf 'for %q\nexpected: %s\ngot:      %s\n' "$1" "$2" "$got"
    return 1
}
expect 'one two\nthree\n' $'lines: 2\nwords: 3\ncharacters: 14' &&
    expect '' $'lines: 0\nwords: 0\ncharacters: 0' &&
    expect 'a  b\n\nc d e\n' $'lines: 3\nwords: 5\ncharacters: 12'
