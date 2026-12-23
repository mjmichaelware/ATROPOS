#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SCRIPT="$ROOT/scripts/package-installers.sh"
TMP="$(mktemp -d "${TMPDIR:-/tmp}/atropos-installers.XXXXXX")"
trap 'rm -rf "$TMP"' EXIT

printf 'placeholder jar\n' > "$TMP/ATROPOS.jar"
bash "$SCRIPT" "$TMP/ATROPOS.jar" "$TMP/out" >/dev/null
test -f "$TMP/out/atropos.rb"
test -f "$TMP/out/atropos-scoop.json"
test -f "$TMP/out/deb/atropos_0.1.0_all/DEBIAN/control"
grep -Fq 'Package: atropos' "$TMP/out/deb/atropos_0.1.0_all/DEBIAN/control"
grep -Fq 'class Atropos' "$TMP/out/atropos.rb"
grep -Fq '"version": "0.1.0"' "$TMP/out/atropos-scoop.json"

# Somebody else's machine has none of the files of the machine that built this.
if grep -rn 'file://' "$TMP/out/atropos.rb" "$TMP/out/atropos-scoop.json"; then
    echo 'an installer points to a file on the building machine' >&2
    exit 1
fi
JAR_SHA256="$(cut -d' ' -f1 < <(sha256sum "$TMP/ATROPOS.jar" 2>/dev/null || shasum -a 256 "$TMP/ATROPOS.jar"))"
grep -Fq "sha256 \"$JAR_SHA256\"" "$TMP/out/atropos.rb"
grep -Fq "\"hash\": \"$JAR_SHA256\"" "$TMP/out/atropos-scoop.json"
grep -Fq '/ATROPOS.jar" "$@"' "$TMP/out/atropos.rb"
GITHUB_REPOSITORY=someone/theirs ATROPOS_RELEASE_TAG=v9.9.9 bash "$SCRIPT" "$TMP/ATROPOS.jar" "$TMP/theirs" >/dev/null
for made in atropos.rb atropos-scoop.json; do
    grep -Fq 'https://github.com/someone/theirs/releases/download/v9.9.9/ATROPOS.jar' "$TMP/theirs/$made"
done

printf '%s\n' 'ATROPOS_INSTALLER_CONTRACT_OK'
