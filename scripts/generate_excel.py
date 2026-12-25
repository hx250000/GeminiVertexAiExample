#!/usr/bin/env python3
"""python3 scripts/generate_excel.py output.xlsx < excel_data.json

标准输入为 UTF-8 编码的 ExcelData（单个 XLSX 文件的 files[i].data）。
成功时退出码为 0，失败时向 stderr 写入原因并返回非零退出码。
"""

import argparse
import json
import logging
import re
import sys
import traceback
from itertools import chain
from math import ceil
from pathlib import Path
from tempfile import NamedTemporaryFile
from unicodedata import east_asian_width

from openpyxl import Workbook
from openpyxl.styles import Alignment, Border, Font, PatternFill, Side
from openpyxl.utils import get_column_letter


HEADER_FONT = Font(name="Microsoft YaHei", size=11, bold=True, color="FFFFFF")
BODY_FONT = Font(name="Microsoft YaHei", size=10, color="203449")
HEADER_FILL = PatternFill("solid", fgColor="154966")
STRIPE_FILL = PatternFill("solid", fgColor="F0F6FA")
EDGE = Side(style="thin", color="D9E5ED")
BORDER = Border(left=EDGE, right=EDGE, top=EDGE, bottom=EDGE)
CENTER = Alignment(horizontal="center", vertical="center", wrap_text=True)
LEFT = Alignment(horizontal="left", vertical="center", wrap_text=True, indent=1)
INVALID_TEXT = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\ufffe\uffff]")


def display_width(line):
    """按中英文字符的显示宽度估算列宽。"""
    return sum(2 if east_asian_width(ch) in "WF" else 1 for ch in line.expandtabs(4))


def write_sheet(workbook, sheet, index):
    if not isinstance(sheet, dict):
        raise ValueError(f"第 {index} 个工作表必须是对象")
    name = sheet.get("sheetName")
    headers = sheet.get("headers")
    rows = sheet.get("rows")
    if (not isinstance(name, str) or not name.strip() or len(name) > 31
            or re.search(r"[\\/*?:\[\]\x00-\x1f]", name)
            or name.startswith("'") or name.endswith("'")):
        raise ValueError(f"第 {index} 个工作表名称无效")
    if any(name.casefold() == title.casefold() for title in workbook.sheetnames):
        raise ValueError(f"第 {index} 个工作表名称重复")
    if not isinstance(headers, list) or not 1 <= len(headers) <= 16384:
        raise ValueError(f"第 {index} 个工作表需要 1 到 16384 列表头")
    if not isinstance(rows, list) or len(rows) > 1048575:
        raise ValueError(f"第 {index} 个工作表的 rows 必须为数组且不能超过 1048575 行")

    ws = workbook.create_sheet(name)
    ws.freeze_panes = "A2"
    ws.sheet_view.showGridLines = False
    widths = [10] * len(headers)
    for r, row in enumerate(chain([headers], rows), start=1):
        if not isinstance(row, list) or len(row) != len(headers):
            raise ValueError(f"工作表 {index} 第 {r} 行的列数与表头不一致")
        for c, text in enumerate(row, start=1):
            if not isinstance(text, str) or len(text) > 32767 or INVALID_TEXT.search(text):
                raise ValueError(f"工作表 {index} 第 {r} 行第 {c} 列需要有效文本，最多 32767 字符")
            cell = ws.cell(r, c, text)
            # 模型返回的公式样式文本、错误码与前导零都按原文保存。
            cell.data_type = "s"
            cell.font = HEADER_FONT if r == 1 else BODY_FONT
            cell.border = BORDER
            if r == 1:
                cell.fill = HEADER_FILL
            elif r % 2 == 1:
                cell.fill = STRIPE_FILL
            longest = max(map(display_width, text.splitlines()), default=0)
            widths[c - 1] = max(widths[c - 1], min(72, longest + (6 if r == 1 else 4)))

    for c, width in enumerate(widths, start=1):
        ws.column_dimensions[get_column_letter(c)].width = width
    for r, cells in enumerate(ws.iter_rows(), start=1):
        lines = 1
        for cell, width in zip(cells, widths):
            cell.alignment = CENTER if r == 1 or width <= 16 else LEFT
            capacity = width - (6 if r == 1 else 4)
            count = sum(max(1, ceil(display_width(line) / capacity))
                        for line in cell.value.split("\n"))
            lines = max(lines, count)
        ws.row_dimensions[r].height = min(409, 18 * lines + (12 if r == 1 else 8))
    ws.auto_filter.ref = ws.dimensions


def generate_excel(data, output_path):
    path = Path(output_path)
    if path.suffix.lower() != ".xlsx":
        raise ValueError("输出文件名必须以 .xlsx 结尾")
    sheets = data.get("sheets") if isinstance(data, dict) else None
    if not isinstance(sheets, list) or not sheets:
        raise ValueError("ExcelData.sheets 必须是非空数组")

    workbook = Workbook()
    workbook.remove(workbook.active)
    for index, sheet in enumerate(sheets, start=1):
        write_sheet(workbook, sheet, index)

    # 在目标目录内完成写入再替换，避免调用方读到不完整的文件。
    path.parent.mkdir(parents=True, exist_ok=True)
    with NamedTemporaryFile(dir=path.parent, suffix=".xlsx", delete=False) as tmp:
        temporary = Path(tmp.name)
    try:
        workbook.save(temporary)
        temporary.replace(path)
    finally:
        temporary.unlink(missing_ok=True)


def main():
    logging.basicConfig(format="%(levelname)s %(message)s")
    parser = argparse.ArgumentParser(description="从标准输入读取 ExcelData JSON 并生成 Excel 工作簿")
    parser.add_argument("output_path", type=Path, help="输出 .xlsx 文件路径")
    args = parser.parse_args()
    try:
        generate_excel(json.load(sys.stdin.buffer), args.output_path)
    except (ValueError, OSError) as exc:
        origin = traceback.extract_tb(exc.__traceback__, limit=-1)[0]
        logging.error("生成 Excel 失败 file=%r source=%s:%d.%s errorType=%s reason=%r",
                      args.output_path.name, Path(origin.filename).name, origin.lineno, origin.name,
                      type(exc).__name__, str(exc))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
