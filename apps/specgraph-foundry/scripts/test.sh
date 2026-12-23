#!/usr/bin/env bash

set -euo pipefail

cd "$(dirname "$0")/.."

export PYTHONPATH="$PWD/src"

# A throwaway database, so that running the tests leaves nothing behind.
SPECGRAPH_DATABASE_PATH="$(mktemp -d)/specgraph.sqlite3"
export SPECGRAPH_DATABASE_PATH
trap 'rm -rf "$(dirname "$SPECGRAPH_DATABASE_PATH")"' EXIT

python3 -m compileall -q src
python3 -m pytest -q tests
python3 scripts/check_licenses.py
python3 -m specgraph_foundry init
python3 -m specgraph_foundry doctor
