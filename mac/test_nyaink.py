"""Integration tests use a private temporary library and a real loopback HTTP port."""

from base64 import b64decode
from concurrent.futures import ThreadPoolExecutor
from contextlib import redirect_stdout
from http.client import HTTPConnection
import io
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
from threading import Thread
import unittest
from unittest.mock import patch

import nyaink


PNG = b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk"
    "+A8AAQUBAScY42YAAAAASUVORK5CYII="
)


class BonjourTests(unittest.TestCase):
    # Never bind to a LAN address or publish anything from the test suite.
    @patch("nyaink.subprocess.run")
    def test_match_only_selected_lan_address(self, run):
        run.return_value.stdout = """lo0: flags=8049<UP,LOOPBACK,RUNNING,MULTICAST>
    inet 127.0.0.1 netmask 0xff000000
utun4: flags=8051<UP,POINTOPOINT,RUNNING,MULTICAST>
    inet 100.64.0.1 --> 100.64.0.1 netmask 0xffffffff
en3: flags=8863<UP,BROADCAST,SMART,RUNNING,SIMPLEX,MULTICAST>
    inet 192.168.2.123 netmask 0xffffff00 broadcast 192.168.2.255
en0: flags=8863<UP,BROADCAST,SMART,RUNNING,SIMPLEX,MULTICAST>
    inet 192.168.2.12 netmask 0xffffff00 broadcast 192.168.2.255
"""
        self.assertEqual(nyaink.bonjour_interface("192.168.2.12"), "en0")
        self.assertEqual(nyaink.bonjour_interface("192.168.2.123"), "en3")
        for ip in ("0.0.0.0", "localhost", "127.0.0.1", "100.64.0.1", "192.168.2.1"):
            with self.assertRaises(ValueError):
                nyaink.bonjour_interface(ip)
        run.return_value.stdout += "bridge0: flags=<BROADCAST,MULTICAST>\n    inet 192.168.2.12\n"
        with self.assertRaises(ValueError):
            nyaink.bonjour_interface("192.168.2.12")

    @patch("nyaink.subprocess.Popen")
    def test_publishes_only_endpoint_and_reaps_on_exit(self, launch):
        previous = signal.getsignal(signal.SIGTERM)
        process = launch.return_value.__enter__.return_value
        process.poll.return_value = None
        with nyaink.BridgeServer(("192.168.1.21", 12345), nyaink.Handler,
                                bind_and_activate=False) as server:
            def interrupt():
                server.service_actions()
                signal.getsignal(signal.SIGTERM)(signal.SIGTERM, None)

            server.serve_forever = interrupt
            with self.assertRaises(SystemExit):
                server.serve_bonjour("en3")
            self.assertIsNone(server.publisher)
        launch.assert_called_once_with([
            "/usr/bin/dns-sd", "-i", "en3", "-P", "NyaInk", "_nyaink._tcp.",
            "local.", "12345", "nyaink-192-168-1-21.local.", "192.168.1.21"])
        process.terminate.assert_called_once_with()
        launch.return_value.__exit__.assert_called_once()
        self.assertIs(signal.getsignal(signal.SIGTERM), previous)

    @patch("nyaink.subprocess.Popen")
    def test_publisher_failure_is_reported(self, launch):
        launch.return_value.__enter__.return_value.poll.return_value = 1
        with nyaink.BridgeServer(("192.168.1.21", 8717), nyaink.Handler,
                                bind_and_activate=False) as server:
            server.serve_forever = server.service_actions
            with self.assertRaisesRegex(OSError, "Bonjour"):
                server.serve_bonjour("en0")

    @patch("nyaink.bonjour_interface", return_value="en0")
    @patch("nyaink.server_for")
    @patch("nyaink.Library")
    def test_publication_is_explicit(self, library, server_for, interface):
        server = server_for.return_value.__enter__.return_value
        for flags in ([], ["--host", "192.168.1.5"]):
            with patch("sys.argv", ["nyaink.py", "serve", *flags]), redirect_stdout(io.StringIO()):
                nyaink.main()
            interface.assert_not_called()
            server.serve_bonjour.assert_not_called()
        self.assertEqual(server.serve_forever.call_count, 2)
        with patch("sys.argv", ["nyaink.py", "serve", "--host", "192.168.1.5", "--bonjour"]), \
                redirect_stdout(io.StringIO()):
            nyaink.main()
        interface.assert_called_once_with("192.168.1.5")
        server.serve_bonjour.assert_called_once_with("en0")


class BridgeTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.home = Path(directory.name)
        self.library = nyaink.Library(self.home)
        self.server = nyaink.server_for(self.library, port=0)
        self.token = self.library.token()
        thread = Thread(target=self.server.serve_forever, args=(0.01,))
        thread.start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(thread.join)
        self.addCleanup(self.server.shutdown)
        quiet = patch.object(nyaink.Handler, "log_message")
        quiet.start()
        self.addCleanup(quiet.stop)

    def request(self, path, body=None, status=200, authorization=None):
        if authorization is None:
            authorization = "Bearer " + self.token
        connection = HTTPConnection(*self.server.server_address, timeout=5)
        try:
            headers = {"Authorization": authorization} if authorization else {}
            if isinstance(body, dict):
                body = json.dumps(body, ensure_ascii=False).encode()
                headers["Content-Type"] = "application/json"
            connection.request("GET" if body is None else "POST", path, body, headers)
            response = connection.getresponse()
            data = response.read()
            self.assertEqual(response.status, status, data)
            self.assertEqual(int(response.getheader("Content-Length")), len(data))
            return json.loads(data) if response.getheader("Content-Type").startswith("application/json") else data
        finally:
            connection.close()

    def cli(self, *args, stdin=""):
        return subprocess.run(
            [sys.executable, nyaink.__file__, *args],
            env=dict(os.environ, NYAINK_HOME=str(self.home)),
            text=True, input=stdin, capture_output=True, check=True,
        ).stdout.strip()

    def test_pairing(self):
        self.assertEqual(self.server.server_address[0], "127.0.0.1")
        self.assertEqual(nyaink.Library(self.home).token(), self.token)
        self.assertEqual(len(self.token), 24)
        self.assertEqual((self.home / "token").stat().st_mode & 0o777, 0o600)
        for auth in ("", "Bearer wrong"):
            for path, body in [("/v1/tasks", None), ("/v1/tasks", {"title": "task"}),
                               ("/v1/notes", PNG), ("/v1/books", None), ("/v1/books/a", None)]:
                self.request(path, body, 401, auth)
        self.assertFalse(self.library.tasks())
        self.assertFalse(list(self.library.notes.iterdir()))

    def test_task_round_trip(self):
        task_id = self.request("/v1/tasks", {"title": "分析实验。"}, 201)["id"]
        self.assertEqual(self.request("/v1/tasks"), {"tasks": [
            {"title": "分析实验。", "id": task_id, "status": "queued", "result": ""}
        ]})
        self.cli("update", task_id, "running", "已开始")
        self.assertEqual(json.loads(self.cli("show", task_id))["result"], "已开始")
        self.cli("update", task_id, "done", stdin="结果一\n结果二")
        second = self.cli("create", "下一个任务")
        self.assertIn("下一个任务", self.cli("list"))
        tasks = self.request("/v1/tasks")["tasks"]
        self.assertEqual([t["id"] for t in tasks], [second, task_id])
        self.assertEqual(tasks[1]["status"], "done")
        self.assertEqual(tasks[1]["result"], "结果一\n结果二")

    def test_books_are_confined_to_catalog(self):
        books = self.library.books
        volumes = {"示例 1#.PDF": b"%PDF", "笔记.txt": "中文".encode(), "笔记.md": b"# Hi!"}
        for name, data in volumes.items():
            (books / name).write_bytes(data)
        (books / "outside.txt").symlink_to(self.home / "token")
        (books / ".hidden.md").touch()
        (books / "secret.py").touch()
        (books / "folder.pdf").mkdir()
        catalog = self.request("/v1/books")["books"]
        self.assertEqual({b["title"] for b in catalog}, set(volumes))
        for book in catalog:
            self.assertRegex(book["id"], "^[a-zA-Z0-9_-]+$")
            self.assertEqual(book["format"], book["title"].split(".")[-1].lower())
            self.assertEqual(self.request("/v1/books/" + book["id"]), volumes[book["title"]])
        for path in ("../token", "%2E%2E%2Ftoken", "outside.txt", "unknown", ""):
            self.request("/v1/books/" + path, status=404)
        old = books / catalog[0]["title"]
        old.unlink()
        old.symlink_to(self.home / "token")
        self.request("/v1/books/" + catalog[0]["id"], status=404)

    def test_concurrent_notes_and_tasks(self):
        def send(_):
            note = self.request("/v1/notes", PNG, 201)
            task = self.request("/v1/tasks", {"title": "同名"}, 201)
            return note["id"], task["id"]
        with ThreadPoolExecutor(max_workers=4) as pool:
            pairs = list(pool.map(send, range(8)))
        self.assertEqual(len({i for i, _ in pairs}), 8)
        self.assertEqual(len({i for _, i in pairs}), 8)
        for note, _ in pairs:
            self.assertEqual((self.library.notes / (note + ".png")).read_bytes(), PNG)

    def test_invalid_requests(self):
        for body in (b"{", b"[]", {}, {"title": " "}, {"title": 3}):
            self.request("/v1/tasks", body, 400)
        self.request("/v1/notes", PNG[:-5], 400)
        self.request("/v1/codex", b"run", 404)
        self.request("/v1/notes", status=404)
        self.assertFalse(self.library.tasks())
        self.assertFalse(list(self.library.notes.iterdir()))

    @patch("nyaink.subprocess.run")
    def test_codex_is_local_and_interactive(self, launch):
        prompt = "--help; echo $HOME"
        task_id = self.request("/v1/tasks", {"title": prompt}, 201)["id"]
        with patch("sys.stdin.isatty", return_value=False), self.assertRaises(ValueError):
            nyaink.run_codex(self.library, task_id)
        with patch("sys.stdin.isatty", return_value=True), redirect_stdout(io.StringIO()):
            with patch("builtins.input", return_value="no"):
                nyaink.run_codex(self.library, task_id)
            launch.assert_not_called()
            self.assertEqual(self.library.task(task_id)["status"], "queued")

            def answer(argv, input, **kwargs):
                self.assertNotIn(prompt, argv)
                self.assertEqual(input, prompt)
                self.assertEqual(argv[argv.index("--sandbox") + 1], "read-only")
                self.assertFalse(kwargs.get("shell"))
                self.assertEqual(self.library.task(task_id)["status"], "running")
                Path(argv[argv.index("--output-last-message") + 1]).write_text("答案")
            launch.side_effect = answer
            with patch("builtins.input", return_value="yes"):
                nyaink.run_codex(self.library, task_id)
                with self.assertRaises(ValueError):
                    nyaink.run_codex(self.library, task_id)
            launch.assert_called_once()
            self.assertEqual(self.library.task(task_id)["result"], "答案")
            self.assertEqual(self.library.task(task_id)["status"], "done")

    @patch("nyaink.subprocess.run", side_effect=FileNotFoundError("codex"))
    def test_codex_failure(self, launch):
        task_id = self.library.create("任务")
        with patch("sys.stdin.isatty", return_value=True), patch("builtins.input", return_value="yes"):
            with redirect_stdout(io.StringIO()), self.assertRaises(FileNotFoundError):
                nyaink.run_codex(self.library, task_id)
        self.assertEqual(self.library.task(task_id)["status"], "failed")


if __name__ == "__main__":
    unittest.main()
