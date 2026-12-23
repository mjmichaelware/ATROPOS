import argparse
import sys

from .atoms import AtomService
from .config import Settings
from .database import Database
from .errors import SpecGraphError
from .ingestion import IngestionService
from .research import ResearchService
from .planning import PlanningService
from .exports import ExportService
from .execution import ExecutionService
from .routing import RoutingService
from .services import GraphService, ProjectService
from . import (
    cli_demo_command,
    cli_document_commands,
    cli_execution_commands,
    cli_export_commands,
    cli_planning_commands,
    cli_project_commands,
    cli_reading_commands,
    cli_research_commands,
    cli_routing_commands,
)

#: Tried in order; the first group that owns the command handles it.
COMMAND_GROUPS = (
    cli_project_commands,
    cli_document_commands,
    cli_reading_commands,
    cli_research_commands,
    cli_planning_commands,
    cli_export_commands,
    cli_execution_commands,
    cli_routing_commands,
    cli_demo_command,
)


def build_parser() -> argparse.ArgumentParser:
    settings = Settings.from_environment()

    parser = argparse.ArgumentParser(
        prog="specgraph"
    )

    commands = parser.add_subparsers(
        dest="command",
        required=True,
    )

    for group in COMMAND_GROUPS:
        group.register(commands, settings)

    return parser


def main() -> int:
    try:
        return run()
    except SpecGraphError as error:
        print(f"specgraph: {error}", file=sys.stderr)
        return 1


def run() -> int:
    settings = Settings.from_environment()
    args = build_parser().parse_args()

    database = Database(
        settings.database_path,
        database_url=settings.database_url,
        owner_id=settings.database_owner_id,
    )
    database.initialize()

    projects = ProjectService(database)
    ingestion = IngestionService(database)
    atoms = AtomService(database)
    research = ResearchService(database)
    planning = PlanningService(database)
    exports = ExportService(database)
    execution = ExecutionService(database)
    routing = RoutingService(database)
    graphs = GraphService(database)

    for group in COMMAND_GROUPS:
        if group.handle(
            args=args,
            atoms=atoms,
            database=database,
            execution=execution,
            exports=exports,
            graphs=graphs,
            ingestion=ingestion,
            planning=planning,
            projects=projects,
            research=research,
            routing=routing,
            settings=settings,
        ):
            return 0

    # Every registered command must be claimed by a group. Reaching this line
    # means a handler did not report its command as handled, so say so: this
    # used to fall into the demo and exit 0.
    raise SystemExit(f"specgraph: no handler claimed command {args.command!r}")


# `python -m specgraph_foundry.cli <command>` imports this module rather than
# running it, so without this guard every such invocation exited 0 having done
# nothing at all. A command that silently succeeds without acting is worse than
# one that fails: the caller's `set -e` never fires and the next step runs on
# state that was never created.
if __name__ == "__main__":
    raise SystemExit(main())
