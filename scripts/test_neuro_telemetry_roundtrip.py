#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
"""Sends one telemetry batch to your own Supabase project and reads it back.

Needs SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY or SUPABASE_ANON_KEY in the environment.
Exits with 0 only when the same batch came back, 1 when it did not, 2 when nothing was configured.
"""

import hashlib
import json
import os
import sys
import time
import urllib.error
import urllib.request


def main() -> int:
    url = os.environ.get("SUPABASE_URL", "").rstrip("/")
    key = os.environ.get("SUPABASE_SERVICE_ROLE_KEY") or os.environ.get("SUPABASE_ANON_KEY")
    if not url or not key:
        print("NOT RUN: set SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY or SUPABASE_ANON_KEY")
        return 2

    payload = json.dumps([{"action": "roundtrip_check"}])
    root = hashlib.sha256(payload.encode("utf-8")).hexdigest()
    batch_id = f"roundtrip-check-{time.time_ns()}"
    table = f"{url}/rest/v1/neuro_telemetry"
    headers = {"apikey": key, "Authorization": f"Bearer {key}", "Content-Type": "application/json"}
    row = {"batch_id": batch_id, "trajectory_id": "roundtrip-check", "merkle_root": root, "payload": payload}
    try:
        send = urllib.request.Request(table, json.dumps(row).encode("utf-8"), {**headers, "Prefer": "return=minimal"})
        urllib.request.urlopen(send, timeout=10).close()
        read = urllib.request.Request(f"{table}?batch_id=eq.{batch_id}&select=batch_id,merkle_root", headers=headers)
        with urllib.request.urlopen(read, timeout=10) as answer:
            stored = json.load(answer)
    except (urllib.error.URLError, OSError, ValueError) as failure:
        print(f"FAILED: {failure}")
        return 1
    if stored != [{"batch_id": batch_id, "merkle_root": root}]:
        print(f"FAILED: sent {batch_id}, got back {stored}")
        return 1
    print(f"OK: {batch_id} was stored and read back")
    return 0


if __name__ == "__main__":
    sys.exit(main())
