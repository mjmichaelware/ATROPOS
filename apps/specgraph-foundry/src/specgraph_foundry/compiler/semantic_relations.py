from typing import Dict, Any, Optional
from .requirement_ir import CanonicalRequirementIR
from .compiler_fingerprints import generate_fingerprint

class SemanticRelation:
    def __init__(
        self,
        from_req_id: str,
        to_req_id: str,
        relation_type: str,
        rationale: str,
        confidence: float = 1.0,
        inferred: bool = True
    ):
        self.from_req_id = from_req_id
        self.to_req_id = to_req_id
        self.relation_type = relation_type
        self.rationale = rationale
        self.confidence = confidence
        self.inferred = inferred
        self.relation_id = f"rel-{generate_fingerprint(self.identity_payload())[:16]}"

    def identity_payload(self) -> Dict[str, Any]:
        return {
            "from_atom_id": self.from_req_id,
            "to_atom_id": self.to_req_id,
            "relation_type": self.relation_type,
            "rationale": self.rationale,
            "confidence": self.confidence,
            "inferred": self.inferred,
        }

    def to_dict(self) -> Dict[str, Any]:
        return {
            "id": self.relation_id,
            "from_atom_id": self.from_req_id,
            "to_atom_id": self.to_req_id,
            "relation_type": self.relation_type,
            "rationale": self.rationale,
            "rationale_sha256": generate_fingerprint(self.rationale),
            "confidence": self.confidence,
            "inferred": self.inferred
        }

def evaluate_semantic_relation(
    req_a: CanonicalRequirementIR,
    req_b: CanonicalRequirementIR,
    precedence_resolver = None
) -> Optional[SemanticRelation]:
    """
    What can be said about two requirements without understanding them: whether
    their words are the same, and which source then wins.

    It used to count shared words for everything else, which made "must delete"
    and "must not delete" near twins and two ways of saying one thing strangers.
    Whether different words mean the same, refine or contradict each other is
    for a reading to say (see `read_requirements.relations_from`).
    """
    if req_a.stable_id == req_b.stable_id:
        return None

    text_a = req_a.canonical_statement.lower().strip()
    text_b = req_b.canonical_statement.lower().strip()

    if text_a == text_b:
        supersession = _authority_supersession_relation(
            req_a,
            req_b,
            precedence_resolver,
            1.0,
        )
        if supersession:
            return supersession
        if getattr(req_a, "source_document_id", None) != getattr(req_b, "source_document_id", None):
            return SemanticRelation(
                req_a.stable_id, req_b.stable_id, "EXACT_MATCH",
                "Identical canonical statement text across unresolved source authorities.",
            )
        return SemanticRelation(
            req_a.stable_id, req_b.stable_id, "DUPLICATES",
            "Identical canonical statement text."
        )

    return None


def _authority_supersession_relation(
    req_a: CanonicalRequirementIR,
    req_b: CanonicalRequirementIR,
    precedence_resolver: Any,
    confidence: float,
) -> Optional[SemanticRelation]:
    if not precedence_resolver:
        return None

    doc_a = getattr(req_a, "source_document_id", None)
    doc_b = getattr(req_b, "source_document_id", None)
    if not doc_a or not doc_b or doc_a == doc_b:
        return None

    winner = precedence_resolver.resolve_precedence(doc_a, doc_b)
    if winner == doc_a:
        return SemanticRelation(
            req_a.stable_id, req_b.stable_id, "SUPERSEDES",
            f"Source authority '{doc_a}' has precedence over '{doc_b}'.",
            confidence=confidence,
            inferred=False,
        )
    if winner == doc_b:
        return SemanticRelation(
            req_b.stable_id, req_a.stable_id, "SUPERSEDES",
            f"Source authority '{doc_b}' has precedence over '{doc_a}'.",
            confidence=confidence,
            inferred=False,
        )
    return None
