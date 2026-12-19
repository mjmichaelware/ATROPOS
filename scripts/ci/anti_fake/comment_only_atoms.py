"""Refuses atom IDs planted in comments of a code file whose diff contains no code at all."""
import re

from diff_range import added_lines, is_code

ATOM_ID = re.compile(
    r"\b(?:SD\d+|B-SUP|B|DC|SB|HOE|INV|ST|P20|SG|HIA|PF|DG|OD|RC|NS|TEL|CONV)-[A-Z0-9]+(?:-[A-Z0-9]+)*\b"
    r"|\bAtom\s+\d+\.\d+\b"
)
COMMENT = re.compile(r"^\s*(//|/\*|\*|\*/|#|<!--|--|\"\"\"|''')")


def is_comment_or_blank(line: str) -> bool:
    return not line.strip() or bool(COMMENT.match(line))


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    for _, path in files:
        if not is_code(path):
            continue
        added = added_lines(base, head, path)
        if not added or not all(is_comment_or_blank(l) for l in added):
            continue
        ids = sorted({m.group(0) for l in added for m in ATOM_ID.finditer(l)})
        if ids:
            report.error("comment-only-atom", path,
                         f"atom ID(s) {', '.join(ids[:5])} added only in comments with no code change; implement the atom, do not annotate it")
