from .workspace_counts import build_counts
from .workspace_latest import build_latest
from .workspace_readiness import readiness_report
from typing import Any

from ..database import Database
from ..errors import NotFoundError


class ProjectWorkspaceService:
    def __init__(
        self,
        database: Database,
    ) -> None:
        self.database = database

    def get(
        self,
        project_id: str,
    ) -> dict[str, object]:
        with self.database.connect() as connection:
            project = connection.execute(
                """
                SELECT
                    id,
                    slug,
                    name,
                    description,
                    created_at
                FROM projects
                WHERE id = ?
                """,
                (project_id,),
            ).fetchone()

            if project is None:
                raise NotFoundError(
                    f"project not found: {project_id}"
                )

            counts = build_counts(self, connection, project_id)

            operations = [
                dict(row)
                for row in connection.execute(
                    """
                    SELECT
                        id,
                        operation_type,
                        state,
                        phase,
                        progress_current,
                        progress_total,
                        attempt_count,
                        created_at,
                        updated_at,
                        finished_at
                    FROM operations
                    WHERE project_id = ?
                    ORDER BY created_at DESC, id DESC
                    LIMIT 5
                    """,
                    (project_id,),
                ).fetchall()
            ]

            latest = build_latest(self, connection, project_id)

        readiness = self._readiness(counts)

        return {
            "project": dict(project),
            "readiness": readiness,
            "counts": counts,
            "latest": latest,
            "operations": operations,
            "operations_count": counts["operations"],
            "operations_has_more": counts["operations"] > len(operations),
            "operations_route": (
                f"/v1/projects/{project_id}/operations"
            ),
        }

    def readiness(
        self,
        project_id: str,
    ) -> dict[str, object]:
        workspace = self.get(project_id)

        return {
            "project": workspace["project"],
            "readiness": workspace["readiness"],
            "counts": workspace["counts"],
        }

    @staticmethod
    def _count(
        connection: Any,
        sql: str,
        parameters: tuple[object, ...],
    ) -> int:
        row = connection.execute(
            sql,
            parameters,
        ).fetchone()

        if row is None:
            return 0

        return int(row["value"])

    @staticmethod
    def _latest(
        connection: Any,
        sql: str,
        parameters: tuple[object, ...],
    ) -> dict[str, object] | None:
        row = connection.execute(
            sql,
            parameters,
        ).fetchone()

        return (
            dict(row)
            if row is not None
            else None
        )

    @staticmethod
    def _readiness(
        counts: dict[str, int],
    ) -> dict[str, object]:
        """Delegates to :func:`workspace_readiness.readiness_report`."""
        return readiness_report(counts)
