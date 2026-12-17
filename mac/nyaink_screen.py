#!/usr/bin/env python3
"""Capture a single JPEG from the XF-E97's stock USB projection service."""

import argparse
from contextlib import ExitStack
from datetime import datetime
from pathlib import Path
import socket
import sys

from nyaink_install import connect


USB_PORT = "tcp:43002"
SERVICE = "com.iflytek.einkcast/.service.CastService"
OUTPUT = Path(__file__).resolve().parents[1] / "private" / "output"


def cast(device, action):
    # The stock XFDX client uses the projection service's USB start/stop actions.
    intent = f"com.iflytek.EinkCast.ADB.Remote.{action}_CAST"
    try:
        device("shell", "proxy", "am", "start-service", "-n", SERVICE, "-a", intent)
    except RuntimeError as error:
        # R_2.1.2 reports a trailing CR as a command error even after starting
        # the service. Only a complete frame below counts as success.
        observed = (f"Starting service: Intent {{ act={intent} cmp={SERVICE} }}\n"
                    "/system/bin/proxy[40]: \n: not found")
        if str(error) != observed:
            raise


def read_frame(stream):
    data = bytearray()
    while True:
        chunk = stream.recv(65536)
        if not chunk:
            raise OSError("同屏已断开，未收到完整画面")
        offset = max(0, len(data) - 1)
        data.extend(chunk)
        if len(data) >= 2 and not data.startswith(b"\xff\xd8"):
            raise OSError("同屏没有返回 JPEG 画面")
        end = data.find(b"\xff\xd9", offset)
        if end >= 0:
            return data[:end + 2]


def capture(device):
    with ExitStack() as stack:
        listener = stack.enter_context(socket.socket())
        listener.bind(("127.0.0.1", 0))
        listener.listen(1)
        listener.settimeout(10)
        port = listener.getsockname()[1]
        device("reverse", "--no-rebind", USB_PORT, f"tcp:{port}")
        stack.callback(device, "reverse", "--remove", USB_PORT)
        cast(device, "START")
        stack.callback(cast, device, "STOP")
        stream, _ = listener.accept()
        stack.enter_context(stream)
        stream.settimeout(6)
        return read_frame(stream)


def main():
    parser = argparse.ArgumentParser(description="从一台 USB 连接的 XF-E97 读取一张当前画面")
    parser.parse_args()
    frame = capture(connect())
    OUTPUT.mkdir(parents=True, exist_ok=True)
    path = OUTPUT / f"NyaInk-{datetime.now():%Y%m%d-%H%M%S-%f}.jpg"
    with path.open("xb") as f:
        f.write(frame)
    print(path)


if __name__ == "__main__":
    try:
        main()
    except socket.timeout:
        sys.exit("USB 同屏超时，未取得完整画面")
    except (OSError, RuntimeError) as exc:
        sys.exit(str(exc))
