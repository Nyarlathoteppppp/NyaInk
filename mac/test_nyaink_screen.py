"""Exercise the one-shot USB viewer without a physical tablet."""

import socket
from unittest import TestCase
from unittest.mock import Mock, call, patch

import nyaink_screen as screen


FRAME = b"\xff\xd8picture\xff\xd9"


class ScreenTests(TestCase):
    def test_fragmented_jpeg_and_two_frames_in_one_read(self):
        for boundary in range(1, len(FRAME) + 1):
            stream = Mock()
            stream.recv.side_effect = [FRAME[:boundary], FRAME[boundary:] + FRAME]
            self.assertEqual(screen.read_frame(stream), FRAME)

    def test_no_partial_frame_on_disconnect_or_refusal(self):
        for data in (FRAME[:-1], b"error: not support command", b""):
            stream = Mock()
            stream.recv.side_effect = [data, b""]
            with self.assertRaises(OSError):
                screen.read_frame(stream)

    def test_stock_cast_and_cleanup_over_loopback(self):
        def usb(*args):
            nonlocal port
            if args[0] == "shell":
                intent = args[-1]
                if intent.endswith("START_CAST"):
                    with socket.create_connection(("127.0.0.1", port)) as stream:
                        stream.sendall(FRAME)
                raise RuntimeError(f"Starting service: Intent {{ act={intent} cmp={screen.SERVICE} }}\n"
                                   "/system/bin/proxy[40]: \n: not found")
            if args[1] == "--no-rebind":
                port = int(args[-1].split(":")[1])

        port = None
        device = Mock(side_effect=usb)
        self.assertEqual(screen.capture(device), FRAME)
        self.assertTrue(device.call_args_list[-2].args[-1].endswith("STOP_CAST"))
        self.assertEqual(device.call_args, call("reverse", "--remove", screen.USB_PORT))

    def test_existing_reverse_is_left_alone(self):
        device = Mock(side_effect=RuntimeError("cannot rebind"))
        with self.assertRaisesRegex(RuntimeError, "cannot rebind"):
            screen.capture(device)
        self.assertEqual(device.call_count, 1)

    def test_other_start_errors_are_reported(self):
        device = Mock(side_effect=["", RuntimeError("not support command"), ""])
        with self.assertRaisesRegex(RuntimeError, "not support command"):
            screen.capture(device)
        self.assertEqual(device.call_args, call("reverse", "--remove", screen.USB_PORT))

    def test_firmware_warning_does_not_hide_a_service_error(self):
        for action in ("START", "STOP"):
            intent = f"com.iflytek.EinkCast.ADB.Remote.{action}_CAST"
            message = (f"Starting service: Intent {{ act={intent} cmp={screen.SERVICE} }}\n"
                       "Error: Not allowed to start service\n/system/bin/proxy[40]: \n: not found")
            with self.assertRaisesRegex(RuntimeError, "Not allowed"):
                screen.cast(Mock(side_effect=RuntimeError(message)), action)

    @patch.object(socket.socket, "accept", side_effect=socket.timeout())
    def test_timeout_stops_projection_and_releases_reverse(self, accept):
        device = Mock()
        with self.assertRaises(socket.timeout):
            screen.capture(device)
        self.assertTrue(device.call_args_list[-2].args[-1].endswith("STOP_CAST"))
        self.assertEqual(device.call_args, call("reverse", "--remove", screen.USB_PORT))
