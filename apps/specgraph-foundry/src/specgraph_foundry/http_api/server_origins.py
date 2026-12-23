"""Which origins and hosts this server answers to, and which paths are artifact downloads.

Small patterns and predicates. Their own module because the request path, the
response path and the handler factory all consult them, and each was split out
of the others.
"""

from __future__ import annotations

import os
import re

_VERCEL_PROJECT_DEPLOYMENT_ORIGIN = re.compile(
    r"^https://specgraph-foundry-[a-z0-9]+-MichaelAPWares-projects\.vercel\.app$",
    # A browser always names an origin in lower case.
    re.IGNORECASE,
)


_ARTIFACT_DOWNLOAD_RE = re.compile(
    r"^/v1/artifact-downloads/[A-Za-z0-9_\-]+\.[A-Za-z0-9_\-]+$"
)


def is_origin_allowed(origin: str, allowed_origins: set[str]) -> bool:
    if origin in allowed_origins:
        return True
    return bool(_VERCEL_PROJECT_DEPLOYMENT_ORIGIN.match(origin))


def parse_allowed_hosts() -> tuple[str, ...]:
    raw = os.environ.get(
        "SPECGRAPH_ALLOWED_HOSTS",
        "127.0.0.1,localhost",
    )
    return tuple(
        item.strip()
        for item in raw.split(",")
        if item.strip()
    )
