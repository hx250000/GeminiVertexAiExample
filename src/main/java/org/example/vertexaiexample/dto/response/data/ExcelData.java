package org.example.vertexaiexample.dto.response.data;

import java.util.List;

import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.ExceptionLog;
import org.springframework.util.Assert;

@Slf4j
public record ExcelData(List<ExcelSheet> sheets) implements FileData {
    public ExcelData {
        Assert.notEmpty(sheets, ExceptionLog.validation(log, "Excel 至少需要一个工作表"));
        Assert.noNullElements(sheets, ExceptionLog.validation(log, "工作表不能为空"));
    }
}
