"""Refuses newly added placeholder implementations in production code."""
import re

from diff_range import added_lines, is_code, is_test

SELF = "scripts/ci/anti_fake/"  # the gate's own pattern definitions are not placeholders

PLACEHOLDER = re.compile(
    r"\bTODO\((?:\)|\")|\bNotImplementedError\b|\bNotImplementedException\b|\bunimplemented!\(|\btodo!\("
    r"|UnsupportedOperationException\(\s*\"(?i:not (yet )?implemented)"
    r"|\breturn\s+(?i:true|false|null|none|0)\s*;?\s*(//|#)\s*(?i:stub|todo|placeholder|fake)"
)


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    for _, path in files:
        if not is_code(path) or is_test(path) or path.startswith(SELF):
            continue
        hits = [l.strip() for l in added_lines(base, head, path) if PLACEHOLDER.search(l)]
        if hits:
            report.error("placeholder-code", path,
                         f"{len(hits)} placeholder line(s) added to production code, e.g. `{hits[0][:80]}`")
