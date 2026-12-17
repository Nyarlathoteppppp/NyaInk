"""Test ADB deployment without connecting to a device."""

from pathlib import Path
from unittest import TestCase
from unittest.mock import Mock, call, patch

import nyaink_install as installer


PAD = ("tablet device usb:1 product:IFLYTEK AINOTE 9.7 "
       "model:IFLYTEK_AINOTE_9_7 device:XF-E97 transport_id:7\n")
AVD = "emulator-5620 device product:sdk model:sdk device:generic transport_id:8\n"


class InstallTests(TestCase):
    @patch.object(installer, "run_adb")
    def test_check_selects_only_usb_tablet_and_does_not_install(self, run):
        run.side_effect = [AVD + PAD, "package:io.nyaink versionCode:3"]
        self.assertIn("versionCode:3", installer.check(installer.connect()))
        self.assertEqual(run.call_args_list, [
            call("devices", "-l"),
            call("-t", "7", "shell", "pm", "list", "packages", "--show-versioncode", "io.nyaink")
        ])

    @patch.object(installer, "run_adb")
    def test_no_unique_device(self, run):
        for listing in (AVD, PAD + PAD.replace("id:7", "id:9"), PAD.replace("usb:1", "")):
            run.return_value = listing
            with self.assertRaises(RuntimeError):
                installer.connect()

    def test_package_query_denied_is_distinct_from_absent(self):
        with self.assertRaisesRegex(RuntimeError, "无法确认"):
            installer.check(Mock(side_effect=RuntimeError("error: not support command pm")))
        for packages in ("", "package:io.nyaink.other versionCode:1"):
            self.assertIn("未找到", installer.check(Mock(return_value=packages)))

    @patch.object(Path, "is_file", return_value=True)
    def test_install_rejected_never_starts(self, _):
        for response in (RuntimeError("not support command"), "Failure [INSTALL_FAILED_USER_RESTRICTED]"):
            device = Mock(side_effect=[response])
            with self.assertRaisesRegex(RuntimeError, "未执行启动"):
                installer.install(device)
            device.assert_called_once_with("install", "-r", str(installer.APK))

    @patch("builtins.print")
    @patch.object(Path, "is_file", return_value=True)
    def test_launch_must_report_main_activity(self, *_):
        for result in ("Status: ok\nActivity: android/.ResolverActivity", "Status: timeout"):
            with self.assertRaisesRegex(RuntimeError, "未确认"):
                installer.install(Mock(side_effect=["Success", result]))
        device = Mock(side_effect=["Performing Streamed Install\nSuccess",
                                   "Status: ok\nActivity: io.nyaink/.MainActivity\nComplete"])
        self.assertIn("已打开", installer.install(device))
        self.assertEqual(device.call_args_list[-1],
                         call("shell", "am", "start", "-W", "-n", "io.nyaink/.MainActivity"))
