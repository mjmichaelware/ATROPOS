from .server_handler import build_handler
from .application import build_application  # noqa: F401
from .application import DEFAULT_MAX_ARTIFACT_BYTES, DEFAULT_MAX_SOURCE_BYTES, _derive_api_base_url
from .server_origins import (  # re-exported: server is the module
    _ARTIFACT_DOWNLOAD_RE,     # callers import these from.
    is_origin_allowed,
    parse_allowed_hosts,
)
import json
import os
import re
import sys
import time
import threading
import uuid
from http.server import (
    BaseHTTPRequestHandler,
    ThreadingHTTPServer,
)

from ..config import Settings
from ..database import Database
from .auth import SupabaseAuthClient
from .gateway import (
    AuthenticatedApi,
    new_request,
)
from .artifact_storage import (
    ArtifactStorageSettings,
)
from .database_artifact_storage import (
    DatabaseArtifactStorageClient,
    verify_artifact_token,
)
from .worker_trigger import CloudRunWorkerTrigger
from .durable_exports import DurableExportService
from .models import ApiResponse
from .operation_handlers import OperationHandlerRegistry
from .operations import OperationSettings, OperationStore
from .observability import Observability, safe_route
from .resource_limits import (
    JsonLimitExceeded,
    ResourceLimitSettings,
    validate_json_limits,
)
from .security import (
    RateLimiter,
    SecurityRejection,
    SecuritySettings,
    security_headers,
    validate_content_type,
    validate_headers,
    validate_host,
    validate_request_target,
)
from .source_uploads import (
    SourceUploadService,
    SourceUploadSettings,
)
from .storage import SupabaseStorageClient


DEFAULT_MAX_REQUEST_BYTES = 2 * 1024 * 1024



def parse_allowed_origins() -> set[str]:
    raw = os.environ.get(
        "SPECGRAPH_ALLOWED_ORIGINS",
        "",
    )

    return {
        item.strip()
        for item in raw.split(",")
        if item.strip()
    }


def serve(
    application: AuthenticatedApi,
    host: str,
    port: int,
    artifact_db: Database | None = None,
    artifact_signing_key: str = "",
) -> None:
    allowed_origins = (
        parse_allowed_origins()
    )

    max_request_bytes = int(
        os.environ.get(
            "SPECGRAPH_MAX_REQUEST_BYTES",
            str(DEFAULT_MAX_REQUEST_BYTES),
        )
    )

    if max_request_bytes < 1:
        raise ValueError(
            "SPECGRAPH_MAX_REQUEST_BYTES "
            "must be positive"
        )
    resource_settings = ResourceLimitSettings(
        max_request_target_bytes=int(
            os.environ.get(
                "SPECGRAPH_MAX_REQUEST_TARGET_BYTES",
                "2048",
            )
        ),
        max_header_count=int(
            os.environ.get(
                "SPECGRAPH_MAX_HEADER_COUNT",
                "64",
            )
        ),
        max_header_bytes=int(
            os.environ.get(
                "SPECGRAPH_MAX_HEADER_BYTES",
                "16384",
            )
        ),
        max_json_depth=int(
            os.environ.get(
                "SPECGRAPH_MAX_JSON_DEPTH",
                "32",
            )
        ),
        max_json_items=int(
            os.environ.get(
                "SPECGRAPH_MAX_JSON_ITEMS",
                "10000",
            )
        ),
        max_json_string_bytes=int(
            os.environ.get(
                "SPECGRAPH_MAX_JSON_STRING_BYTES",
                "65536",
            )
        ),
        max_concurrent_requests=int(
            os.environ.get(
                "SPECGRAPH_MAX_CONCURRENT_REQUESTS",
                "32",
            )
        ),
        request_deadline_seconds=int(
            os.environ.get(
                "SPECGRAPH_REQUEST_DEADLINE_SECONDS",
                "25",
            )
        ),
    )
    security_settings = SecuritySettings(
        allowed_hosts=parse_allowed_hosts(),
        rate_limit_enabled=(
            os.environ.get(
                "SPECGRAPH_RATE_LIMIT_ENABLED",
                "true",
            ).casefold()
            == "true"
        ),
        rate_limit_requests=int(
            os.environ.get(
                "SPECGRAPH_RATE_LIMIT_REQUESTS",
                "120",
            )
        ),
        rate_limit_window_seconds=int(
            os.environ.get(
                "SPECGRAPH_RATE_LIMIT_WINDOW_SECONDS",
                "60",
            )
        ),
    )
    limiter = RateLimiter(security_settings)
    semaphore = threading.BoundedSemaphore(
        resource_settings.max_concurrent_requests
    )
    observability = Observability(
        service=os.environ.get(
            "SPECGRAPH_OTEL_SERVICE_NAME",
            "specgraph-foundry-api",
        ),
        enabled=(
            os.environ.get(
                "SPECGRAPH_OTEL_ENABLED",
                "false",
            ).casefold()
            == "true"
        ),
    )

    Handler = build_handler(
        allowed_origins=allowed_origins,
        application=application,
        artifact_db=artifact_db,
        artifact_signing_key=artifact_signing_key,
        limiter=limiter,
        max_request_bytes=max_request_bytes,
        observability=observability,
        resource_settings=resource_settings,
        security_settings=security_settings,
        semaphore=semaphore,
    )


    server = ThreadingHTTPServer(
        (host, port),
        Handler,
    )

    server.daemon_threads = True

    print(
        "SpecGraph Foundry authenticated API "
        f"listening on http://{host}:{port}"
    )

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print(
            "\nStopping SpecGraph Foundry."
        )
    finally:
        server.server_close()


def main() -> int:
    application, settings, artifact_db, signing_key = (
        build_application()
    )

    serve(
        application,
        settings.host,
        settings.port,
        artifact_db=artifact_db,
        artifact_signing_key=signing_key,
    )

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
