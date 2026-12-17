"""Offline MTP protocol tests. No USB connection or optional packages needed."""

from pathlib import Path
from struct import pack, unpack_from
import unittest
from unittest.mock import Mock, call, patch

import nyaink_usb as reader


def text(value):
    encoded = value.encode("utf-16le") + bytes(2)
    return bytes([len(encoded) // 2]) + encoded


class UsbTests(unittest.TestCase):
    def test_status_shows_only_public_fields(self):
        info = bytes(8) + text("mtp") + bytes(2) + (pack("<IH", 1, 42) * 5)
        info += text("alps") + text("iFlytek AiNote T1") + text("1.0") + text("secret")
        cmd = Mock(side_effect=[info, bytes([99]), bytes(6) + pack("<QQ", 32 << 30, 17 << 30)])
        self.assertEqual(reader.status(cmd), "iFlytek AiNote T1 · 电量 99% · 可用 17.00 GiB / 32.00 GiB")

    def test_bulk_read_reassembles_data_and_checks_final_response(self):
        source = Mock()
        source.read.side_effect = [pack("<IHHI", 16, 2, reader.GET_OBJECT, 2) + b"ab",
                                   b"cd", b"", pack("<IHHI", 12, 3, 0x2001, 2)]
        sink = Mock()
        self.assertEqual(reader.transaction(source, sink, 2, reader.GET_OBJECT, 21), b"abcd")
        sink.write.assert_called_once_with(pack("<IHHII", 16, 1, reader.GET_OBJECT, 2, 21), 3500)
        source.read.side_effect = [pack("<IHHI", 12, 3, 0x200F, 3)]
        with self.assertRaisesRegex(OSError, "0x200f"):
            reader.transaction(source, sink, 3, reader.GET_OBJECT, 21)

    def simulate(self, *, existing=False, readback=b"book"):
        session = patch.object(reader, "tablet")
        cmd = session.start().return_value.__enter__.return_value
        self.addCleanup(session.stop)
        responses = [pack("<II", 1, 9), bytes(52) + text("讯飞阅读")]
        if existing:
            responses += [pack("<II", 1, 21), bytes(52) + text("墨水屏.pdf")]
        else:
            responses += [bytes(4), pack("<III", 0x10001, 9, 21), b""]
        cmd.side_effect = responses + [readback]
        return cmd

    @patch.object(Path, "read_bytes", return_value=b"book")
    def test_upload_to_reader_root_and_verify(self, _):
        cmd = self.simulate()
        reader.send(Path("墨水屏.pdf"))
        self.assertEqual(cmd.call_args_list[2], call(reader.GET_HANDLES, 0x10001, 0, 9))
        upload = cmd.call_args_list[3]
        self.assertEqual(upload.args, (reader.SEND_INFO, 0x10001, 9))
        info = upload.kwargs["payload"]
        self.assertEqual(unpack_from("<I", info, 38), (9,))
        self.assertEqual(info[52:], text("墨水屏.pdf") + bytes(3))
        self.assertEqual(cmd.call_args_list[-2:], [call(reader.SEND_OBJECT, payload=b"book"),
                                                   call(reader.GET_OBJECT, 21)])

    @patch.object(Path, "read_bytes", return_value=b"book")
    def test_existing_files_are_never_written(self, _):
        for content in (b"book", b"else"):
            cmd = self.simulate(existing=True, readback=content)
            if content == b"book":
                self.assertIn("未重复发送", reader.send(Path("墨水屏.PDF")))
            else:
                with self.assertRaises(FileExistsError):
                    reader.send(Path("墨水屏.PDF"))
            self.assertFalse(any(c.args[0] in (reader.SEND_INFO, reader.SEND_OBJECT)
                                 for c in cmd.call_args_list))

    @patch.object(Path, "read_bytes", return_value=b"book")
    def test_readback_mismatch_is_an_error(self, _):
        self.simulate(readback=b"else")
        with self.assertRaisesRegex(OSError, "回读"):
            reader.send(Path("示例.epub"))

    @patch.object(reader, "tablet")
    def test_reject_unreadable_extension_before_connecting(self, session):
        with self.assertRaises(ValueError):
            reader.send(Path("sample.apk"))
        session.assert_not_called()
