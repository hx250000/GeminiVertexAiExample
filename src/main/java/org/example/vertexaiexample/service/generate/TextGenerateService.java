package org.example.vertexaiexample.service.generate;

import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.BusinessException;
import org.example.vertexaiexample.common.FileType;
import org.example.vertexaiexample.dto.response.data.TextData;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

@Slf4j
@Service
public class TextGenerateService {

    private static final ObjectReader JSON_READER = JsonMapper.shared().reader()
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    public void generate(FileType fileType, TextData data, Path path)
            throws IOException {
        if (fileType == FileType.JSON) {
            try {
                JSON_READER.readTree(data.content());
            } catch (JacksonException ex) {
                log.warn("模型返回的 JSON 格式无效 file={} errorType={}",
                        path.getFileName(), ex.getClass().getSimpleName());
                throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型返回的 JSON 格式无效", ex);
            }
        }

        Files.writeString(
                path,
                data.content(),
                StandardCharsets.UTF_8
        );
    }
}
