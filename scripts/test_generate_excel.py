import json
import subprocess
import sys
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from openpyxl import load_workbook


class ExcelScriptTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.output = Path(directory.name) / "output" / "测试 工作簿.xlsx"

    def run_script(self, payload):
        return subprocess.run(
            [sys.executable, Path(__file__).with_name("generate_excel.py"), self.output],
            input=payload, encoding="utf-8", capture_output=True, timeout=15,
        )

    def test_multiple_sheets_and_literal_text(self):
        sheets = [
            {"sheetName": "对话", "headers": ["序号", "正文"],
             "rows": [["001", "第一行\n第二行"], ["002", "=1+1"], ["003", "#REF!"]]},
            {"sheetName": "任务", "headers": ["名称"], "rows": []},
        ]
        result = self.run_script(json.dumps({"sheets": sheets}, ensure_ascii=False))
        self.assertEqual(result.returncode, 0, result.stderr)
        workbook = load_workbook(self.output)
        self.addCleanup(workbook.close)
        self.assertEqual(workbook.sheetnames, ["对话", "任务"])
        for sheet, expected in zip(workbook, sheets):
            self.assertEqual([list(row) for row in sheet.values],
                             [expected["headers"], *expected["rows"]])
            self.assertEqual(sheet.freeze_panes, "A2")
            self.assertTrue(sheet["A1"].font.bold)
        self.assertEqual(workbook.active["B3"].data_type, "s")
        self.assertEqual(workbook.active["B4"].data_type, "s")
        self.assertEqual(workbook.active.auto_filter.ref, "A1:B4")

    def test_invalid_data_does_not_overwrite_existing_output(self):
        self.output.parent.mkdir()
        self.output.write_bytes(b"original")
        sheet = {"sheetName": "Test", "headers": ["A", "B"], "rows": []}
        for sheets in ([], ["工作表名称", "对话"], [dict(sheet, rows=[["1"]])],
                       [dict(sheet, sheetName="a/b")], [sheet, dict(sheet, sheetName="test")]):
            with self.subTest(sheets=sheets):
                result = self.run_script(json.dumps({"sheets": sheets}))
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("生成 Excel 失败", result.stderr)
                self.assertRegex(result.stderr, r"source=generate_excel\.py:\d+\.(generate_excel|write_sheet)")
                self.assertIn("errorType=ValueError", result.stderr)
                self.assertNotIn("a/b", result.stderr)
                self.assertEqual(self.output.read_bytes(), b"original")

    def test_malformed_json_creates_no_output(self):
        result = self.run_script('{"sheets":')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("errorType=JSONDecodeError", result.stderr)
        self.assertFalse(self.output.exists())


if __name__ == "__main__":
    unittest.main()
