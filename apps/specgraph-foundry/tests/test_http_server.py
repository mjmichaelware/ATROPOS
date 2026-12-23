"""The real server over a real socket: what a browser gets, not what a function returns."""

import http.client
import json
import socket
import threading
import time

import pytest

from specgraph_foundry.api import Api
from specgraph_foundry.database import Database
from specgraph_foundry.exports import ExportService
from specgraph_foundry.http_api import server
from specgraph_foundry.http_api.application import _derive_api_base_url
from specgraph_foundry.http_api.database_artifact_storage import create_artifact_token
from specgraph_foundry.http_api.models import ApiResponse
from specgraph_foundry.http_api.operation_handler_context import HandlerContext
from specgraph_foundry.http_api.operation_models import OperationCancelled


class Application:
    def dispatch(self, request):
        if request.raw_path == "/v1/broken":
            raise RuntimeError("something inside failed")
        return ApiResponse(status=200, body={"asked": request.raw_path}, headers={"x-request-id": request.request_id})


class Artifacts:
    """One stored file, reached in the way the server reaches its database."""

    def connect(self):
        return self

    def __enter__(self):
        return self

    def __exit__(self, *_):
        return False

    def execute(self, _statement, values):
        self.found = {"data": b"contents", "media_type": "text/plain"} if values == ("exports/a.txt",) else None
        return self

    def fetchone(self):
        return self.found


def started(serve):
    """Runs serve(host, port) beside the test and returns a way to ask it something."""
    with socket.socket() as free:
        free.bind(("127.0.0.1", 0))
        port = free.getsockname()[1]
    threading.Thread(target=serve, args=("127.0.0.1", port), daemon=True).start()
    for _ in range(100):
        with socket.socket() as attempt:
            if attempt.connect_ex(("127.0.0.1", port)) == 0:
                break
        time.sleep(0.05)

    def request(method, path, body=None, **headers):
        connection = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
        connection.request(method, path, body, headers)
        response = connection.getresponse()
        return response, response.read()

    return request


@pytest.fixture
def ask(monkeypatch):
    monkeypatch.setenv("SPECGRAPH_ALLOWED_ORIGINS", "https://cockpit.example")
    monkeypatch.setenv("SPECGRAPH_MAX_CONCURRENT_REQUESTS", "2")
    return started(lambda host, port: server.serve(Application(), host, port, Artifacts(), "key"))


def test_an_answer_is_json_with_the_security_headers(ask):
    response, body = ask("GET", "/health")
    assert (response.status, json.loads(body)) == (200, {"asked": "/health"})
    assert response.getheader("content-type") == "application/json; charset=utf-8"
    assert response.getheader("x-frame-options") == "DENY"


def test_a_browser_may_ask_first_and_only_from_a_known_origin(ask):
    response, _ = ask("OPTIONS", "/health", origin="https://cockpit.example")
    assert response.status == 204
    assert response.getheader("access-control-allow-origin") == "https://cockpit.example"
    assert response.getheader("x-content-type-options") == "nosniff"
    response, _ = ask("OPTIONS", "/health", origin="https://elsewhere.example")
    assert response.status == 403


def test_a_stored_file_needs_a_signed_link(ask):
    token = create_artifact_token("exports/a.txt", ttl_seconds=60, signing_key="key")
    response, body = ask("GET", f"/v1/artifact-downloads/{token}")
    assert (response.status, body, response.getheader("content-type")) == (200, b"contents", "text/plain")
    forged = create_artifact_token("exports/a.txt", ttl_seconds=60, signing_key="another key")
    assert ask("GET", f"/v1/artifact-downloads/{forged}")[0].status == 404


def test_a_failure_does_not_use_up_a_place(ask):
    # Two requests may run at once. Were a place lost with each refusal, the third would find the server busy.
    for _ in range(4):
        assert ask("GET", "/v1/broken")[0].status == 500
        assert ask("POST", "/v1/x", b"{", **{"content-type": "application/json"})[0].status == 400
    assert ask("GET", "/health")[0].status == 200


def test_the_hosted_application_is_built_and_answers(monkeypatch, tmp_path):
    monkeypatch.setenv("SPECGRAPH_DATABASE_PATH", str(tmp_path / "hosted.db"))
    monkeypatch.setenv("SPECGRAPH_ALLOWED_HOSTS", "127.0.0.1,api.example")
    monkeypatch.setenv("SUPABASE_URL", "https://project.example")
    monkeypatch.setenv("SUPABASE_ANON_KEY", "public")
    application, _, database, key = server.build_application()
    assert _derive_api_base_url() == "https://api.example"
    ask_hosted = started(lambda host, port: server.serve(application, host, port, database, key))
    assert ask_hosted("GET", "/health")[0].status == 200
    assert ask_hosted("GET", "/v1/projects")[0].status == 401


def test_the_local_command_answers(tmp_path):
    database = Database(tmp_path / "local.db")
    database.initialize()
    ask_local = started(Api(database).serve)
    assert ask_local("GET", "/health")[0].status == 200
    assert ask_local("POST", "/projects", b"{")[0].status == 400


def test_a_cancelled_operation_stops_at_its_next_checkpoint():
    class Operations:
        def progress(self, *_, **__):
            raise OperationCancelled("cancelled")

    context = HandlerContext(owner_id="o", database=None, operations=Operations(), lease=None)
    with pytest.raises(OperationCancelled):
        context.checkpoint("reading", 1, 2)


def test_the_files_of_an_export_can_be_listed(tmp_path):
    (tmp_path / "a.txt").write_text("contents")
    assert [row["path"] for row in ExportService.list_export_artifacts(tmp_path)] == ["a.txt"]
