"""The `demo` command: ingests a tiny built-in document and shows every stage.

Runs only when asked for by name. It used to sit at the end of `cli.main`,
where any command whose handler did not report itself as handled fell into it.
"""

from __future__ import annotations

import uuid

from .cli_output import output, questions_left


def handle(
    args=None,
    atoms=None,
    graphs=None,
    ingestion=None,
    projects=None,
    research=None,
    **_services,
) -> bool:
    """Runs the command if this group owns it. Returns whether it did."""
    if args.command != "demo":
        return False

    suffix = uuid.uuid4().hex[:8]

    project = projects.create(
        f"demo-{suffix}",
        "SpecGraph Demonstration",
    )

    document = ingestion.ingest_text(
        project_id=str(project["id"]),
        title="Demo authority",
        content=(
            "# Contract\n"
            "Contracts must exist before implementation.\n\n"
            "## Verification\n"
            "Implementation must pass independent verification.\n"
        ),
        chunk_bytes=48,
    )

    extraction = atoms.extract_document(
        str(document["id"]),
        told=questions_left,
    )

    graph = graphs.create(
        str(project["id"]),
        "Demo Execution DAG",
        "EXECUTION",
        True,
    )

    contract = graphs.add_node(
        str(graph["id"]),
        "contract",
        "BATCH",
        "Define contract",
    )

    implementation = graphs.add_node(
        str(graph["id"]),
        "implementation",
        "BATCH",
        "Implement service",
    )

    verification = graphs.add_node(
        str(graph["id"]),
        "verification",
        "GATE",
        "Verify service",
    )

    graphs.add_edge(
        str(graph["id"]),
        str(contract["id"]),
        str(implementation["id"]),
        "MUST_PRECEDE",
    )

    graphs.add_edge(
        str(graph["id"]),
        str(implementation["id"]),
        str(verification["id"]),
        "MUST_PRECEDE",
    )

    output(
        {
            "project": project,
            "document": document,
            "extraction": extraction,
            "document_verification": (
                ingestion.verify_document(
                    str(document["id"])
                )
            ),
            "gap_matrix": research.gap_matrix(
                str(project["id"])
            ),
            "graph": graphs.get(
                str(graph["id"])
            ),
            "ready_nodes": graphs.ready_nodes(
                str(graph["id"])
            ),
        }
    )
    return True


def register(commands, settings) -> None:
    """Adds this group's subcommand to the parser."""
    commands.add_parser("demo")
