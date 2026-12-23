"""Reading a document for what it asks for, and holding what was made against it.

    specgraph read plan.md
    specgraph complete plan.md rules.pdf --built ../the-project

`complete` ends with exit code 3 when something that was asked for was not
found, so a script can wait for the day it does not.
"""

from __future__ import annotations

import mimetypes
from pathlib import Path

from .cli_output import output, questions_left
from .errors import ValidationError
from .http_api.document_adapters import DocumentAdapterRegistry
from .http_api.document_security import DocumentSecurityLimits
from .reader import Answers, Seats
from .reader.completion import Completion, check

UNFINISHED = 3
_MARKS = {"kept": "yes", "partly": "partly", "broken": "against it", "missing": "missing", "unclear": "unclear"}


def handle(args=None, settings=None, **_services) -> bool:
    """Runs the command if this group owns it. Returns whether it did."""
    if args.command == "read":
        output(_read(args, settings))
        return True
    if args.command == "complete":
        found = _complete(args, settings)
        if args.json:
            output(found.to_dict())
        else:
            print(report(found))
        if not found.complete:
            raise SystemExit(UNFINISHED)
        return True
    return False


def _read(args, settings) -> dict[str, object]:
    answers = Answers.from_environment(settings.database_path.parent)
    return Seats.from_environment().read(text_of(args.path), answers, questions_left).to_dict()


def _complete(args, settings) -> Completion:
    answers = Answers.from_environment(settings.database_path.parent)
    seats = Seats.from_environment()
    readings = {str(path): seats.read(text_of(path), answers, questions_left) for path in args.path}
    return seats.finish(
        lambda: check(readings, args.built, answers, [*args.path, settings.database_path]), answers, questions_left
    )


def text_of(path: Path) -> str:
    """A document as text. Plain text is taken as it is; a PDF, web page or Word file is turned into text first."""
    if not path.is_file():
        raise ValidationError(f"file not found: {path}")
    raw = path.read_bytes()
    media_type = mimetypes.guess_type(path.name)[0] or "text/plain"
    if path.suffix.casefold() in {".pdf", ".docx", ".html", ".htm", ".xhtml"}:
        limits = DocumentSecurityLimits(max_original_bytes=64 * 1024 * 1024, max_extracted_text_bytes=16 * 1024 * 1024,
                                        max_pdf_pages=2000)
        return DocumentAdapterRegistry(limits).derive_text(
            filename=path.name, declared_media_type=media_type, storage_media_type=None, raw=raw,
        ).derived_text
    try:
        return raw.decode("utf-8-sig")
    except UnicodeDecodeError as error:
        raise ValidationError(f"{path} is not text this can read") from error


def report(found: Completion) -> str:
    """What was found, in the order it was asked for, for somebody who will act on it."""
    lines = []
    for item in found.found:
        lines.append(f"[{_MARKS[item.state]}] {item.statement}  ({item.document}, line {item.asked_on_lines})")
        if item.why:
            lines.append(f"      {item.why}")
        for seen in item.seen if item.state != "missing" else ():
            where = f"{seen.path}:{seen.lines}  " if seen.path else ""
            told = f"{_MARKS.get(seen.verdict.lower(), 'missing')}: " if item.state == "unclear" else ""
            lines.append(f"      {told}{where}{seen.note or seen.words}")
    for question in found.questions:
        lines.append(f"[your call] {question['question']}  ({question['document']}, line {question['lines']})")
    counted = found.to_dict()["states"]
    lines += [
        "",
        f"{counted['kept']} of {len(found.found)} found, {counted['partly']} partly, {counted['missing']} missing, "
        f"{counted['broken']} made to go against it, {counted['unclear']} unclear, {len(found.questions)} for you to decide.",
        f"{len(found.unasked)} files that nothing pointed to, {len(found.not_read)} not read (see --json).",
        "Found means both readers can point at it. It does not mean it runs: that takes running it.",
    ]
    if not found.independent:
        lines.append("Both seats held the same model. A different one as SPECGRAPH_WITNESS_* would be a better check.")
    lines.append("Finished." if found.complete else "Not finished.")
    return "\n".join(lines)


def register(commands, settings) -> None:
    """Adds this group's subcommands to the parser."""
    read = commands.add_parser("read", help="what a document asks for")
    read.add_argument("path", type=Path)

    complete = commands.add_parser("complete", help="whether what documents ask for was made")
    complete.add_argument("path", type=Path, nargs="+")
    complete.add_argument("--built", type=Path, default=Path("."), help="the folder that holds what was made")
    complete.add_argument("--json", action="store_true", help="everything, for a program to read")
