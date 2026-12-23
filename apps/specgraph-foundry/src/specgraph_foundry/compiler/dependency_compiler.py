import re
from typing import List, Dict, Any, Optional
from .compiler_fingerprints import generate_fingerprint

class DependencyEdge:
    def __init__(self, from_id: str, to_id: str, rule: str, evidence: str):
        self.from_id = from_id
        self.to_id = to_id
        self.rule = rule
        self.evidence = evidence
        self.edge_id = f"dep-{generate_fingerprint(self.identity_payload())[:16]}"

    def identity_payload(self) -> Dict[str, str]:
        return {
            "from_node_id": self.from_id,
            "to_node_id": self.to_id,
            "rule": self.rule,
            "evidence": self.evidence,
        }

    def to_dict(self) -> Dict[str, Any]:
        return {
            "id": self.edge_id,
            "from_node_id": self.from_id,
            "to_node_id": self.to_id,
            "rule": self.rule,
            "evidence": self.evidence,
            "evidence_sha256": generate_fingerprint(self.evidence),
        }

def compile_read_dependencies(
    needs: List[Dict[str, Any]],
    already: List[DependencyEdge],
) -> tuple[List[DependencyEdge], List[Dict[str, Any]]]:
    """The order the readers saw, laid over the order the author wrote.

    The author's own edges come first and are never given up for a reader's.
    A need that would close a circle is returned instead of being dropped:
    two things that each have to come first is something the author must see.
    """
    after: Dict[str, set[str]] = {}
    for edge in already:
        after.setdefault(edge.from_id, set()).add(edge.to_id)

    def reaches(start: str, end: str) -> bool:
        stack, seen = [start], set()
        while stack:
            current = stack.pop()
            if current == end:
                return True
            if current not in seen:
                seen.add(current)
                stack.extend(after.get(current, ()))
        return False

    edges: List[DependencyEdge] = []
    circles: List[Dict[str, Any]] = []
    for need in needs:
        first, then = need["needed"], need["by"]
        if then in after.get(first, ()):
            continue
        if reaches(then, first):
            circles.append(need)
            continue
        after.setdefault(first, set()).add(then)
        edges.append(DependencyEdge(first, then, "READ_NEEDS", need["why"] or "A reader saw it and gave no reason."))
    return edges, circles


def spread_over_blocks(edges: List[DependencyEdge], inside: Dict[str, List[str]]) -> List[DependencyEdge]:
    """An id can hold several atoms. What waits for the id waits for all of them, and all of what waits does."""
    spread = {}
    for edge in edges:
        for first in inside.get(edge.from_id, ()):
            for then in inside.get(edge.to_id, ()):
                if first != then:
                    spread.setdefault((first, then), DependencyEdge(first, then, edge.rule, edge.evidence))
    return list(spread.values())


# `dependsOn: [S-001, S-004]`, as an obligation document writes it.
#
# Unanchored, and matched with finditer rather than match. The markdown
# paragraph accumulator glues an atom's title, its `dependsOn:` line and its
# RESEARCH/IMPL/WIRE triple into one node, and segmentation joins those lines
# into one statement with the newlines collapsed to spaces -- so a
# `dependsOn:` never begins the text it lives in, and an anchored pattern
# found none of the eighty-one in the document this was written against.
DECLARED_DEPENDS_ON_RE = re.compile(r"dependsOn\s*:\s*\[([^\]]*)\]", re.IGNORECASE)


def parse_declared_dependencies(text: str) -> List[List[str]]:
    """Every `dependsOn:` claim in [text], each as its list of ids.

    A list of lists, because one statement can carry several: the accumulator
    that glues an atom to its triple sometimes glues two atoms together too.
    An empty inner list is a real answer -- `dependsOn: []` says this atom is a
    root -- and is kept so the count of declarations stays honest.
    """
    return [
        [ref.strip() for ref in match.group(1).split(",") if ref.strip()]
        for match in DECLARED_DEPENDS_ON_RE.finditer(text)
    ]


def compile_declared_dependencies(
    ordered_statements: List[Dict[str, str]],
    statement_to_requirement: Dict[str, str],
    declared_to_requirement: Dict[str, str],
) -> tuple[List[DependencyEdge], Dict[str, Any]]:
    """The edges the document states outright, rather than the ones inferred.

    An obligation DAG writes its own graph down. Every atom is followed by a
    `dependsOn: [...]` line naming the atoms that must be green first -- 81 of
    them in the document this was written against. Those lines classify as
    DOCUMENT_METADATA, which is correct (an edge is not work), and then nothing
    read them: every execution edge in the graph was inferred by matching
    phrases like "requires" in prose, while the author's own explicit answer
    sat one line below in the source.

    Resolution never guesses. An id becomes an edge only when some requirement
    in the same document declared that id in its own statement. A reference to
    an atom nobody declared is counted as dangling and reported, because "this
    document names 44 atoms and declares 25 of them" is a fact about the source
    that its author should see -- and inferring the missing 19 from position in
    the file would be inventing a graph rather than reading one.

    @param ordered_statements dicts with `statement_id` and `text`, in document
        order.
    @param statement_to_requirement statement id to the requirement stable id
        it produced. A statement that produced none is absent.
    @param declared_to_requirement declared atom id (`S-001`) to the stable id
        of the requirement that declared it.
    @return the edges, and a report of what resolved.
    """
    edges: List[DependencyEdge] = []
    dangling: List[str] = []
    unowned = 0
    declaration_count = 0
    owner: Optional[str] = None

    for entry in ordered_statements:
        statement_id = entry["statement_id"]
        claims = parse_declared_dependencies(entry.get("text", ""))

        # A statement that produced a requirement can own the edges stated in
        # it, and becomes the owner for any that follow. One that produced none
        # -- a heading, a note -- must not take ownership, or an edge would be
        # attributed to a line that is not work and then dropped.
        produced = statement_to_requirement.get(statement_id)
        if produced is not None:
            owner = produced

        for references in claims:
            declaration_count += 1
            if owner is None:
                unowned += 1
                continue
            for reference in references:
                prerequisite = declared_to_requirement.get(reference)
                if prerequisite is None:
                    dangling.append(reference)
                    continue
                if prerequisite == owner:
                    # A self-edge is not an ordering. Keeping it would make the
                    # graph cyclic on a line the document meant as a no-op.
                    continue
                edges.append(DependencyEdge(
                    from_id=prerequisite,
                    to_id=owner,
                    rule="DECLARED_DEPENDS_ON",
                    evidence=f"Source declares dependsOn: {reference}",
                ))

    # Deduplicated, keeping document order. One statement can restate an edge
    # its neighbour already stated, and the graph should carry it once.
    unique: List[DependencyEdge] = []
    seen = set()
    for edge in edges:
        key = (edge.from_id, edge.to_id)
        if key in seen:
            continue
        seen.add(key)
        unique.append(edge)

    report = {
        "declaration_count": declaration_count,
        "edge_count": len(unique),
        "duplicate_edge_count": len(edges) - len(unique),
        "dangling_reference_count": len(dangling),
        "dangling_references": sorted(set(dangling)),
        "unowned_declaration_count": unowned,
        "declared_id_count": len(declared_to_requirement),
    }
    return unique, report
