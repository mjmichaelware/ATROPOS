"""Every CLI command must reach its own handler, and only that handler.

Between 2026-08-15 and 2026-12-23 handlers returned 0 where the dispatcher
expected True, and 23 commands sat below a `return False`. Each command still
exited 0, so nothing noticed.
"""

import argparse
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch

from specgraph_foundry import cli

ROOT = Path(__file__).resolve().parents[1]


def registered_commands():
    parser = cli.build_parser()
    action = next(
        a for a in parser._actions if isinstance(a, argparse._SubParsersAction)
    )
    return action.choices


class AnyArguments(argparse.Namespace):
    """Answers any argument a handler reads; only the command name matters."""

    def __getattr__(self, name):
        if name.startswith("__"):
            raise AttributeError(name)
        return "[]" if name.startswith("territories") else "{}"


class CommandOwnershipTest(unittest.TestCase):
    #: What a handler hands its command to. Whose command it is is asked here, not whether the work gets done.
    WORK = {"Api", "_read", "_complete", "report"}

    def owners_of(self, command):
        services = [
            "atoms", "database", "execution", "exports", "graphs", "ingestion",
            "planning", "projects", "research", "routing", "settings",
        ]
        owners = []
        for group in cli.COMMAND_GROUPS:
            sink = MagicMock()
            original = getattr(group, "output", None)
            if original is not None:
                group.output = sink
            for name in self.WORK & vars(group).keys():
                patch.object(group, name, sink).start()
            try:
                handled = group.handle(
                    args=AnyArguments(command=command),
                    **{name: MagicMock() for name in services},
                )
            finally:
                if original is not None:
                    group.output = original
                patch.stopall()
            self.assertIsInstance(handled, bool, f"{command}: {group.__name__}")
            if handled:
                owners.append(group.__name__)
        return owners

    def test_every_registered_command_has_exactly_one_owner(self):
        for command in registered_commands():
            with self.subTest(command=command):
                self.assertEqual(1, len(self.owners_of(command)))

    def test_an_unknown_command_has_no_owner(self):
        self.assertEqual([], self.owners_of("no-such-command"))


class CommandLineRunTest(unittest.TestCase):
    """Runs the real program in separate processes against one database file."""

    def run_cli(self, database, *arguments):
        environment = dict(
            os.environ,
            PYTHONPATH=str(ROOT / "src"),
            SPECGRAPH_DATABASE_PATH=str(database),
        )
        finished = subprocess.run(
            [sys.executable, "-m", "specgraph_foundry", *arguments],
            capture_output=True, text=True, env=environment, timeout=60,
        )
        self.assertEqual(0, finished.returncode, finished.stderr)
        return json.loads(finished.stdout)  # exactly one JSON document

    def test_a_document_becomes_atoms_and_a_plan(self):
        with tempfile.TemporaryDirectory() as folder:
            database = Path(folder) / "specgraph.sqlite3"
            source = Path(folder) / "source.md"
            source.write_text(
                "# Jobs\n\nThe scheduler must retry failed jobs.\n", "utf-8"
            )
            project = self.run_cli(database, "create-project", "jobs", "Jobs")
            document = self.run_cli(
                database, "ingest-file", project["id"], str(source)
            )
            run = self.run_cli(database, "extract-document", document["id"])
            self.assertEqual(1, run["atom_count"])
            self.assertIn("retry failed jobs", run["atoms"][0]["exact_quote"])
            plan = self.run_cli(
                database, "synthesize-plan", "--allow-open-research", project["id"]
            )
            self.assertEqual(1, plan["atom_count"])
            projects = self.run_cli(database, "list-projects")
            self.assertEqual(["jobs"], [p["slug"] for p in projects["items"]])


if __name__ == "__main__":
    unittest.main()
