package org.example.vertexaiexample.dto.response.data;

import java.util.List;

import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.ExceptionLog;
import org.springframework.util.Assert;

@Slf4j
public record ExcelSheet(
        String sheetName,
        List<String> headers,
        List<List<String>> rows
) {
    public ExcelSheet {
        Assert.hasText(sheetName, ExceptionLog.validation(log, "工作表名称不能为空"));
        Assert.notEmpty(headers, ExceptionLog.validation(log, "表头不能为空"));
        Assert.notNull(rows, ExceptionLog.validation(log, "工作表缺少 rows"));
        int rowNumber = 2; // 第一行是表头
        for (List<String> row : rows) {
            if (row == null || row.size() != headers.size()) {
                log.warn("数据行列数必须与表头一致 row={} expectedColumns={} actualColumns={}",
                        rowNumber, headers.size(), row == null ? null : row.size());
                throw new IllegalArgumentException("数据行列数必须与表头一致");
            }
            rowNumber++;
        }
    }
}
