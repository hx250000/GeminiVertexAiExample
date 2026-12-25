package org.example.vertexaiexample.dto.response.data;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import javax.annotation.Nullable;
import java.util.List;

public record DocumentBlock(

        @JsonPropertyDescription("内容块类型")
        DocumentBlockType type,

        @JsonPropertyDescription("标题级别，取值为1、2、3")
        @Nullable Integer level,

        @JsonPropertyDescription("标题或段落正文")
        @Nullable String text,

        @JsonPropertyDescription("列表内容")
        @Nullable List<String> items,

        @JsonPropertyDescription("表格列标题")
        @Nullable List<String> headers,

        @JsonPropertyDescription("表格数据，每个子数组代表一行")
        @Nullable List<List<String>> rows

) {
}