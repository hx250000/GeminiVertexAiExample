package org.example.vertexaiexample.dto.response.data;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

public record DocumentData(

        @JsonPropertyDescription("文档主标题")
        String title,

        @JsonPropertyDescription("按照文档内容顺序排列的内容块")
        List<DocumentBlock> blocks

) implements FileData {
}