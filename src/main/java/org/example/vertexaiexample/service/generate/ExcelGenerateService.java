package org.example.vertexaiexample.service.generate;

import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.BusinessException;
import org.example.vertexaiexample.dto.response.data.ExcelData;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class ExcelGenerateService {

    private static final int TIMEOUT_SECONDS = 60;
    private final JsonMapper jsonMapper;

    public ExcelGenerateService(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public void generate(ExcelData data, Path outputPath) throws IOException, InterruptedException {
        if (data == null) {
            log.error("generate 模型未提供 Excel 数据 file={}", outputPath == null ? null : outputPath.getFileName());
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型未提供 Excel 数据");
        }
        Process process = new ProcessBuilder("python3", "scripts/generate_excel.py", outputPath.toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        try {
            // 脚本读取完整的 JSON 后才开始生成工作簿，等待退出前必须关闭 stdin。
            log.debug("启动 Excel 生成脚本 file={} pid={}", outputPath.getFileName(), process.pid());
            try (var stdin = process.getOutputStream()) {
                jsonMapper.writeValue(stdin, data);
            }
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                log.error("generate Excel 文件生成超时 file={} pid={} timeoutSeconds={}",
                        outputPath.getFileName(), process.pid(), TIMEOUT_SECONDS);
                throw new BusinessException(HttpStatus.GATEWAY_TIMEOUT, "Excel 文件生成超时");
            }
            if (process.exitValue() != 0) {
                log.error("generate Excel 文件生成失败 file={} pid={} exitCode={}",
                        outputPath.getFileName(), process.pid(), process.exitValue());
                throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "Excel 文件生成失败");
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly().waitFor();
            }
        }
    }
}
