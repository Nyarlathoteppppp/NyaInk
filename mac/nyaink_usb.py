#!/usr/bin/env python3
"""Transfer books, office documents and the signature background over T1B MTP."""

import argparse
from contextlib import contextmanager
from io import BytesIO
from itertools import count
import os
from pathlib import Path
import re
import sqlite3
import struct
import subprocess
import sys
import xml.etree.ElementTree as ET
from zipfile import BadZipFile, ZipFile

import nyaink


STORAGE = 0x10001
ROOT = 0xFFFFFFFF
READER = "讯飞阅读"
OFFICE = "office文档"
QUESTION = "NyaInk-提问.docx"
SLEEP_IMAGE = Path(__file__).resolve().parents[1] / "build/T1/sleep.png"
SLEEP_NAME = ".sleep.png"
HEADER = struct.Struct("<IHHI")  # Length, container type, code, transaction ID
OBJECT = struct.Struct("<IH2xI26xI10x")  # Storage, format, size, parent
GET_HANDLES, GET_INFO, GET_OBJECT = 0x1007, 0x1008, 0x1009
SEND_INFO, SEND_OBJECT = 0x100C, 0x100D


def transaction(source, sink, tid, op, *params, payload=None):
    args = struct.pack(f"<{len(params)}I", *params)
    sink.write(HEADER.pack(HEADER.size + len(args), 1, op, tid) + args, 3500)
    if payload is not None:
        data = HEADER.pack(HEADER.size + len(payload), 2, op, tid) + payload
        if sink.write(data, 12000) != len(data):
            raise OSError("USB 写入中断")
        if len(data) % sink.wMaxPacketSize == 0:
            sink.write(b"", 2500)

    # An incoming data container is followed by the operation's response.
    body = None
    while True:
        packet = bytearray(source.read(16384, 6000))
        if not packet:  # End of a bulk transfer aligned to a USB packet.
            continue
        size, kind, code, idx = HEADER.unpack_from(packet)
        if idx != tid:
            raise OSError("MTP 响应与请求不匹配")
        if kind == 3:
            if code != 0x2001:
                raise OSError(f"MTP 操作 {op:#x} 返回 {code:#x}")
            return body if body is not None else packet[HEADER.size:]
        if kind != 2 or code != op:
            raise OSError("MTP 数据包不匹配")
        while len(packet) < size:
            packet.extend(source.read(16384, 6000))
        body = packet[HEADER.size:]


@contextmanager
def tablet():
    try:
        import libusb_package
        import usb.util
    except ImportError:
        raise RuntimeError("请先在当前 Python 环境中安装 pyusb 和 libusb-package") from None

    device = libusb_package.find(idVendor=3725, idProduct=8221)
    if device is None:
        raise OSError("未找到讯飞 T1B，请用 USB 数据线连接并打开文件传输")
    try:
        interface = device.get_active_configuration()[(0, 0)]
        if device.product != "IFLYTEK AINOTE 9.7" or usb.util.get_string(device, interface.iInterface) != "MTP":
            raise OSError("设备型号或 MTP 接口不符")
        bulk = {ep.bEndpointAddress >> 7: ep for ep in interface if ep.bmAttributes == 2}
        ids = count()

        def command(op, *params, payload=None):
            return transaction(bulk[1], bulk[0], next(ids), op, *params, payload=payload)

        command(0x1002, 1)  # OpenSession
        try:
            yield command
        finally:
            command(0x1003)  # CloseSession
    finally:
        usb.util.dispose_resources(device)


def mtp_text(data, start):
    end = start + 1 + data[start] * 2
    return data[start + 1:end].decode("utf-16le").rstrip("\0"), end


def status(cmd):
    info = cmd(0x1001)  # GetDeviceInfo
    _, pos = mtp_text(info, 8)
    pos += 2  # Functional mode
    for _ in range(5):  # Supported operations, events, properties and formats
        pos += 4 + 2 * struct.unpack_from("<I", info, pos)[0]
    _, pos = mtp_text(info, pos)  # Manufacturer
    model, _ = mtp_text(info, pos)
    battery = int.from_bytes(cmd(0x1015, 0x5001), "little")
    total, free = struct.unpack_from("<QQ", cmd(0x1005, STORAGE), 6)
    return f"{model} · 电量 {battery}% · 可用 {free / 2**30:.2f} GiB / {total / 2**30:.2f} GiB"


def entries(cmd, parent):
    handles = cmd(GET_HANDLES, STORAGE, 0, parent)
    for (handle,) in struct.iter_unpack("<I", handles[4:]):
        info = cmd(GET_INFO, handle)
        current, _ = mtp_text(info, OBJECT.size)
        yield current, handle


def find(cmd, parent, name):
    return next((h for n, h in entries(cmd, parent) if n.casefold() == name.casefold()), None)


def docx_entries(cmd):
    folder = find(cmd, ROOT, OFFICE)
    if folder is None:
        raise FileNotFoundError(f"未找到「{OFFICE}」目录")
    for name, handle in entries(cmd, folder):
        if Path(name).suffix.lower() == ".docx":
            yield name, handle


def choose_docx():
    # The stock writing app makes a new timestamped filename on every export.
    # Release MTP while the owner decides which document to open.
    with tablet() as cmd:
        names = [name for name, _ in docx_entries(cmd)]
    if not names:
        raise FileNotFoundError(f"「{OFFICE}」里没有 DOCX。可在平板「写作 → 分享 → WPS」导出。")
    for number, name in enumerate(names, 1):
        print(f"{number}  {name!r}")
    choice = input("选择要收发的文档编号，直接回车取消：").strip()
    if not choice:
        return None
    if not choice.isdecimal() or not 1 <= int(choice) <= len(names):
        raise ValueError("没有这个编号，未读取文档正文")
    return names[int(choice) - 1]


def read_question(docx=QUESTION):
    with tablet() as cmd:
        for name, handle in docx_entries(cmd):
            if name.casefold() == docx.casefold():
                data = cmd(GET_OBJECT, handle)
                break
        else:
            raise FileNotFoundError(f"未找到「{OFFICE}/{docx}」，可用 list-docx 查看文件名")
    return name, question_text(data, name)


def question_text(data, name=QUESTION):
    """Read body paragraphs only. The template keeps instructions in the footer."""
    try:
        with ZipFile(BytesIO(data)) as doc:
            body = ET.fromstring(doc.read("word/document.xml"))
    except (BadZipFile, KeyError, ET.ParseError) as exc:
        raise ValueError(f"无法读取 {name}，请在 WPS 中保存为 DOCX 后重试") from exc
    w = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"
    spaces = {w + "br": "\n", w + "cr": "\n", w + "tab": "\t"}
    paragraphs = []
    # R_2.1.2 puts an untitled note's date in a centered first paragraph and
    # in its export name. An empty note must not turn that date into a question.
    export_title, separator, _ = name.partition("_分享_")
    auto_date = separator and re.fullmatch(r"\d{4}年\d{1,2}月\d{1,2}日", export_title)
    for paragraph in body.iter(w + "p"):
        text = "".join((item.text or "") if item.tag == w + "t" else spaces.get(item.tag, "")
                       for item in paragraph.iter())
        if auto_date and text.strip():
            auto_date = False
            alignment = paragraph.find(f"{w}pPr/{w}jc")
            if (text.strip() == export_title and alignment is not None
                    and alignment.get(w + "val") == "center"):
                continue
        paragraphs.append(text)
    question = "\n".join(paragraphs).strip()
    if not question:
        raise ValueError("正文中没有文字。请用键盘输入或把手写转成文字后保存")
    return question


def sync(library, *, docx=QUESTION, codex=False):
    name, question = read_question(docx)
    task_id = library.create(question, source=f"{OFFICE}/{name}")
    task = library.task(task_id)
    if codex and task["status"] in ("queued", "failed"):
        nyaink.run_codex(library, task_id)
        task = library.task(task_id)
    summary = f"任务 {task_id}  {task['status']}  {task['title']!r}"
    if task["status"] != "done":
        return summary
    answer = f"{task['title']}\n\n{task['result']}\n"
    transfer = _upload(READER, f"NyaInk-回复-{task_id}.txt", answer.encode("utf-8-sig"), revisions=True)
    return f"{summary}\n{transfer}"


def send(path):
    suffix = path.suffix.lower()
    if suffix not in {".pdf", ".txt", ".epub", ".mobi", ".docx"}:
        raise ValueError("仅支持 PDF、TXT、EPUB、MOBI 和 DOCX")
    return _upload(OFFICE if suffix == ".docx" else READER, path.name, path.read_bytes())


def stage_sleep():
    """Stage only the shared-storage PNG read by the stock signature editor."""
    if not SLEEP_IMAGE.is_file():
        raise FileNotFoundError("请先运行 python3 scripts/boot-screen.py --t1")
    guidance = (
        "\n首次设置时，点桌面右上角的齿轮，打开「全部设置 → 签名设置」。"
        "\n未看到新背景或要保留旧签名时，请直接退出。空白保存可能清除旧签名。"
        "\n看到新背景且无需保留签名时，点「修改签名」，等一秒，不落笔点「确定」。退出后短按电源键检查。"
    )
    data = SLEEP_IMAGE.read_bytes()
    with tablet() as cmd:
        existing = find(cmd, ROOT, SLEEP_NAME)
        if existing is not None:
            if cmd(GET_OBJECT, existing) != data:
                raise FileExistsError("设备已有不同的 .sleep.png，已保留原图")
            return "共享存储顶层的 .sleep.png 与本地一致，未重复发送" + guidance
        _write_file(cmd, ROOT, SLEEP_NAME, data, 0x380B)  # PNG
    # The editor looks up a specific filename, not the transient MTP handle.
    with tablet() as cmd:
        handle = find(cmd, ROOT, SLEEP_NAME)
        if handle is None or cmd(GET_OBJECT, handle) != data:
            raise OSError("无法从共享存储顶层按原名回读 .sleep.png，请检查设备中的文件")
    return f"已按文件名回读核对 .sleep.png（{len(data)} 字节）" + guidance


def _reply_target(cmd, parent, name, data):
    # A Mac update can change the answer without changing the task number.
    # Compare the newest edition only, including when an answer is reverted.
    stem = Path(name).stem
    pattern = re.compile(re.escape(stem) + r"(?:-v([1-9][0-9]*))?\.txt", re.IGNORECASE)
    latest = None
    for filename, handle in entries(cmd, parent):
        match = pattern.fullmatch(filename)
        if match:
            version = int(match[1] or 1)
            if latest is None or version > latest[0]:
                latest = version, filename, handle
    if latest is None:
        return name, False
    version, previous, handle = latest
    if cmd(GET_OBJECT, handle) == data:
        return previous, True
    return f"{stem}-v{version + 1}.txt", False


def _upload(folder, name, data, *, revisions=False):
    with tablet() as cmd:
        parent = find(cmd, ROOT, folder)
        if parent is None:
            raise OSError(f"未找到「{folder}」目录")
        if revisions:
            name, exists = _reply_target(cmd, parent, name, data)
        else:
            handle = find(cmd, parent, name)
            exists = handle is not None
            if exists and cmd(GET_OBJECT, handle) != data:
                raise FileExistsError("同名文件内容不同，已保留原文件，请改名后重试")
        if exists:
            return f"文件已存在，内容一致，未重复发送 · {name}"

        _write_file(cmd, parent, name, data, 0x3000)
    return f"已发送并回读核对 · {folder}/{name} · {len(data)} 字节"


def _write_file(cmd, parent, name, data, file_format):
    filename = name.encode("utf-16le") + b"\0\0"
    info = OBJECT.pack(STORAGE, file_format, len(data), 0 if parent == ROOT else parent)
    info += bytes([len(filename) // 2]) + filename + bytes(3)
    reply = cmd(SEND_INFO, STORAGE, parent, payload=info)
    _, _, handle = struct.unpack("<III", reply)
    cmd(SEND_OBJECT, payload=data)
    if cmd(GET_OBJECT, handle) != data:
        raise OSError("回读内容与本地文件不一致，请检查设备中的文件")


def main():
    parser = argparse.ArgumentParser(description="讯飞 T1B USB 导入书籍和文档")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("status", help="查看型号、电量和存储空间")
    commands.add_parser("stage-sleep", help="把 T1 签名背景放到共享存储顶层，不修改系统设置")
    commands.add_parser("send", help="导入一本书或一份 DOCX 文档").add_argument("file", type=Path)
    commands.add_parser("list-docx", help=f"只列出「{OFFICE}」中的 DOCX 文件名，不读取正文")
    tasks = commands.add_parser("sync", help="读取提问文档，已有回复则送到原厂书架")
    source = tasks.add_mutually_exclusive_group()
    source.add_argument("--docx", default=QUESTION, metavar="文件名",
                        help=f"指定「{OFFICE}」内的 DOCX 文件名，默认 {QUESTION}")
    source.add_argument("--choose", action="store_true", help="先按编号选取一份平板上的 DOCX")
    tasks.add_argument("--codex", action="store_true", help="在 Mac 上确认后交给只读 Codex")
    args = parser.parse_args()
    if args.command == "status":
        with tablet() as cmd:
            print(status(cmd))
    elif args.command == "stage-sleep":
        print(stage_sleep())
    elif args.command == "list-docx":
        with tablet() as cmd:
            for name, _ in docx_entries(cmd):
                print(name)
    elif args.command == "sync":
        name = choose_docx() if args.choose else args.docx
        if name is None:
            print("已取消，未读取文档正文")
            return
        library = nyaink.Library(os.environ.get("NYAINK_HOME", nyaink.DEFAULT_HOME))
        print(sync(library, docx=name, codex=args.codex))
    else:
        print(send(args.file))


if __name__ == "__main__":
    try:
        main()
    except (KeyboardInterrupt, EOFError):
        sys.exit(130)
    except (OSError, ValueError, RuntimeError, struct.error, sqlite3.Error,
            subprocess.CalledProcessError) as error:
        sys.exit(str(error))
