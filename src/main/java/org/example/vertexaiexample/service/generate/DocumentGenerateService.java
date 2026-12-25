package org.example.vertexaiexample.service.generate;

import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.BusinessException;
import org.example.vertexaiexample.common.FileType;
import org.example.vertexaiexample.dto.response.data.DocumentData;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class DocumentGenerateService {
    private static final int TIMEOUT_SECONDS = 60;
    private static final int INVALID_DOCUMENT = 3;
    private static final Path LOCAL_PYTHON = Path.of(".venv", "bin", "python3");
    private final JsonMapper jsonMapper;

    public DocumentGenerateService(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public void generate(FileType fileType, DocumentData data, Path outputPath) throws IOException, InterruptedException {
        if (data == null) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型未提供文档数据");
        }
        String python = Files.isExecutable(LOCAL_PYTHON) ? LOCAL_PYTHON.toString() : "python3";
        String script = switch (fileType) {
            case DOCX -> "scripts/generate_word.py";
            case PDF -> "scripts/generate_pdf.py";
            default -> throw new BusinessException("不支持的文件类型");
        };
        Process process = new ProcessBuilder(python, script, outputPath.toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        try {
            // 只传递当前文件的 DocumentData。关闭标准输入后脚本才能读到 JSON 结束位置。
            try (var stdin = process.getOutputStream()) {
                jsonMapper.writeValue(stdin, data);
            }
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                log.error("{} 文件生成超时 file={} pid={} timeoutSeconds={}",
                        fileType.name(), outputPath.getFileName(), process.pid(), TIMEOUT_SECONDS);
                throw new BusinessException(HttpStatus.GATEWAY_TIMEOUT, String.format("%s 文件生成超时", fileType.name()));
            }
            int exitCode = process.exitValue();
            if (exitCode != 0) {
                log.error("{} 文件生成失败 file={} pid={} exitCode={}",
                        fileType.name(), outputPath.getFileName(), process.pid(), exitCode);
                if (exitCode == INVALID_DOCUMENT) {
                    throw new BusinessException(HttpStatus.BAD_GATEWAY, String.format("模型返回的 %s 文档数据无效", fileType.name()));
                }
                throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, String.format("%s 文件生成失败", fileType.name()));
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly().waitFor();
            }
        }
    }
}
