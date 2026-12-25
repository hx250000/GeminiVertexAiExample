package org.example.vertexaiexample.dto.response;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

public record AiResponse(
        @JsonPropertyDescription("给用户的回复。生成文本文件时简短说明，完整正文写入 files 中对应的 data.content。")
        String answer,
        @JsonPropertyDescription("用户要求生成或导出文件时设为 true 并填写 files。")
        boolean needGenerateFile,
        @JsonPropertyDescription("待生成的文件列表。")
        List<AiFileResponse> files
) {
}
