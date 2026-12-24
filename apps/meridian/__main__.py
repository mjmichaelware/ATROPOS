"""Run Meridian from its source directory or directly from the ZIP."""
import argparse
import base64
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import sqlite3
import subprocess
import sys
import time
import zipfile
from contextlib import closing

LIMIT = 1_450_000
IDENTIFIER = re.compile(r"[a-zA-Z0-9_-]{1,100}")
COLLECTIONS = ("goals", "tasks", "notes", "repos", "records", "links",
               "events", "logs", "snapshots")


def encode(value):
    return json.dumps(value, ensure_ascii=False, allow_nan=False, separators=(",", ":"))


def read_source():
    archive = Path(sys.argv[0])
    if archive.is_file() and zipfile.is_zipfile(archive):
        with zipfile.ZipFile(archive) as package:
            return {p[4:]: package.read(p).decode("utf-8")
                    for p in package.namelist() if p.startswith("src/")}
    root = Path(__file__).resolve().parent / "src"
    return {p.relative_to(root).as_posix(): p.read_text(encoding="utf-8")
            for p in root.rglob("*") if p.is_file()}


def assemble(src):
    order = json.loads(src["form/order.json"])
    script = "const icons=" + src["form/signs.json"] + ";\n"
    script += "\n".join(src[p] for p in order)
    return {
        "": ("text/html; charset=utf-8", src["form/entry.html"].encode()),
        "attention.js": ("text/javascript; charset=utf-8", script.encode()),
        "appearance.css": ("text/css; charset=utf-8", src["form/appearance.css"].encode()),
        "seal.svg": ("image/svg+xml", src["form/seal.svg"].encode()),
        "horizon.webp": ("image/webp", base64.b64decode(src["form/horizon.b64"])),
    }


def check_rows(rows):
    if not isinstance(rows, list):
        raise ValueError("An array was expected")
    ids = set()
    for row in rows:
        if not isinstance(row, dict):
            raise ValueError("Missing record")
        key = row.get("id")
        if not isinstance(key, str) or not IDENTIFIER.fullmatch(key) or key in ids:
            raise ValueError("Invalid or duplicate record identifier")
        ids.add(key)
        for field in ("goal", "other", "from", "to", "repo", "icon"):
            val = row.get(field)
            if val and (not isinstance(val, str) or not IDENTIFIER.fullmatch(val)):
                raise ValueError("Invalid relationship")
        if "date" in row and not isinstance(row["date"], str):
            raise ValueError("Invalid date")
    return ids


def validate(key, data):
    if key == "history":
        check_rows(data)
    else:
        if not isinstance(data, dict) or not isinstance(data.get("name"), str):
            raise ValueError("Missing workspace name")
        if "personalHistory" in data:
            raise ValueError("History belongs in a separate document")
        ids = {k: check_rows(data.get(k)) for k in COLLECTIONS}
        if "main" not in ids["repos"] or not {"dev", "cs", "money", "health"} <= ids["goals"]:
            raise ValueError("Missing core collections")
        if not all(isinstance(r.get("path"), str) for r in data["repos"]):
            raise ValueError("Missing repository path")
        if not all(link.get("from") in ids["goals"] and link.get("to") in ids["goals"]
                   for link in data["links"]):
            raise ValueError("Unknown intention")
        if not isinstance(data.get("sources", []), list) or not all(
                isinstance(s, dict) for s in data.get("sources", [])):
            raise ValueError("Invalid source index")
    packed = encode(data)
    if len(packed.encode()) > LIMIT:
        raise OverflowError("Document exceeds the storage limit")
    return packed


def retrieve(db, key):
    data, revision = db.execute("SELECT data,revision FROM workspaces WHERE owner=?",
                                (key,)).fetchone()
    return {"data": json.loads(data), "revision": revision}


def open_memory(path, first, source):
    db = sqlite3.connect(path, timeout=5)
    try:
        db.execute("CREATE TABLE IF NOT EXISTS workspaces "
                   "(owner TEXT PRIMARY KEY, data TEXT NOT NULL, revision INTEGER NOT NULL)")
        db.execute("BEGIN IMMEDIATE")
        count = db.execute("SELECT COUNT(*) FROM workspaces").fetchone()[0]
        if source and count:
            raise ValueError("Profile already in use. Import into a new --profile.")
        if not count:
            data = first
            if source:
                if source.stat().st_size > 12_000_000:
                    raise ValueError("Export is too large")
                data = json.loads(source.read_text(encoding="utf-8-sig"))
                if not isinstance(data, dict):
                    raise ValueError("Expected a Meridian export")
            history = data.pop("personalHistory", [])
            for key, value in (("state", data), ("history", history)):
                db.execute("INSERT INTO workspaces VALUES(?,?,0)", (key, validate(key, value)))
        for key in ("state", "history"):
            validate(key, retrieve(db, key)["data"])
        db.commit()
    finally:
        db.close()


def take_copy(path, include_history):
    destination = Path.home() / "storage" / "downloads"
    if not destination.is_dir():
        raise ValueError("The Termux downloads directory is unavailable")
    with closing(sqlite3.connect(path)) as db:
        db.execute("BEGIN")
        copy = retrieve(db, "state")["data"]
        if include_history:
            copy["personalHistory"] = retrieve(db, "history")["data"]
    out = destination / ("Meridian-" + time.strftime("%Y-%m-%d-%H%M%S") + ".json")
    with out.open("x", encoding="utf-8") as stream:
        stream.write(encode(copy))
    if shutil.which("termux-media-scan"):
        subprocess.run(["termux-media-scan", str(out)], check=False, timeout=30)
    print(out)


def dialogue(question):
    """One explicit, transient message to a loopback server. No tools or auto-context."""
    client = http.client.HTTPConnection("127.0.0.1", 8080, timeout=120)
    try:
        body = encode({"messages": [{"role": "user", "content": question}],
                       "max_tokens": 512, "stream": False}).encode()
        client.request("POST", "/v1/chat/completions", body, {"Content-Type": "application/json"})
        response = client.getresponse()
        if response.status != 200:
            raise ValueError()
        message = json.loads(response.read(262144))["choices"][0]["message"]["content"]
        if not isinstance(message, str):
            raise ValueError()
        return message
    finally:
        client.close()


class Threshold(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass  # The temporary access URL is private.

    def reply(self, code, data=None, mime="application/json; charset=utf-8"):
        if not isinstance(data, bytes):
            data = encode(data).encode()
        self.send_response(code)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Security-Policy",
                         "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; "
                         "object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")
        self.end_headers()
        self.wfile.write(data)

    def handle_request(self):
        self.connection.settimeout(15)
        service = self.server
        if (self.headers.get("Host") != service.host or
                self.headers.get("Origin", service.origin) != service.origin or
                self.headers.get("Sec-Fetch-Site") in ("cross-site", "same-site") or
                not self.path.startswith(service.prefix)):
            return self.reply(403)
        route = self.path[len(service.prefix):]
        if self.command == "GET" and route in service.assets:
            mime, payload = service.assets[route]
            return self.reply(200, payload, mime)
        if route == "api/feed" and self.command == "GET":
            return self.reply(200, service.feed)
        if route not in ("api/state", "api/history", "api/dialogue"):
            return self.reply(404)
        key = route[4:]
        try:
            if self.command == "GET" and key != "dialogue":
                with closing(sqlite3.connect(service.path)) as db:
                    return self.reply(200, retrieve(db, key))
            if (self.headers.get("Origin") != service.origin or
                    self.headers.get_content_type() != "application/json" or
                    self.headers.get("Transfer-Encoding")):
                return self.reply(403)
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= LIMIT + 512:
                # Drain normal form overflows before closing the connection.
                if 0 < size <= LIMIT * 2:
                    self.rfile.read(size)
                return self.reply(413)
            raw = self.rfile.read(size)
            if len(raw) != size:
                return self.reply(400)
            content = json.loads(raw.decode())
            if not isinstance(content, dict):
                return self.reply(400)
            if key == "dialogue":
                if self.command != "POST" or not service.feed["dialogue"]:
                    return self.reply(403)
                question = content.get("question")
                if not isinstance(question, str) or not 0 < len(question.strip()) <= 6000:
                    return self.reply(400)
                try:
                    return self.reply(200, {"answer": dialogue(question)})
                except (OSError, ValueError, KeyError, IndexError, TypeError, http.client.HTTPException):
                    return self.reply(502)
            revision = content.get("revision")
            if self.command != "PUT" or type(revision) is not int or not 0 <= revision < 2**53:
                return self.reply(400)
            packed = validate(key, content["data"])
            with closing(sqlite3.connect(service.path)) as db, db:
                changed = db.execute("UPDATE workspaces SET data=?, revision=revision+1 "
                                     "WHERE owner=? AND revision=?", (packed, key, revision)).rowcount
            return self.reply(200, {"revision": revision + 1}) if changed else self.reply(409)
        except OverflowError:
            return self.reply(413)
        except (ValueError, TypeError, KeyError, RecursionError, TimeoutError):
            return self.reply(400)
        except sqlite3.Error:
            return self.reply(503)

    do_GET = do_POST = do_PUT = handle_request


def run():
    parser = argparse.ArgumentParser(description="Meridian • Phone edition")
    parser.add_argument("--profile", default="personal")
    parser.add_argument("--import", type=Path, dest="source", help="Initialize a new profile from JSON")
    parser.add_argument("--export", action="store_true", help="Write a copy to Android Downloads and exit")
    parser.add_argument("--include-history", action="store_true", help="Include private history in this export")
    parser.add_argument("--no-open", action="store_true", help="Print the local address without opening it")
    parser.add_argument("--llama", action="store_true", help="Enable manual questions to llama-server on port 8080")
    args = parser.parse_args()
    if not IDENTIFIER.fullmatch(args.profile):
        parser.error("Use letters, digits, underscores or hyphens for the profile name.")
    if args.include_history and not args.export:
        parser.error("--include-history requires --export")
    os.umask(0o077)
    folder = Path.home() / ".local" / "share" / "meridian"
    folder.mkdir(mode=0o700, parents=True, exist_ok=True)
    path = folder / (args.profile + ".sqlite3")
    src = read_source()
    if args.export and not path.exists():
        parser.error("Unknown profile")
    open_memory(path, json.loads(src["memory/beginnings.json"]), args.source)
    if args.export:
        return take_copy(path, args.include_history)
    with ThreadingHTTPServer(("127.0.0.1", 0), Threshold) as server:
        server.path = path
        server.assets = assemble(src)
        server.feed = dict(json.loads(src["threshold/channels.json"]), dialogue=args.llama)
        server.host = "127.0.0.1:" + str(server.server_port)
        server.origin = "http://" + server.host
        server.prefix = "/" + secrets.token_urlsafe(30) + "/"
        url = server.origin + server.prefix
        print(url, flush=True)
        if not args.no_open and shutil.which("termux-open-url"):
            try:
                subprocess.Popen(["termux-open-url", url])
            except OSError:
                pass
        server.serve_forever()


if __name__ == "__main__":
    try:
        run()
    except KeyboardInterrupt:
        pass
    except (ValueError, TypeError, OverflowError, OSError, sqlite3.Error, RecursionError) as exc:
        sys.exit("Meridian could not open this profile. " + str(exc))
