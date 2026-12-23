"""Running the legacy API over a socket.

The blocking server loop, kept apart from the dispatcher it serves so that
reading how a request is routed does not mean reading how a port is opened.
"""

from __future__ import annotations

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
def serve(api, host: str, port: int) -> None:
    class Handler(BaseHTTPRequestHandler):
        def do_GET(self) -> None:
            self._handle()

        def do_POST(self) -> None:
            self._handle()

        def _handle(self) -> None:
            length = int(
                self.headers.get(
                    "content-length",
                    "0",
                )
            )

            payload: dict[str, object] = {}

            if length:
                try:
                    parsed = json.loads(
                        self.rfile.read(
                            length
                        ).decode("utf-8")
                    )
                except (
                    UnicodeDecodeError,
                    json.JSONDecodeError,
                ):
                    self._send(
                        400,
                        {
                            "error": "INVALID_JSON",
                            "message": (
                                "body must be valid JSON"
                            ),
                        },
                    )
                    return

                if not isinstance(parsed, dict):
                    self._send(
                        400,
                        {
                            "error": "INVALID_JSON",
                            "message": (
                                "body must be a JSON object"
                            ),
                        },
                    )
                    return

                payload = parsed

            status, response = api.dispatch(
                self.command,
                self.path,
                payload,
            )

            self._send(status, response)

        def _send(
            self,
            status: int,
            payload: dict[str, object],
        ) -> None:
            encoded = json.dumps(
                payload,
                indent=2,
                sort_keys=True,
            ).encode("utf-8")

            self.send_response(status)
            self.send_header(
                "content-type",
                "application/json; charset=utf-8",
            )
            self.send_header(
                "content-length",
                str(len(encoded)),
            )
            self.end_headers()
            self.wfile.write(encoded)

    server = ThreadingHTTPServer(
        (host, port),
        Handler,
    )

    print(
        "SpecGraph Foundry listening on "
        f"http://{host}:{port}"
    )

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nStopping SpecGraph Foundry.")
    finally:
        server.server_close()
