from typing import Any, Callable, Dict, List, Optional
from .proof import build_proof_bundle, compute_frontier_metrics
from .source_coordinates import SourceCoordinates, compute_sha256
from .document_ir import DocumentNode, generate_stable_id, STRUCTURAL_ROLES
from .format_adapters import parse_markdown_to_ir, repair_wrapped_text, wrap_damage_ratio, WRAP_DAMAGE_RATIO
from .structural_validation import StructuralValidator, ValidationFinding, QuarantineResult
from .requirement_ir import CanonicalRequirementIR
from .provenance import ProvGraph
from .source_authority import AuthorityRegistry, SourceAuthority
from .semantic_relations import evaluate_semantic_relation, SemanticRelation
from .dependency_compiler import (
    DependencyEdge,
    compile_declared_dependencies,
    compile_read_dependencies,
    spread_over_blocks,
)
from .read_requirements import (
    atoms_of_declared_ids,
    left_open,
    needs_from,
    refused,
    relations_from,
    requirements_from,
)
from .graph_validation import validate_graph_invariants, compute_graph_metrics
from .shacl_validation import validate_graph as validate_shacl
from .unresolved_tracker import UnresolvedTracker
from .execution_dag import build_execution_dag
from .applicability import ApplicabilityTracker, evaluate_research_applicability
from .compiler_replay import (
    CompilerEventLog,
    build_event_log_manifest,
    verify_event_log_manifest,
)
from .compiler_fingerprints import generate_fingerprint
from .proof_bundle import verify_proof_bundle
from ..reader import Answers, Reading, Seats


class SpecGraphCompiler:
    """Compiles a document into requirements, their order, and the evidence for both.

    What the document asks for is read by whoever sits in `seats`, by default
    whoever the environment names. Nobody there means no compile: there is no
    word list to fall back on, because a list only finds the wordings it was
    given and says nothing about the ones it missed.
    """

    def __init__(
        self,
        project_id: str,
        compiler_namespace: str = "specgraph-v1",
        seats: Optional[Seats] = None,
        answers: Optional[Answers] = None,
        told: Callable[[int], None] = lambda left: None,
    ):
        self.project_id = project_id
        self.seats = seats
        self.answers = answers
        self.told = told
        self.compiler_namespace = compiler_namespace
        self.event_log = CompilerEventLog()
        self.prov_graph = ProvGraph()
        self.authority_registry = AuthorityRegistry()

    def compile(self, filename: str, content: bytes, media_type: str = "text/markdown") -> Dict[str, Any]:
        source_sha256 = compute_sha256(content)
        pass_fp = source_sha256[:16]
        source_document_id = f"doc-{pass_fp}"
        self.event_log.record_event("RawSourceIngestion", content, {"sha256": source_sha256, "filename": filename, "media_type": media_type})

        self.prov_graph.add_entity(f"doc-raw-{source_sha256[:16]}", "RawSource", filename, {"sha256": source_sha256})
        self.prov_graph.add_agent("compiler-agent", "Compiler", "SpecGraph Compiler")

        text_content = content.decode("utf-8", errors="strict")

        # Repaired before parsing, and said out loud. A document whose lines
        # were shredded by a PDF extractor has no structure left for the parser
        # to find, and silently repairing it would make two runs over visibly
        # different text claim the same provenance.
        damage = wrap_damage_ratio(text_content)
        wrap_repaired = damage >= WRAP_DAMAGE_RATIO
        if wrap_repaired:
            text_content = repair_wrapped_text(text_content)
        self.event_log.record_event(
            "WrapDamageRepair",
            {"single_token_line_ratio": round(damage, 4), "threshold": WRAP_DAMAGE_RATIO},
            {"repaired": wrap_repaired, "repaired_sha256": compute_sha256(text_content.encode("utf-8"))}
        )

        root_node = parse_markdown_to_ir(self.project_id, source_sha256, text_content)
        self.event_log.record_event("FormatAdapter", text_content, root_node.to_dict())

        validator = StructuralValidator(source_sha256=source_sha256, raw_content=content)
        quarantine_result = validator.validate(root_node)
        self.event_log.record_event("StructuralValidation", root_node.to_dict(), quarantine_result.to_dict())

        quarantined_ids = set(n.node_id for n, _ in quarantine_result.quarantined)
        def _prune_quarantined(node):
            node.children = [c for c in node.children if c.node_id not in quarantined_ids]
            for child in node.children:
                _prune_quarantined(child)
        _prune_quarantined(root_node)

        reading = self._read(text_content)
        self.event_log.record_event("Reading", text_content, reading.to_dict())

        canonical_reqs = requirements_from(
            reading, self.project_id, self.compiler_namespace, source_document_id, source_sha256
        )
        self.event_log.record_event(
            "CanonicalRequirementIR", reading.to_dict(), [r.to_dict() for r in canonical_reqs]
        )

        semantic_relations = relations_from(reading, canonical_reqs) + self._same_words(canonical_reqs)
        self.event_log.record_event("DuplicateAndConflictResolution", [r.to_dict() for r in canonical_reqs], [rel.to_dict() for rel in semantic_relations])

        authority_nodes = [{
            "id": r.stable_id, "title": r.canonical_statement,
            "canonical_statement": r.canonical_statement,
            "coordinates": r.coordinates.to_dict() if r.coordinates else {},
            "node_type": "ATOM",
        } for r in canonical_reqs]
        authority_edges = [{"from_node_id": rel.from_req_id, "to_node_id": rel.to_req_id, "edge_type": rel.relation_type} for rel in semantic_relations]

        # The order the author wrote down, before the order the readers saw.
        ordered_blocks, inside, empty_blocks = atoms_of_declared_ids(text_content, reading, canonical_reqs)
        first_of_block = {name: atoms[0] for name, atoms in inside.items() if atoms}
        declared_edges, declared_report = compile_declared_dependencies(
            ordered_blocks, first_of_block, first_of_block
        )
        self.event_log.record_event(
            "DeclaredDependencyCompilation", ordered_blocks, declared_report
        )
        blocks = {atoms[0]: atoms for atoms in inside.values() if atoms}
        declared_edges = spread_over_blocks(declared_edges, blocks)
        read_edges, circles = compile_read_dependencies(needs_from(reading, canonical_reqs), declared_edges)
        dependency_edges = declared_edges + read_edges

        unresolved_tracker = UnresolvedTracker(self.project_id, source_sha256, pass_fp)
        left_open(reading, text_content, empty_blocks, unresolved_tracker)
        _ask_about_circles(circles, canonical_reqs, unresolved_tracker)
        _attach_dependency_support(canonical_reqs, dependency_edges)
        self.event_log.record_event("DependencyCompilation", [r.to_dict() for r in canonical_reqs], [d.to_dict() for d in dependency_edges])

        all_edges = authority_edges + [{"from_node_id": d.from_id, "to_node_id": d.to_id, "edge_type": d.rule} for d in dependency_edges]
        validation_findings = validate_graph_invariants(nodes=authority_nodes, edges=all_edges, enforce_acyclic=True)
        authority_graph_metrics = compute_graph_metrics(authority_nodes, all_edges)
        self.event_log.record_event("GraphValidation", authority_nodes, validation_findings)

        shacl_result = validate_shacl({
            "nodes": authority_nodes,
            "edges": all_edges,
            "proposals": [],
        })
        self.event_log.record_event("SHACLValidation", {"nodes": len(authority_nodes), "edges": len(all_edges)}, shacl_result)

        # `all_edges`, not `authority_edges`. The dependency compiler's output
        # was assembled two statements above, validated, SHACL-checked -- and
        # then withheld from the one consumer that decides build order, so the
        # execution graph came out as isolated nodes with no edges at all.
        exec_dag = build_execution_dag(
            atoms=[r.to_dict() for r in canonical_reqs],
            authority_edges=all_edges,
            resolved_unresolved_ids=set(),
        )
        _attach_execution_support(canonical_reqs, exec_dag)
        execution_graph_metrics = compute_graph_metrics(
            exec_dag.get("nodes", []),
            exec_dag.get("edges", []),
        )

        applicability = ApplicabilityTracker()
        for req_dict in [r.to_dict() for r in canonical_reqs]:
            app_state = evaluate_research_applicability(req_dict)
            applicability.set_applicability(req_dict["stable_id"], app_state)

        requirements_payload = [r.to_dict() for r in canonical_reqs]
        relations_payload = [rel.to_dict() for rel in semantic_relations]
        dependencies_payload = [d.to_dict() for d in dependency_edges]
        unresolved_payload = unresolved_tracker.to_list()
        proof_bundle = build_proof_bundle(
            compiler_namespace=self.compiler_namespace,
            source_document_id=source_document_id,
            source_sha256=source_sha256,
            requirements=requirements_payload,
            unresolved_records=unresolved_payload,
            relations=relations_payload,
            dependencies=dependencies_payload,
            execution_dag=exec_dag,
            authority_graph_metrics=authority_graph_metrics,
            execution_graph_metrics=execution_graph_metrics,
            shacl_result=shacl_result,
            validation_findings=validation_findings,
        )
        proof_bundle_verification = verify_proof_bundle(proof_bundle)
        event_log_payload = self.event_log.to_list()
        event_log_manifest = build_event_log_manifest(event_log_payload)
        event_log_verification = verify_event_log_manifest(
            event_log_payload,
            event_log_manifest,
        )

        return {
            "fingerprint": generate_fingerprint(requirements_payload),
            "requirements": requirements_payload,
            # What was considered and not kept, with the reason. A sentence
            # that vanished cannot be told from one the author never wrote.
            "rejected_candidates": refused(reading),
            "reading": {
                "line_count": reading.line_count,
                "lines_only_some_readings_accounted_for": reading.thin_lines,
                "looked_at_twice": reading.looked_again,
                "readers": reading.readers,
                "witnesses": reading.witnesses,
                "independent_witness": reading.independent,
                "open_questions": len(unresolved_payload),
            },
            "relations": relations_payload,
            "dependencies": dependencies_payload,
            "declared_dependencies": declared_report,
            "validation_findings": validation_findings,
            "authority_graph_metrics": authority_graph_metrics,
            "shacl_validation": shacl_result,
            "execution_dag": exec_dag,
            "execution_graph_metrics": execution_graph_metrics,
            "applicability": applicability.to_list(),
            "unresolved_records": unresolved_payload,
            "structural_validation": quarantine_result.to_dict(),
            "proof_bundle": proof_bundle,
            "proof_bundle_verification": proof_bundle_verification,
            "event_log": event_log_payload,
            "event_log_manifest": event_log_manifest,
            "event_log_verification": event_log_verification,
        }

    def _read(self, text: str) -> Reading:
        seats = self.seats or Seats.from_environment()
        answers = self.answers if self.answers is not None else Answers.from_environment()
        return seats.read(text, answers, self.told)

    def _same_words(self, requirements: List[CanonicalRequirementIR]) -> List[SemanticRelation]:
        """Atoms that differ in strength alone, which only their words can show."""
        alike: Dict[str, List[CanonicalRequirementIR]] = {}
        for req in requirements:
            alike.setdefault(req.canonical_statement.casefold().strip(), []).append(req)
        found = [
            evaluate_semantic_relation(a, b, self.authority_registry)
            for group in alike.values() for i, a in enumerate(group) for b in group[i + 1:]
        ]
        return [relation for relation in found if relation]


def _ask_about_circles(
    circles: List[Dict[str, Any]],
    requirements: List[CanonicalRequirementIR],
    tracker: UnresolvedTracker,
) -> None:
    by_id = {req.stable_id: req for req in requirements}
    for circle in circles:
        first, then = by_id[circle["needed"]], by_id[circle["by"]]
        tracker.register_unresolved(
            original_text=then.original_statement,
            coordinates=then.coordinates,
            failed_rules=["EACH_NEEDS_THE_OTHER_FIRST"],
            conflicts=[
                f"Which comes first: \"{first.canonical_statement}\" or \"{then.canonical_statement}\"? "
                "Each seems to need the other."
            ],
        )


def _attach_dependency_support(
    requirements: List[CanonicalRequirementIR],
    dependency_edges: List[DependencyEdge],
) -> None:
    req_map = {req.stable_id: req for req in requirements}
    predecessors: Dict[str, set[str]] = {req.stable_id: set() for req in requirements}
    successors: Dict[str, set[str]] = {req.stable_id: set() for req in requirements}

    for edge in dependency_edges:
        if edge.from_id not in req_map or edge.to_id not in req_map:
            continue
        successors[edge.from_id].add(edge.to_id)
        predecessors[edge.to_id].add(edge.from_id)

    for req in requirements:
        req.predecessor_ids = sorted(predecessors[req.stable_id])
        req.successor_ids = sorted(successors[req.stable_id])
        req.artifact_hashes["dependency_support_sha256"] = generate_fingerprint({
            "predecessor_ids": req.predecessor_ids,
            "successor_ids": req.successor_ids,
        })


def _attach_execution_support(
    requirements: List[CanonicalRequirementIR],
    execution_dag: Dict[str, Any],
) -> None:
    node_by_atom = {
        node.get("source_atom_id"): node.get("id")
        for node in execution_dag.get("nodes", [])
        if node.get("source_atom_id")
    }
    readiness = execution_dag.get("ready_states", {})

    for req in requirements:
        node_id = node_by_atom.get(req.stable_id)
        req.execution_node_id = node_id
        if node_id and readiness.get(node_id) == "READY":
            req.completion_state = "READY"
        req.artifact_hashes["execution_support_sha256"] = generate_fingerprint({
            "execution_node_id": req.execution_node_id,
            "completion_state": req.completion_state,
        })












