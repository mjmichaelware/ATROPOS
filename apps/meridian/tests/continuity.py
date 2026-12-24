"""Direct HTTP tests against an isolated, on-disk profile. No external connections."""
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from http.client import HTTPConnection
import json
import os
from pathlib import Path
import sqlite3
import subprocess
import sys
from tempfile import TemporaryDirectory
from urllib.parse import urlsplit
import unittest

APP = Path(sys.argv.pop(1)).resolve() if len(sys.argv) > 1 else Path(__file__).resolve().parents[1]


class Continuity(unittest.TestCase):
    def setUp(self):
        self.home = TemporaryDirectory()
        self.addCleanup(self.home.cleanup)
        self.env = dict(os.environ, HOME=self.home.name, PATH="")
        self.command = [sys.executable, str(APP), "--no-open"]
        self.database = Path(self.home.name) / ".local/share/meridian/personal.sqlite3"
        self.start()

    def start(self, *args):
        self.process = subprocess.Popen([*self.command, *args], stdout=subprocess.PIPE,
                                        text=True, env=self.env)
        self.addCleanup(self.stop, self.process)
        self.url = urlsplit(self.process.stdout.readline().strip())
        self.assertEqual(self.url.hostname, "127.0.0.1")

    @staticmethod
    def stop(process):
        if process.poll() is None:
            process.kill()
        process.wait(timeout=5)
        process.stdout.close()

    def send(self, path="api/state", method="GET", body=None, origin=None, bare=False):
        headers = {"Origin": origin or "http://" + self.url.netloc,
                   "Content-Type": "application/json"}
        if body is not None and not isinstance(body, bytes):
            body = json.dumps(body, ensure_ascii=False).encode()
        with closing(HTTPConnection(self.url.hostname, self.url.port, timeout=5)) as client:
            client.request(method, ("/" if bare else self.url.path) + path, body, headers)
            result = client.getresponse()
            payload = result.read()
            return result.status, (json.loads(payload) if path.startswith("api/") else payload)

    def test_restart_after_kill(self):
        status, work = self.send()
        self.assertEqual(status, 200)
        work["data"]["notes"].append({"id": "note", "body": "א", "challenge": "Why?"})
        self.assertEqual(self.send(method="PUT", body=work), (200, {"revision": 1}))
        self.assertEqual(self.send("api/history", "PUT",
                                   {"revision": 0, "data": [{"id": "past", "body": "private"}]})[0], 200)
        old = self.url.path
        self.stop(self.process)
        self.assertTrue(self.database.is_file())
        self.start()
        self.assertNotEqual(old, self.url.path)
        self.assertEqual(self.send()[1]["data"], work["data"])
        self.assertEqual(self.send("api/history")[1]["data"][0]["body"], "private")
        self.assertEqual(self.send(method="PUT", body=work)[0], 409)

    def test_rejected_input_and_concurrent_saves(self):
        fresh = self.send()[1]
        for body in [b'{"data":', b'\xff\x00', {}, {"revision": False, "data": []}]:
            self.assertEqual(self.send(method="PUT", body=body)[0], 400)
        self.assertEqual(self.send(method="PUT", body=b"x"*1_451_000)[0], 413)
        self.assertEqual(self.send(bare=True)[0], 403)
        self.assertEqual(self.send(origin="https://example.invalid")[0], 403)
        self.assertEqual(self.send("api/dialogue", "POST", {"question": "hello"})[0], 403)
        self.assertEqual(self.send()[1], fresh)
        with ThreadPoolExecutor(2) as workers:
            codes = workers.map(lambda _: self.send(method="PUT", body=fresh)[0], range(2))
            self.assertEqual(sorted(codes), [200, 409])

    def test_resources(self):
        for path in ["", "attention.js", "appearance.css", "seal.svg", "horizon.webp"]:
            status, data = self.send(path)
            self.assertEqual(status, 200)
            self.assertGreater(len(data), 50)
        self.assertFalse(self.send("api/feed")[1]["dialogue"])
        self.assertEqual(self.send("../__main__.py")[0], 404)

    def test_import_and_explicit_export(self):
        data = self.send()[1]["data"]
        data.update(name="Reader", personalHistory=[{"id": "sample"}])
        src = Path(self.home.name) / "source.json"
        src.write_text(json.dumps(data))
        self.stop(self.process)
        fail = subprocess.run([*self.command, "--import", src], env=self.env,
                              capture_output=True, timeout=5)
        self.assertNotEqual(fail.returncode, 0)
        self.start("--profile", "copy", "--import", str(src))
        self.assertEqual(self.send()[1]["data"]["name"], "Reader")
        self.assertNotIn("personalHistory", self.send()[1]["data"])
        self.assertEqual(self.send("api/history")[1]["data"], [{"id": "sample"}])
        downloads = Path(self.home.name) / "storage/downloads"
        downloads.mkdir(parents=True)
        cmd = [*self.command, "--profile", "copy", "--export"]
        dest = Path(subprocess.check_output(cmd, text=True, env=self.env).strip())
        self.assertEqual(dest.parent, downloads)
        self.assertNotIn("personalHistory", json.loads(dest.read_text()))
        dest.unlink()
        dest = Path(subprocess.check_output(cmd + ["--include-history"], text=True, env=self.env).strip())
        self.assertEqual(json.loads(dest.read_text()), data)

    def test_corrupt_file_and_bad_import(self):
        self.stop(self.process)
        sample = Path(self.home.name) / "sample.json"
        sample.write_bytes(b'{"name":"partial"')
        cmd = [*self.command, "--profile", "restore", "--import", sample]
        self.assertNotEqual(subprocess.run(cmd, env=self.env, capture_output=True, timeout=5).returncode, 0)
        with closing(sqlite3.connect(self.database)) as db:
            self.assertEqual(db.execute("PRAGMA integrity_check").fetchone(), ("ok",))
        broken = self.database.read_bytes()[:85]
        self.database.write_bytes(broken)
        self.assertNotEqual(subprocess.run(self.command, env=self.env, capture_output=True,
                                           timeout=5).returncode, 0)
        self.assertEqual(self.database.read_bytes(), broken)


if __name__ == "__main__":
    unittest.main(verbosity=2)
