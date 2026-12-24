"""What a reading becomes in the compiler: requirements, relations, order, and what stayed open."""

from typing import Any, Dict, List

from ..reader import Atom, Reading
from .compiler_fingerprints import generate_fingerprint
from .declared_ids import declared_blocks, first_blocks
from .requirement_ir import CanonicalRequirementIR
from .semantic_relations import SemanticRelation
from .source_coordinates import SourceCoordinates
from .unresolved_tracker import UnresolvedTracker

WAYS = 3
SEATS = 2

_RELATION = {"SAME": "DUPLICATES", "REFINES": "REFINES", "CONFLICTS": "CONFLICTS_WITH"}


def requirements_from(
    reading: Reading, project_id: str, namespace: str, source_document_id: str, source_sha256: str,
) -> List[CanonicalRequirementIR]:
    """One requirement for each atom, in the reading's order."""
    return [
        _requirement(atom, project_id, namespace, source_document_id, source_sha256) for atom in reading.atoms
    ]


def _requirement(
    atom: Atom, project_id: str, namespace: str, source_document_id: str, source_sha256: str,
) -> CanonicalRequirementIR:
    coordinates = SourceCoordinates(atom.byte_start, atom.byte_end, atom.line_start, atom.line_end)
    force = atom.strength.upper()
    identity = generate_fingerprint({
        "compiler_namespace": namespace,
        "project_id": project_id,
        "source_document_id": source_document_id,
        "source_sha256": source_sha256,
        "lines": atom.lines,
        "canonical_statement": atom.statement,
        "force": force,
    })
    conditional = atom.statement != atom.then
    return CanonicalRequirementIR(
        stable_id=f"atom-{identity[:16]}",
        coordinates=coordinates,
        original_statement=atom.quote,
        canonical_statement=atom.statement,
        actor=atom.part or "unspecified",
        force=force,
        trigger=atom.when if conditional else None,
        domains=list(atom.kinds),
        verification_methods=list(atom.checks),
        quality_findings=_findings(atom),
        source_document_id=source_document_id,
        source_version=source_sha256,
        source_sha256=source_sha256,
        source_artifact_id=f"sha256:{source_sha256}",
        semantic_owner=f"specgraph.compiler.{atom.kinds[0].lower() if atom.kinds else 'unsorted'}",
        acceptance_predicate=(
            "Accepted only when source SHA-256, exact coordinates, canonical statement, authority "
            "classification, and downstream verification evidence agree deterministically."
        ),
        confidence=round(len(atom.readings) / WAYS, 4),
        source_lines=atom.lines,
        artifact_hashes={"source_sha256": source_sha256, "atom_identity_sha256": identity},
    )


def _findings(atom: Atom) -> List[Dict[str, str]]:
    findings = []
    if atom.other_reading:
        findings.append({
            "severity": "WARNING", "code": "CAN_BE_READ_TWO_WAYS",
            "message": f"The same words can also be read as: {atom.other_reading}",
        })
    if len(atom.readings) == 1:
        findings.append({
            "severity": "INFO", "code": "SEEN_BY_ONE_READING",
            "message": f"Only the {atom.readings[0]} reading found this; both judges kept it.",
        })
    if not atom.kinds:
        findings.append({
            "severity": "WARNING", "code": "UNSORTED",
            "message": "No usable answer said what this is about.",
        })
    return findings


def relations_from(reading: Reading, requirements: List[CanonicalRequirementIR]) -> List[SemanticRelation]:
    """How atoms bear on each other, as the readers saw it. What has to come first is not here but in the order."""
    ids = {atom.number: req.stable_id for atom, req in zip(reading.atoms, requirements)}
    return [
        SemanticRelation(
            ids[link.first], ids[link.second], _RELATION[link.kind],
            link.why or "Seen by a reader who gave no reason.", confidence=link.seats / SEATS,
        )
        for link in reading.links if link.kind in _RELATION
    ]


def needs_from(reading: Reading, requirements: List[CanonicalRequirementIR]) -> List[Dict[str, Any]]:
    """What has to be there first, the links both seats saw before those only one did."""
    ids = {atom.number: req.stable_id for atom, req in zip(reading.atoms, requirements)}
    found = [link for link in reading.links if link.kind == "NEEDS"]
    return [
        {"needed": ids[link.second], "by": ids[link.first], "why": link.why, "seats": link.seats}
        for link in sorted(found, key=lambda link: -link.seats)
    ]


def atoms_of_declared_ids(
    text: str, reading: Reading, requirements: List[CanonicalRequirementIR],
) -> tuple[List[Dict[str, str]], Dict[str, List[str]], List[Any]]:
    """The author's own blocks, the requirements inside each, and the ids no reading found anything in."""
    blocks = first_blocks(declared_blocks(text))
    inside = {
        name: [
            req.stable_id for atom, req in zip(reading.atoms, requirements)
            if any(block.line_start <= line <= block.line_end for line in _numbers(atom.lines))
        ]
        for name, block in blocks.items()
    }
    ordered = [{"statement_id": name, "text": block.text} for name, block in blocks.items()]
    empty = [block for name, block in blocks.items() if not inside[name]]
    return ordered, inside, empty


def _numbers(lines: str) -> List[int]:
    numbers: List[int] = []
    for part in lines.split(","):
        first, _, last = part.strip().partition("-")
        numbers += range(int(first), int(last or first) + 1)
    return numbers


def left_open(reading: Reading, text: str, empty_blocks: List[Any], tracker: UnresolvedTracker) -> None:
    """Everything only the author can answer."""
    source = text.split("\n")
    starts = [0]
    for line in source:
        starts.append(starts[-1] + len(line.encode("utf-8")) + 1)

    def ask(question: str, rule: str, first: int, last: int) -> None:
        tracker.register_unresolved(
            original_text="\n".join(source[first - 1:last]),
            coordinates=SourceCoordinates(starts[first - 1], starts[last] - 1, first, last),
            failed_rules=[rule],
            conflicts=[question],
        )

    for item in reading.questions:
        lines = _numbers(item["lines"])
        ask(item["question"], "ONLY_THE_AUTHOR_KNOWS", lines[0], lines[-1])
    for block in empty_blocks:
        ask(
            f"{block.declared_id} is declared here, but nobody found anything asked for in it. What should it do?",
            "DECLARED_BUT_EMPTY", block.line_start, block.line_end,
        )


def refused(reading: Reading) -> List[Dict[str, str]]:
    """What was considered and not kept, with the reason, so that nothing disappears without a trace."""
    return [
        {"lines": item["lines"], "text": item["said"], "role": "NOT_ASKED_FOR", "reason": item["why"]}
        for item in reading.dropped
    ] + [
        {"lines": item["lines"], "text": item["said"], "role": "OVERRULED",
         "reason": f"Lines {item['by_lines']} put this above it: {item['stands']}"}
        for item in reading.overruled
    ] + [
        {"lines": item["lines"], "text": item["claim"], "role": "REJECTED_IN_THE_TEXT", "reason": item["why"]}
        for item in reading.fallen
    ]
