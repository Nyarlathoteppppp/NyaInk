"""Offline MTP protocol tests. No USB connection or optional packages needed."""

from contextlib import redirect_stderr, redirect_stdout
from io import BytesIO, StringIO
from pathlib import Path
from struct import pack, unpack_from
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, call, patch
from zipfile import ZipFile

import nyaink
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

    def simulate(self, *, existing=False, readback=b"book", folder="讯飞阅读"):
        session = patch.object(reader, "tablet")
        cmd = session.start().return_value.__enter__.return_value
        self.addCleanup(session.stop)
        responses = [pack("<II", 1, 9), bytes(52) + text(folder)]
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

    @patch.object(Path, "read_bytes", return_value=b"docx")
    def test_docx_goes_to_office_and_original_is_read_back(self, _):
        cmd = self.simulate(readback=b"docx", folder="office文档")
        self.assertIn("office文档/NyaInk-提问.docx", reader.send(Path(reader.QUESTION)))
        self.assertEqual(cmd.call_args_list[-1], call(reader.GET_OBJECT, 21))

    @patch.object(reader, "tablet")
    def test_sleep_png_reopens_shared_root_by_name(self, session):
        cmd = session.return_value.__enter__.return_value
        cmd.side_effect = [
            bytes(4), pack("<III", reader.STORAGE, 0, 21), b"", b"png",
            pack("<II", 1, 35), bytes(52) + text(".sleep.png"), b"png",
        ]
        with TemporaryDirectory() as folder, patch.object(reader, "SLEEP_IMAGE", Path(folder) / "sleep.png"):
            reader.SLEEP_IMAGE.write_bytes(b"png")
            message = reader.stage_sleep()
            self.assertIn("回读核对", message)
            self.assertIn("可能清除旧签名", message)
        self.assertEqual(session.call_count, 2)
        upload = cmd.call_args_list[1]
        self.assertEqual(upload.args, (reader.SEND_INFO, reader.STORAGE, reader.ROOT))
        info = upload.kwargs["payload"]
        self.assertEqual(reader.OBJECT.unpack_from(info), (reader.STORAGE, 0x380B, 3, 0))
        self.assertEqual(info[52:], text(".sleep.png") + bytes(3))
        self.assertEqual(cmd.call_args_list[-1], call(reader.GET_OBJECT, 35))

    @patch.object(reader, "tablet")
    def test_sleep_must_be_visible_by_filename_after_transfer(self, session):
        cmd = session.return_value.__enter__.return_value
        cmd.side_effect = [bytes(4), pack("<III", reader.STORAGE, 0, 21), b"", b"png", bytes(4)]
        with TemporaryDirectory() as folder, patch.object(reader, "SLEEP_IMAGE", Path(folder) / "sleep.png"):
            reader.SLEEP_IMAGE.write_bytes(b"png")
            with self.assertRaisesRegex(OSError, "按原名回读"):
                reader.stage_sleep()

    @patch.object(reader, "tablet")
    def test_sleep_never_overwrites_existing_background(self, session):
        cmd = session.return_value.__enter__.return_value
        with TemporaryDirectory() as folder, patch.object(reader, "SLEEP_IMAGE", Path(folder) / "sleep.png"):
            reader.SLEEP_IMAGE.write_bytes(b"png")
            for previous in (b"png", b"personal"):
                cmd.side_effect = [pack("<II", 1, 7), bytes(52) + text(".sleep.png"), previous]
                if previous == b"png":
                    message = reader.stage_sleep()
                    self.assertIn("未重复发送", message)
                    self.assertIn("可能清除旧签名", message)
                else:
                    with self.assertRaises(FileExistsError):
                        reader.stage_sleep()
        self.assertFalse(any(c.args[0] in (reader.SEND_INFO, reader.SEND_OBJECT)
                             for c in cmd.call_args_list))


def document(paragraphs):
    data = BytesIO()
    with ZipFile(data, "w") as file:
        file.writestr("word/document.xml", """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                <w:body>""" + paragraphs + """</w:body>
            </w:document>""")
        file.writestr("word/footer1.xml", "不应导入操作说明")
    return data.getvalue()


class UsbTaskTests(unittest.TestCase):
    def setUp(self):
        home = TemporaryDirectory()
        self.addCleanup(home.cleanup)
        self.library = nyaink.Library(home.name)

    def test_untitled_export_skips_only_the_first_nonempty_centered_date(self):
        name = "2025年3月14日_分享_2025_03_14_12_00_00.docx"
        # The writing app puts an empty bookmark paragraph before the heading.
        heading = """
            <w:p><w:bookmarkStart w:id="0" w:name="_GoBack"/><w:bookmarkEnd w:id="0"/></w:p>
            <w:p><w:pPr><w:jc w:val="center"/></w:pPr>
                <w:r><w:rPr><w:b/></w:rPr><w:t>2025年3月14日</w:t></w:r></w:p>"""
        body = "<w:p><w:r><w:t>这一天是星期几？</w:t></w:r></w:p>"
        self.assertEqual(reader.question_text(document(heading + body), name), "这一天是星期几？")
        with self.assertRaisesRegex(ValueError, "正文中没有文字"):
            reader.question_text(document(heading), name)

    def test_dates_in_question_body_are_preserved(self):
        name = "2025年3月14日_分享_2025_03_14_12_00_00.docx"
        date = "2025年3月14日"
        centered = ('<w:p><w:pPr><w:jc w:val="center"/></w:pPr>'
                    f'<w:r><w:t>{date}</w:t></w:r></w:p>')
        for filename, body, expected in (
            (name, centered + centered, date),
            (name, centered.replace("center", "left"), date),
            (name, "<w:p><w:r><w:t>会议</w:t></w:r></w:p>" + centered, "会议\n" + date),
            (name.replace("14日", "15日"), centered, date),
            (reader.QUESTION, centered, date),
        ):
            with self.subTest(filename=filename, body=body):
                self.assertEqual(reader.question_text(document(body), filename), expected)

    @patch.object(reader, "tablet")
    def test_question_uses_dedicated_file_and_body_only(self, session):
        cmd = session.return_value.__enter__.return_value
        cmd.side_effect = [
            pack("<II", 1, 4), bytes(52) + text("office文档"),
            pack("<III", 2, 8, 9), bytes(52) + text("其他.docx"),
            bytes(52) + text(reader.QUESTION),
            document("""<w:p><w:r><w:t>一</w:t></w:r><w:r><w:t>起</w:t><w:br/>
                <w:t>看书</w:t></w:r></w:p><w:p><w:r><w:t>可以吗？</w:t></w:r></w:p>""")
        ]
        self.assertEqual(reader.read_question(), (reader.QUESTION, "一起\n看书\n可以吗？"))
        self.assertEqual(cmd.call_args_list[-1], call(reader.GET_OBJECT, 9))

    @patch.object(reader, "tablet")
    def test_list_docx_only_reads_office_metadata(self, session):
        cmd = session.return_value.__enter__.return_value
        cmd.side_effect = [
            pack("<II", 1, 4), bytes(52) + text(reader.OFFICE),
            pack("<IIII", 3, 8, 9, 10), bytes(52) + text("日记.docx"),
            bytes(52) + text("记录.pdf"), bytes(52) + text("周会 节选.DOCX"),
        ]
        with patch("sys.argv", ["nyaink_usb.py", "list-docx"]), redirect_stdout(StringIO()) as output:
            reader.main()
        self.assertEqual(output.getvalue(), "日记.docx\n周会 节选.DOCX\n")
        self.assertEqual(cmd.call_args_list[2], call(reader.GET_HANDLES, reader.STORAGE, 0, 4))
        self.assertTrue(all(c.args[0] in (reader.GET_HANDLES, reader.GET_INFO) for c in cmd.call_args_list))

    @patch.object(nyaink, "run_codex")
    @patch.object(reader, "tablet")
    @patch.object(reader, "entries")
    def test_choose_reopens_only_the_selected_docx_by_name(self, entries, session, codex):
        name = "阅读 笔记_分享_2025_03_14_12_00_00.docx"
        entries.side_effect = [
            [(reader.OFFICE, 4)], [("其他.docx", 7), ("书.pdf", 8), (name, 9)],
            [(reader.OFFICE, 5)], [(name, 12), ("其他.docx", 9)],
        ]
        cmd = session.return_value.__enter__.return_value
        cmd.return_value = document("<w:p><w:r><w:t>请解释圆周率</w:t></w:r></w:p>")

        def select(_):
            session.return_value.__exit__.assert_called_once()
            cmd.assert_not_called()
            return "2"

        with patch("sys.argv", ["nyaink_usb.py", "sync", "--choose", "--codex"]), \
                patch("builtins.input", side_effect=select), \
                patch.object(nyaink, "Library", return_value=self.library), \
                redirect_stdout(StringIO()) as output:
            reader.main()
        self.assertIn(f"2  {name!r}", output.getvalue())
        self.assertNotIn("书.pdf", output.getvalue())
        cmd.assert_called_once_with(reader.GET_OBJECT, 12)
        self.assertEqual(self.library.task("1")["title"], "请解释圆周率")
        codex.assert_called_once_with(self.library, "1")

    @patch.object(nyaink, "Library")
    @patch.object(reader, "tablet")
    @patch.object(reader, "docx_entries", return_value=[("笔记.docx", 8)])
    def test_choose_cancel_or_invalid_number_never_reads_a_document(self, _, session, library):
        with patch("sys.argv", ["nyaink_usb.py", "sync", "--choose"]), \
                redirect_stdout(StringIO()) as output:
            with patch("builtins.input", return_value=""):
                reader.main()
            self.assertIn("已取消", output.getvalue())
            for choice in ("0", "-1", "2", "abc"):
                with self.subTest(choice=choice), patch("builtins.input", return_value=choice):
                    with self.assertRaisesRegex(ValueError, "没有这个编号"):
                        reader.main()
        session.return_value.__enter__.return_value.assert_not_called()
        library.assert_not_called()

    @patch.object(reader, "tablet")
    def test_choose_and_docx_are_mutually_exclusive(self, session):
        with patch("sys.argv", ["nyaink_usb.py", "sync", "--choose", "--docx", "笔记.docx"]), \
                redirect_stderr(StringIO()), self.assertRaises(SystemExit) as exit_code:
            reader.main()
        self.assertEqual(exit_code.exception.code, 2)
        session.assert_not_called()

    @patch.object(nyaink, "run_codex")
    @patch.object(reader, "tablet")
    @patch.object(reader, "entries")
    def test_sync_tracks_actual_filename_for_identical_exports(self, entries, session, codex):
        cmd = session.return_value.__enter__.return_value
        first = "阅读 笔记_分享_2026_12_18_10_00_00.docx"
        second = "阅读 笔记_节选_2026_12_18_10_01_00.DOCX"
        entries.side_effect = [[(reader.OFFICE, 4)], [(first, 8), (second, 9)]] * 3
        cmd.return_value = document("<w:p><w:r><w:t>同一问题</w:t></w:r></w:p>")
        with patch.object(nyaink, "Library", return_value=self.library), redirect_stdout(StringIO()):
            for name in (second.lower(), first, second):
                with patch("sys.argv", ["nyaink_usb.py", "sync", "--docx", name]):
                    reader.main()
        self.assertEqual(cmd.call_args_list, [call(reader.GET_OBJECT, h) for h in (9, 8, 9)])
        codex.assert_not_called()
        self.assertEqual([task["title"] for task in self.library.tasks()], ["同一问题", "同一问题"])
        with self.library.connect() as db:
            sources = dict(db.execute("SELECT source, task_id FROM imports"))
        self.assertEqual(sources, {f"office文档/{second}": 1, f"office文档/{first}": 2})

    @patch.object(reader, "tablet")
    def test_unknown_or_non_docx_selection_does_not_read_another_document(self, session):
        cmd = session.return_value.__enter__.return_value
        for name in ("", "不存在.docx", "记录.pdf"):
            cmd.side_effect = [
                pack("<II", 1, 4), bytes(52) + text(reader.OFFICE),
                pack("<III", 2, 8, 9), bytes(52) + text(reader.QUESTION), bytes(52) + text("记录.pdf"),
            ]
            with self.assertRaisesRegex(FileNotFoundError, "list-docx"):
                reader.sync(self.library, docx=name)
        self.assertNotIn(reader.GET_OBJECT, [c.args[0] for c in cmd.call_args_list])
        self.assertFalse(self.library.tasks())

    def test_empty_or_invalid_question(self):
        for contents in (b"not a zip", document("<w:p/>"), document("<w:p>"),
                         document("<w:p><w:r><w:t>　 </w:t></w:r></w:p>")):
            with self.assertRaises(ValueError):
                reader.question_text(contents)
        with self.assertRaisesRegex(ValueError, "无法读取 研讨会.docx"):
            reader.question_text(b"invalid", "研讨会.docx")

    @patch.object(reader, "read_question", return_value=(reader.QUESTION, "提问"))
    @patch.object(reader, "_upload")
    @patch.object(nyaink, "run_codex")
    def test_repeat_sync_reuses_task_and_returns_only_its_own_answer(self, codex, upload, read):
        self.library.create("提问")
        self.assertIn("queued", reader.sync(self.library))
        self.assertIn("queued", reader.sync(self.library))
        codex.assert_not_called()
        upload.assert_not_called()
        self.assertEqual(len(self.library.tasks()), 2)
        self.library.update("2", "done", "答复")
        reader.sync(self.library, codex=True)
        codex.assert_not_called()
        upload.assert_called_once_with("讯飞阅读", "NyaInk-回复-2.txt",
                                       "提问\n\n答复\n".encode("utf-8-sig"), revisions=True)
        read.return_value = reader.QUESTION, "下一题"
        self.assertIn("queued", reader.sync(self.library, codex=True))
        codex.assert_called_once_with(self.library, "3")
        upload.assert_called_once()

    @patch.object(reader, "read_question", return_value=(reader.QUESTION, "问题"))
    @patch.object(reader, "tablet")
    def test_revised_reply_keeps_previous_editions_and_skips_unchanged(self, session, read):
        cmd = session.return_value.__enter__.return_value
        files = {"NyaInk-回复-10.txt": b"different task"}
        reader.sync(self.library)

        def transfer(answer, expected, *, new):
            self.library.update("1", "done", answer)
            data = f"问题\n\n{answer}\n".encode("utf-8-sig")
            names = list(reversed(files))
            replies = [pack("<II", 1, 9), bytes(52) + text(reader.READER),
                       pack(f"<{len(names)+1}I", len(names), *range(20, 20 + len(names)))]
            replies += [bytes(52) + text(n) for n in names]
            if len(names) > 1:
                replies.append(files[names[0]])
            if new:
                replies.extend([pack("<III", reader.STORAGE, 9, 88), b"", data])
            cmd.reset_mock()
            cmd.side_effect = replies
            self.assertIn(expected, reader.sync(self.library))
            writes = [c for c in cmd.call_args_list if c.args[0] in (reader.SEND_INFO, reader.SEND_OBJECT)]
            if new:
                self.assertNotIn(expected, files)
                self.assertEqual(writes[0].kwargs["payload"][52:], text(expected) + bytes(3))
                self.assertEqual(writes[1], call(reader.SEND_OBJECT, payload=data))
                self.assertEqual(cmd.call_args_list[-1], call(reader.GET_OBJECT, 88))
                files[expected] = data
            else:
                self.assertFalse(writes)

        transfer("原文", "NyaInk-回复-1.txt", new=True)
        transfer("修订", "NyaInk-回复-1-v2.txt", new=True)
        transfer("修订", "NyaInk-回复-1-v2.txt", new=False)
        transfer("原文", "NyaInk-回复-1-v3.txt", new=True)

    @patch.object(reader, "entries")
    def test_reply_revision_uses_number_even_after_deletion(self, entries):
        entries.return_value = [("NyaInk-回复-1-v10.txt", 42), ("NyaInk-回复-1-v9.txt", 43)]
        cmd = Mock(return_value=b"old")
        self.assertEqual(reader._reply_target(cmd, 9, "NyaInk-回复-1.txt", b"changed"),
                         ("NyaInk-回复-1-v11.txt", False))
        cmd.assert_called_once_with(reader.GET_OBJECT, 42)

    @patch.object(reader, "read_question", return_value=(reader.QUESTION, "再试一次"))
    @patch.object(reader, "_upload")
    @patch("nyaink.subprocess.run")
    @patch("sys.stdin.isatty", return_value=True)
    def test_failed_task_retry_requires_confirmation(self, tty, launch, upload, read):
        reader.sync(self.library)
        self.library.update("1", "failed", "上次未完成")
        with redirect_stdout(StringIO()), patch("builtins.input", return_value="no"):
            reader.sync(self.library, codex=True)
        launch.assert_not_called()
        upload.assert_not_called()
        self.assertEqual(self.library.task("1")["status"], "failed")

        def answer(argv, **kwargs):
            self.assertEqual(self.library.task("1")["status"], "running")
            Path(argv[argv.index("--output-last-message") + 1]).write_text("完成", encoding="utf-8")

        launch.side_effect = answer
        with redirect_stdout(StringIO()), patch("builtins.input", return_value="yes"):
            reader.sync(self.library, codex=True)
        self.assertEqual(self.library.task("1")["status"], "done")
        self.assertEqual(upload.call_args.args[1], "NyaInk-回复-1.txt")

    def test_stale_confirmation_cannot_claim_a_finished_task(self):
        task_id = self.library.create("待回答")
        self.library.update(task_id, "done", "手动回填")
        with self.assertRaises(ValueError):
            self.library.update(task_id, "running", "", from_status="queued")
        self.assertEqual(self.library.task(task_id)["result"], "手动回填")
