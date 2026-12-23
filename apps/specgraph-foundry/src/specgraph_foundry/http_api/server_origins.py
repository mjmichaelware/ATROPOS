"""Which origins and hosts this server answers to, and which paths are artifact downloads.

Small patterns and predicates. Their own module because the request path, the
response path and the handler factory all consult them, and each was split out
of the others.
"""

from __future__ import annotations

import os
import re

_ARTIFACT_DOWNLOAD_RE = re.compile(
    r"^/v1/artifact-downloads/[A-Za-z0-9_\-]+\.[A-Za-z0-9_\-]+$"
)


def is_origin_allowed(origin: str, allowed_origins: set[str]) -> bool:
    """Whether ``origin`` was named by whoever runs this server.

    A star in a named origin stands for one run of letters and digits. Hosts such
    as Vercel give every deployment a new address, which nobody can name ahead:
    ``https://my-app-*-my-team.vercel.app`` covers them all and nothing else.
    """
    if "*" in origin:
        return False
    if origin in allowed_origins:
        return True
    # A browser always names an origin in lower case.
    return any(
        re.fullmatch(
            "[a-z0-9]+".join(re.escape(part) for part in named.lower().split("*")),
            origin,
        )
        for named in allowed_origins
        if "*" in named
    )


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
