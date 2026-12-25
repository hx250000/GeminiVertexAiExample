package org.example.vertexaiexample.dto.response.data;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.springframework.util.Assert;

public record TextData(

        @JsonPropertyDescription(
                "文本文件的完整正文内容。"
                        + "TXT 使用纯文本格式。"
                        + "MD 使用标准 Markdown 语法。"
                        + "JSON 使用合法的 JSON 格式，禁止注释和尾随逗号。"
                        + "HTML 使用完整的 HTML5 文档，声明 UTF-8 编码。"
                        + "XML 使用合法的 XML 格式，包含唯一根元素，声明 UTF-8 编码。"
                        + "保留必要的换行、缩进和段落。"
                        + "不要在整个正文外层添加代码块标记。"
                        + "不要包含与正文无关的解释。"
        )
        String content

) implements FileData {

    public TextData {
        Assert.hasText(content, "文档内容不能为空");
    }

}