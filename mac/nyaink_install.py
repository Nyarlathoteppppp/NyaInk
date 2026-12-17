#!/usr/bin/env python3
"""Install and open NyaInk on one USB-connected XF-E97 via standard ADB."""

import argparse
from pathlib import Path
import subprocess
import sys


APK = Path(__file__).resolve().parents[1] / "build/NyaInk-debug.apk"
MAIN = "io.nyaink/.MainActivity"


def run_adb(*args):
    result = subprocess.run(["adb", *args], stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, text=True)
    output = result.stdout.strip()
    if result.returncode:
        raise RuntimeError(output or f"adb 退出码 {result.returncode}")
    return output


def connect():
    targets = []
    for line in run_adb("devices", "-l").splitlines():
        fields = line.split()
        if (fields[1:2] == ["device"] and "device:XF-E97" in fields
                and "model:IFLYTEK_AINOTE_9_7" in fields
                and any(f.startswith("usb:") for f in fields)):
            targets.extend(f.split(":", 1)[1] for f in fields if f.startswith("transport_id:"))
    if len(targets) != 1:
        raise RuntimeError("请用 USB 连接一台 XF-E97，解锁并允许这台 Mac 调试")

    def device(*args):
        return run_adb("-t", targets[0], *args)

    return device


def check(device):
    try:
        packages = device("shell", "pm", "list", "packages", "--show-versioncode", "io.nyaink")
    except RuntimeError as exc:
        raise RuntimeError(f"系统未返回安装状态，无法确认 NyaInk 是否已安装。\n{exc}") from exc
    for line in packages.splitlines():
        if line.split()[:1] == ["package:io.nyaink"]:
            return f"系统已登记 {line}"
    if packages and not packages.startswith("package:"):
        raise RuntimeError(f"无法确认安装状态。\n{packages}")
    return "系统应用列表中未找到 io.nyaink"


def install(device):
    if not APK.is_file():
        raise FileNotFoundError("请先运行 ./scripts/build.sh 生成 NyaInk APK")
    try:
        result = device("install", "-r", str(APK))
    except RuntimeError as exc:
        raise RuntimeError(f"ADB 安装失败，未执行启动。\n{exc}") from exc
    if "Success" not in result.splitlines():
        raise RuntimeError(f"系统未确认安装成功，未执行启动。\n{result}")
    print("系统已确认安装 NyaInk，正在启动。", flush=True)
    try:
        result = device("shell", "am", "start", "-W", "-n", MAIN)
    except RuntimeError as exc:
        raise RuntimeError(f"已安装，ADB 启动失败。\n{exc}") from exc
    lines = result.splitlines()
    if "Status: ok" not in lines or f"Activity: {MAIN}" not in lines:
        raise RuntimeError(f"未确认 NyaInk 主界面已打开。\n{result}")
    return "已打开 NyaInk 主界面。未更改默认桌面。"


def main():
    parser = argparse.ArgumentParser(description="用 ADB 在讯飞 XF-E97 上安装并打开 NyaInk")
    parser.add_argument("--check", action="store_true", help="只查询安装状态，不安装或启动")
    args = parser.parse_args()
    device = connect()
    print(check(device) if args.check else install(device))


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError) as exc:
        sys.exit(str(exc))
