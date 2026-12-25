package org.example.vertexaiexample.dto.response;

import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.FileType;
import org.example.vertexaiexample.dto.response.data.*;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

@JsonDeserialize(using = AiFileResponse.Deserializer.class)
public record AiFileResponse(
        FileType fileType,
        String fileName,
        FileData data
) {
    @Slf4j
    public static final class Deserializer extends ValueDeserializer<AiFileResponse> {
        @Override
        public AiFileResponse deserialize(JsonParser parser, DeserializationContext context) {
            var file = context.readTree(parser);
            FileType type = readField(context, file.get("fileType"), "fileType", FileType.class);
            if (type == null) {
                log.warn("deserialize 模型文件缺少文件类型 fileType");
                return context.reportInputMismatch(AiFileResponse.class, "缺少文件类型 fileType");
            }
            String name = readField(context, file.get("fileName"), "fileName", String.class);
            var payload = file.get("data");
            if (payload == null || !payload.isObject()) {
                log.warn("deserialize 模型文件缺少有效的 data fileType={}", type);
                return context.reportInputMismatch(AiFileResponse.class, "%s 缺少有效的 data", type);
            }
            FileData data = switch (type) {
                case XLSX -> readField(context, payload, "data", ExcelData.class);
                case PNG -> readField(context, payload, "data", ImageGenerateParams.class);
                case TXT, MD, JSON, HTML, XML -> readField(context, payload, "data", TextData.class);
                case PDF, DOCX -> readField(context, payload, "data", DocumentData.class);
                default -> {
                    log.warn("deserialize 不支持的文件类型 fileType={}", type);
                    yield context.reportInputMismatch(AiFileResponse.class, "不支持的文件类型 %s", type);
                }
            };
            return new AiFileResponse(type, name, data);
        }

        private <T> T readField(DeserializationContext context, JsonNode value, String field, Class<T> type) {
            try {
                return context.readTreeAsValue(value, type);
            } catch (JacksonException ex) {
                // 子树单独反序列化时 Jackson 不知道它在外层对象中的字段名。
                log.debug("deserialize 模型文件字段解析失败 field={} expectedType={} errorType={}",
                        field, type.getSimpleName(), ex.getClass().getSimpleName());
                throw ex.prependPath(AiFileResponse.class, field);
            }
        }
    }
}
