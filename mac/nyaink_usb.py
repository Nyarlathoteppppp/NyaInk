#!/usr/bin/env python3
"""Optional USB import into the stock iFlytek T1B reader over MTP."""

import argparse
from contextlib import contextmanager
from itertools import count
from pathlib import Path
import struct
import sys


STORAGE = 0x10001
ROOT = 0xFFFFFFFF
READER = "讯飞阅读"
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


def find(cmd, parent, name):
    handles = cmd(GET_HANDLES, STORAGE, 0, parent)
    for (handle,) in struct.iter_unpack("<I", handles[4:]):
        info = cmd(GET_INFO, handle)
        current, _ = mtp_text(info, OBJECT.size)
        if current.casefold() == name.casefold():
            return handle
    return None


def send(path):
    if path.suffix.lower() not in {".pdf", ".txt", ".epub", ".mobi"}:
        raise ValueError("仅支持 PDF、TXT、EPUB 和 MOBI")
    data = path.read_bytes()
    with tablet() as cmd:
        parent = find(cmd, ROOT, READER)
        if parent is None:
            raise OSError(f"未找到「{READER}」目录")
        handle = find(cmd, parent, path.name)
        if handle is not None:
            if cmd(GET_OBJECT, handle) != data:
                raise FileExistsError("同名文件内容不同，已保留原文件，请改名后重试")
            return f"文件已存在，内容一致，未重复发送 · {path.name}"

        filename = path.name.encode("utf-16le") + b"\0\0"
        info = OBJECT.pack(STORAGE, 0x3000, len(data), parent)
        info += bytes([len(filename) // 2]) + filename + bytes(3)
        reply = cmd(SEND_INFO, STORAGE, parent, payload=info)
        _, _, handle = struct.unpack("<III", reply)
        cmd(SEND_OBJECT, payload=data)
        if cmd(GET_OBJECT, handle) != data:
            raise OSError("回读内容与本地文件不一致，请检查设备中的文件")
    return f"已发送并回读核对 · {READER}/{path.name} · {len(data)} 字节"


def main():
    parser = argparse.ArgumentParser(description="讯飞 T1B 原厂阅读器 USB 导入")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("status", help="查看型号、电量和存储空间")
    commands.add_parser("send", help="导入单个阅读文件").add_argument("file", type=Path)
    args = parser.parse_args()
    if args.command == "status":
        with tablet() as cmd:
            print(status(cmd))
    else:
        print(send(args.file))


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(130)
    except (OSError, ValueError, RuntimeError, struct.error) as error:
        sys.exit(str(error))
