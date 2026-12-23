#!/usr/bin/env bash
# Drives the finished program from an empty folder and judges what comes out without asking it.
set -uo pipefail
jar="$1"
here="$(cd "$(dirname "$0")" && pwd)"
work="$(mktemp -d)"
cd "$work" || exit 1
failed=()

ask() {
    echo "::group::atropos $*"
    local started=$SECONDS
    timeout "${LIMIT:-300}" java -jar "$jar" "$@" < /dev/null > last.txt 2>&1
    local code=$?
    cat last.txt
    echo "exit $code after $((SECONDS - started)) s"
    echo "::endgroup::"
    return $code
}

check() {
    local name="$1"; shift
    if "$@"; then echo "OK      $name"; else echo "FAILED  $name"; failed+=("$name"); fi
}

says() { grep -qF -- "$1" last.txt; }

ask help
check "help prints the commands" says "/factory"

server="\"command\": \"$(command -v python3)\", \"args\": [\"$here/tool_server.py\"]"
echo "{\"mcpServers\": {\"tally\": {$server}}}" > mcp.json
ask mcp list
check "a tool server nobody switched on stays off, and says how to switch it on" says '"enabled": true'
echo "{\"mcpServers\": {\"tally\": {$server, \"enabled\": true, \"community\": false, \"tools\": [\"add\"]}}}" > mcp.json
ask mcp list
check "a real tool server is found healthy" says "tally health=healthy"
ask mcp call tally add '{"a": 19, "b": 23}'
check "its tool really answers" says "42"

ask factory plan "$(cat "$here/request.txt")"
LIMIT=2700 ask factory run "$(cat "$here/request.txt")"
check "the factory run ends without an error" test $? -eq 0

project="$(find .atropos/generated-projects -mindepth 1 -maxdepth 1 -type d 2> /dev/null | head -1)"
if [ -n "$project" ]; then
    echo "::group::what it wrote"
    find "$project" -type f -not -path '*/.git/*' -size -40k | sort | while read -r file; do
        echo "--- ${file#"$project"/}"; cat "$file"; echo
    done
    git -C "$project" log --oneline 2>&1 | head
    echo "::endgroup::"
    check "the program does what was asked" bash "$here/judge.sh" "$project"
else
    check "the factory wrote a project" false
fi

find .atropos/research -name '*.md' -size -200k 2> /dev/null | while read -r file; do
    echo "::group::$file"; cat "$file"; echo "::endgroup::"
done

echo
echo "failed: ${#failed[@]}"
printf '  %s\n' "${failed[@]}"
[ "${#failed[@]}" -eq 0 ]
