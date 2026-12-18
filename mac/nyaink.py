#!/usr/bin/env python3
"""NyaInk's local task queue, bookshelf and ink inbox. Python 3.9+, standard library."""

import argparse
from base64 import urlsafe_b64encode
from contextlib import closing
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from ipaddress import IPv4Address
import json
import os
from pathlib import Path
import secrets
import shutil
import signal
import sqlite3
import subprocess
import sys
import tempfile
from urllib.parse import urlsplit


FORMATS = {".pdf": "application/pdf", ".txt": "text/plain", ".md": "text/markdown"}
STATES = ("queued", "running", "done", "failed")
DEFAULT_HOME = Path.home() / "Library" / "Application Support" / "NyaInk"


class Library:
    def __init__(self, home):
        self.home = Path(home).expanduser()
        self.books = self.home / "books"
        self.notes = self.home / "notes"
        self.home.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.books.mkdir(exist_ok=True)
        self.notes.mkdir(exist_ok=True)
        with self.connect() as db:
            db.execute("""CREATE TABLE IF NOT EXISTS tasks (
                id INTEGER PRIMARY KEY, title TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'queued', result TEXT NOT NULL DEFAULT ''
            )""")

    def token(self):
        path = self.home / "token"
        if not path.exists():
            with path.open("x", encoding="ascii") as stream:
                os.fchmod(stream.fileno(), 0o600)
                stream.write(secrets.token_urlsafe(18) + "\n")
        token = path.read_text(encoding="ascii").strip()
        if not token:
            raise ValueError("配对码文件为空，移除空文件后重新启动服务")
        return token

    def connect(self):
        db = sqlite3.connect(self.home / "tasks.sqlite3", isolation_level=None)
        db.row_factory = sqlite3.Row
        return closing(db)

    def create(self, title, *, source=None):
        if not isinstance(title, str) or not title.strip():
            raise ValueError("请输入任务内容")
        title = title.strip()
        with self.connect() as db, db:
            if source is not None:
                # A saved document is read again when collecting its reply.
                # Claim it and record its task together, even on a second launch.
                db.execute("BEGIN IMMEDIATE")
                db.execute("""CREATE TABLE IF NOT EXISTS imports (
                    source TEXT PRIMARY KEY, task_id INTEGER NOT NULL REFERENCES tasks(id))""")
                last = db.execute("""SELECT id, title FROM imports JOIN tasks ON id=task_id
                                     WHERE source=?""", (source,)).fetchone()
                if last and last["title"] == title:
                    return str(last["id"])
            cursor = db.execute("INSERT INTO tasks(title) VALUES (?)", (title,))
            if source is not None:
                db.execute("INSERT OR REPLACE INTO imports VALUES (?, ?)", (source, cursor.lastrowid))
            return str(cursor.lastrowid)

    def tasks(self):
        with self.connect() as db:
            rows = db.execute("SELECT * FROM tasks ORDER BY id DESC")
            return [dict(row, id=str(row["id"])) for row in rows]

    def task(self, task_id):
        with self.connect() as db:
            row = db.execute("SELECT * FROM tasks WHERE id=?", (task_id,)).fetchone()
            if not row:
                raise ValueError("任务不存在")
            return dict(row, id=str(row["id"]))

    def update(self, task_id, status, result, *, from_status=None):
        sql = "UPDATE tasks SET status=?, result=? WHERE id=?"
        params = [status, result, task_id]
        if from_status is not None:
            sql += " AND status=?"
            params.append(from_status)
        with self.connect() as db:
            if not db.execute(sql, params).rowcount:
                raise ValueError("任务不存在或已被接手")

    def catalog(self):
        # Only names from this directory can be resolved, never a URL-supplied path.
        for path in sorted(self.books.iterdir()):
            ext = path.suffix.lower()
            if ext in FORMATS and not path.name.startswith(".") and not path.is_symlink() and path.is_file():
                book_id = urlsafe_b64encode(path.name.encode()).decode().rstrip("=")
                yield {"id": book_id, "title": path.name, "format": ext[1:]}

    def note(self, data):
        if not data.startswith(b"\x89PNG\r\n\x1a\n") or not data.endswith(b"IEND\xaeB\x60\x82"):
            raise ValueError("需要完整的 PNG 笔记")
        with tempfile.NamedTemporaryFile(dir=self.notes, prefix="ink-", suffix=".png", delete=False) as f:
            f.write(data)
            return Path(f.name).stem


class Handler(BaseHTTPRequestHandler):
    def authenticate(self):
        header = self.headers.get("Authorization", "").encode("latin-1")
        if not secrets.compare_digest(header, self.server.authorization):
            self.reply(401, {"error": "配对码不匹配"})
            return False
        return True

    def headers_for(self, status, mime, size):
        self.send_response(status)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(size))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()

    def reply(self, status, payload):
        data = json.dumps(payload, ensure_ascii=False).encode()
        self.headers_for(status, "application/json; charset=utf-8", len(data))
        self.wfile.write(data)

    def do_GET(self):
        if not self.authenticate():
            return
        library = self.server.library
        path = urlsplit(self.path).path
        if path == "/v1/tasks":
            self.reply(200, {"tasks": library.tasks()})
        elif path == "/v1/books":
            self.reply(200, {"books": list(library.catalog())})
        elif path.startswith("/v1/books/"):
            self.book(path[len("/v1/books/"):])
        else:
            self.reply(404, {"error": "未知接口"})

    def book(self, book_id):
        library = self.server.library
        item = next((b for b in library.catalog() if b["id"] == book_id), None)
        if not item:
            self.reply(404, {"error": "未找到书籍"})
            return
        path = library.books / item["title"]
        try:
            # O_NOFOLLOW also protects against a link swapped in after catalog().
            fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW)
        except OSError:
            self.reply(404, {"error": "无法打开书籍"})
            return
        with os.fdopen(fd, "rb") as stream:
            self.headers_for(200, FORMATS[path.suffix.lower()], os.fstat(fd).st_size)
            shutil.copyfileobj(stream, self.wfile)

    def do_POST(self):
        if not self.authenticate():
            return
        library = self.server.library
        path = urlsplit(self.path).path
        if path not in ("/v1/tasks", "/v1/notes"):
            self.reply(404, {"error": "未知接口"})
            return
        length = self.headers.get("Content-Length", "")
        if not length.isdecimal() or not length.isascii():
            self.reply(411, {"error": "需要 Content-Length"})
            return
        try:
            data = self.rfile.read(int(length))
            if path == "/v1/tasks":
                body = json.loads(data)
                task_id = library.create(body.get("title") if isinstance(body, dict) else None)
                self.reply(201, {"id": task_id})
            else:
                self.reply(201, {"id": library.note(data)})
        except (ValueError, OverflowError, RecursionError):
            self.reply(400, {"error": "请提交带 title 的 JSON 任务或完整的 PNG 笔记"})


def bonjour_interface(host):
    """Find the network that owns the selected LAN address, not the default route."""
    try:
        ip = IPv4Address(host)
    except ValueError:
        raise ValueError("--bonjour 需要用 --host 指定这台 Mac 的局域网 IPv4 地址") from None
    if ip.is_loopback or ip.is_unspecified:
        raise ValueError("--bonjour 需要用 --host 指定这台 Mac 的局域网 IPv4 地址")
    config = subprocess.run(["/sbin/ifconfig", "-a", "inet"], check=True,
                            stdout=subprocess.PIPE, text=True).stdout
    interface = None
    matches = set()
    for line in config.splitlines():
        if line and not line[0].isspace():
            interface = line.split(":", 1)[0] if "BROADCAST" in line and "MULTICAST" in line else None
        elif interface and line.split()[:2] == ["inet", host]:
            matches.add(interface)
    if len(matches) != 1:
        raise ValueError(f"无法为 {host} 确定唯一的局域网接口，请检查 Wi-Fi 或以太网地址")
    return matches.pop()


class BridgeServer(ThreadingHTTPServer):
    publisher = None

    def service_actions(self):
        if self.publisher is not None and self.publisher.poll() is not None:
            raise OSError("Bonjour 发布进程已退出，请检查 dns-sd 输出")

    def serve_bonjour(self, interface):
        host, port = self.server_address
        # Register only this IPv4 address. A normal host registration may also
        # return IPv6 and aliases on which the HTTP server is not listening.
        name = f"nyaink-{host.replace('.', '-')}.local."
        command = ["/usr/bin/dns-sd", "-i", interface, "-P", "NyaInk",
                   "_nyaink._tcp.", "local.", str(port), name, host]

        def stop(signum, frame):
            raise SystemExit(128 + signum)

        old_handlers = {s: signal.signal(s, stop) for s in (signal.SIGTERM, signal.SIGHUP)}
        try:
            with subprocess.Popen(command) as process:
                self.publisher = process
                try:
                    self.serve_forever()
                finally:
                    self.publisher = None
                    process.terminate()
        finally:
            for sig, handler in old_handlers.items():
                signal.signal(sig, handler)


def server_for(library, host="127.0.0.1", port=8717):
    token = library.token()
    server = BridgeServer((host, port), Handler)
    server.library = library
    server.authorization = ("Bearer " + token).encode()
    return server


def run_codex(library, task_id):
    """Only the interactive local CLI can start or retry a Codex task."""
    task = library.task(task_id)
    if task["status"] not in ("queued", "failed"):
        raise ValueError("仅可接手 queued 或重试 failed 任务")
    if not sys.stdin.isatty():
        raise ValueError("请在本机交互式终端确认")
    # repr escapes terminal control sequences from untrusted task text.
    print(f"待发送给 Codex 的问题：{task['title']!r}")
    print(f"工作目录：{Path.cwd()}。回答将同步给已配对设备。")
    action = "重试" if task["status"] == "failed" else "运行"
    if input(f"{action}只读 Codex？输入 yes 确认：") != "yes":
        return
    library.update(task_id, "running", "Codex 正在处理", from_status=task["status"])
    try:
        with tempfile.TemporaryDirectory() as tmp:
            output = Path(tmp) / "answer.txt"
            subprocess.run(
                ["codex", "--ask-for-approval", "never", "exec", "--sandbox", "read-only",
                 "--ignore-user-config", "--ephemeral", "--skip-git-repo-check",
                 "--output-last-message", str(output), "-"],
                input=task["title"], text=True, check=True,
            )
            answer = output.read_text(encoding="utf-8")
    except (OSError, subprocess.CalledProcessError, KeyboardInterrupt):
        library.update(task_id, "failed", "Codex 任务未完成，请查看 Mac 终端")
        raise
    library.update(task_id, "done", answer)


def main():
    parser = argparse.ArgumentParser(description="NyaInk 墨水屏伴侣")
    commands = parser.add_subparsers(dest="command", required=True)
    serve = commands.add_parser("serve", help="启动书架、笔记和任务服务")
    serve.add_argument("--host", default="127.0.0.1")
    serve.add_argument("--port", type=int, default=8717)
    serve.add_argument("--bonjour", action="store_true",
                       help="在 --host 指定的 Mac 局域网 IPv4 所在接口公布 NyaInk 服务")
    commands.add_parser("list", help="列出任务")
    commands.add_parser("create", help="创建任务，输出 ID").add_argument("title")
    commands.add_parser("show", help="查看一条任务").add_argument("id")
    commands.add_parser("codex", help="在终端确认后交给只读 Codex").add_argument("id")
    update = commands.add_parser("update", help="更新任务，结果可从 stdin 读取")
    update.add_argument("id")
    update.add_argument("status", choices=STATES)
    update.add_argument("result", nargs="?")
    args = parser.parse_args()
    library = Library(os.environ.get("NYAINK_HOME", DEFAULT_HOME))
    if args.command == "serve":
        interface = bonjour_interface(args.host) if args.bonjour else None
        with server_for(library, args.host, args.port) as server:
            print(f"监听 http://{args.host}:{server.server_port}")
            print(f"书架 {library.books}\n笔记 {library.notes}")
            print(f"配对码 {library.token()}", flush=True)
            if interface:
                server.serve_bonjour(interface)
            else:
                server.serve_forever()
    elif args.command == "list":
        for task in library.tasks():
            print(f"{task['id']}  {task['status']}  {task['title']!r}")
    elif args.command == "create":
        print(library.create(args.title))
    elif args.command == "show":
        print(json.dumps(library.task(args.id), ensure_ascii=False, indent=2))
    elif args.command == "codex":
        run_codex(library, args.id)
    elif args.command == "update":
        result = args.result
        if result is None:
            result = "" if sys.stdin.isatty() else sys.stdin.read()
        library.update(args.id, args.status, result)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(130)
    except (ValueError, OSError, sqlite3.Error, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
