"""Any model fits the slot, and whatever goes wrong with it is said rather than covered up."""

import json
import sys
import textwrap
import threading
import time
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, HTTPServer

import pytest

from specgraph_foundry.errors import ReaderUnavailable
from specgraph_foundry.reader import Answers, Needs, NoAnswer, NoModel, Question, Seats, slot
from specgraph_foundry.reader.slot import CommandModel, HttpModel

KEY = "not-a-real-key-but-treat-it-like-one"


@contextmanager
def server(*replies):
    """A model's address that gives these (status, headers, body) replies in turn and remembers what it was sent."""
    seen, queue = [], list(replies)

    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):
            body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
            seen.append((self.path, self.headers.get("Authorization"), body))
            status, headers, reply = queue.pop(0) if len(queue) > 1 else queue[0]
            self.send_response(status)
            for name, value in headers.items():
                self.send_header(name, value)
            self.end_headers()
            self.wfile.write(reply if isinstance(reply, bytes) else json.dumps(reply).encode())

        def log_message(self, *_):
            pass

    http = HTTPServer(("127.0.0.1", 0), Handler)
    threading.Thread(target=http.serve_forever, daemon=True).start()
    try:
        yield f"http://127.0.0.1:{http.server_port}/v1", seen
    finally:
        http.shutdown()
        http.server_close()


def says(text, why="stop"):
    return 200, {}, {"choices": [{"message": {"content": text}, "finish_reason": why}]}


class TestAnAddress:
    def test_it_is_asked_in_the_common_format_with_its_key(self):
        with server(says("yes")) as (url, seen):
            assert HttpModel(url, "some-model", KEY).ask("Is it?") == "yes"
        path, authorization, body = seen[0]
        assert (path, authorization) == ("/v1/chat/completions", f"Bearer {KEY}")
        assert body["messages"] == [{"role": "user", "content": "Is it?"}] and body["temperature"] == 0

    def test_a_busy_one_is_asked_again(self):
        with server((429, {"Retry-After": "0"}, {}), says("now")) as (url, seen):
            assert HttpModel(url, "m").ask("?") == "now"
        assert len(seen) == 2

    def test_one_that_wants_hours_is_not_waited_for(self):
        with server((429, {"Retry-After": "7200"}, {})) as (url, _):
            started = time.monotonic()
            with pytest.raises(NoAnswer, match="7200 seconds"):
                HttpModel(url, "m").ask("?")
        assert time.monotonic() - started < 5

    def test_a_refusal_is_not_repeated_and_the_key_is_never_told(self):
        with server((401, {}, {"error": f"bad key {KEY}"})) as (url, seen):
            with pytest.raises(NoAnswer, match="status 401") as error:
                HttpModel(url, "m", KEY).ask("?")
        assert len(seen) == 1 and KEY not in str(error.value) and KEY not in repr(HttpModel(url, "m", KEY))

    def test_the_half_line_of_an_answer_that_was_cut_off_is_left_out(self):
        with server(says("N ¦ 1 ¦ praise\nA ¦ 2 ¦ must ¦ the oven has", "length")) as (url, _):
            assert HttpModel(url, "m").ask("?") == "N ¦ 1 ¦ praise"

    @pytest.mark.parametrize("reply", [says("  "), (200, {}, b"<html>hello</html>"), (200, {}, {"choices": []}),
                                       (200, {}, ["what"])], ids=["blank", "a web page", "no choices", "a list"])
    def test_a_reply_that_is_no_answer_is_not_taken_for_one(self, reply):
        with server(reply) as (url, _):
            with pytest.raises(NoAnswer):
                HttpModel(url, "m").ask("?")

    def test_nobody_at_the_address(self):
        with pytest.raises(NoAnswer, match="could not be reached"):
            HttpModel("http://127.0.0.1:9/v1", "m").ask("?")


class TestACommand:
    def run(self, code, *more, seconds=20):
        return CommandModel((sys.executable, "-c", textwrap.dedent(code), *more), seconds)

    def test_the_prompt_comes_in_on_standard_input(self):
        long = "夕食 ¦ " * 100_000
        assert self.run("import sys; print(len(sys.stdin.buffer.read().decode()))").ask(long).strip() == str(len(long))

    def test_or_where_the_command_wants_it(self):
        assert self.run("import sys; print(sys.argv[1])", "{prompt}").ask("this one").strip() == "this one"

    def test_it_sees_no_files(self):
        assert self.run("import os; print(os.listdir('.'))").ask("?").strip() == "[]"

    @pytest.mark.parametrize("code", ["raise SystemExit(3)", "pass", "import time; print('x', flush=True); time.sleep(60)"],
                             ids=["it failed", "it said nothing", "it hangs"])
    def test_no_answer_is_said_to_be_none(self, code):
        with pytest.raises(NoAnswer):
            self.run(code, seconds=1).ask("?")

    def test_a_helper_it_leaves_running_does_not_hold_us_up(self):
        started = time.monotonic()
        code = "import subprocess, sys; subprocess.Popen([sys.executable, '-c', 'import time; time.sleep(8)']); print('done')"
        assert self.run(code).ask("?").strip() == "done"
        assert time.monotonic() - started < 6


class TestWhoSitsWhere:
    @pytest.fixture(autouse=True)
    def nobody_stands_in(self, monkeypatch, request):
        monkeypatch.undo()

    def test_the_environment_decides(self):
        seats = Seats.from_environment({
            "SPECGRAPH_READER_URL": "http://here/v1", "SPECGRAPH_READER_MODEL": "one",
            "SPECGRAPH_WITNESS_COMMAND": "other-model --ask {prompt}",
        })
        assert seats.reader == HttpModel("http://here/v1", "one")
        assert seats.witness == CommandModel(("other-model", "--ask", "{prompt}"))

    def test_half_a_setting_is_an_error_and_not_nobody(self):
        with pytest.raises(NoModel, match="SPECGRAPH_READER_URL"):
            Seats.from_environment({"SPECGRAPH_READER_MODEL": "one"})
        with pytest.raises(NoModel):
            Seats.from_environment({"SPECGRAPH_READER_MODEL": "one", "SPECGRAPH_READER_URL": "file:///etc/passwd"})

    def test_an_empty_chair_is_an_error_everybody_can_catch(self):
        with pytest.raises(ReaderUnavailable, match="SPECGRAPH_READER_URL"):
            Seats.from_environment({}).read("Something.", Answers())


def test_what_was_answered_before_a_failure_is_kept():
    questions = [Question("reader", str(n)) for n in range(5)]

    class GivesUp:
        name = "gives up"

        def ask(self, prompt):
            if prompt == "3":
                raise NoAnswer("tired")
            return "yes " + prompt

    answers = Answers()

    def step():
        waiting = [q for q in questions if not known(answers, q)]
        if waiting:
            raise Needs(waiting)

    with pytest.raises(NoAnswer):
        Seats(GivesUp()).finish(step, answers)
    assert [known(answers, q) for q in questions] == [True, True, True, False, False]


def known(answers, question):
    try:
        return bool(answers.ask(question))
    except Needs:
        return False


def test_slot_names_every_setting_it_reads():
    for name in ("URL", "MODEL", "KEY", "COMMAND"):
        assert f"SPECGRAPH_READER_{name}" in slot.__doc__
