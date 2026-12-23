"""SD12-RP-06: a signed key written into the code belongs to everyone who can read the repository,
and stays in its history after it is deleted. A token (JWT) that carries an expiry date was issued
by a real service, so adding one is refused. Placeholders carry no such date and pass."""
import base64
import json
import re

from diff_range import added_lines

TOKEN = re.compile(r"eyJ[A-Za-z0-9_-]+\.([A-Za-z0-9_-]{4,})\.[A-Za-z0-9_-]+")


def issued(payload: str) -> dict | None:
    try:
        claims = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
    except ValueError:
        return None
    return claims if isinstance(claims, dict) and "exp" in claims else None


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    for status, path in files:
        if status == "D":
            continue
        for claims in filter(None, map(issued, TOKEN.findall("\n".join(added_lines(base, head, path))))):
            report.error("embedded-key", path,
                         f"holds a real key (role {claims.get('role', 'unknown')}); read it from the environment, "
                         "and replace it at the service: it is public from now on")
            break
