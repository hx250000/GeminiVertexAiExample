package org.example.vertexaiexample.dto.response.data;

/** 仅在后端传递图片内容，不参与对话模型的结构化输出。 */
public record ImageData(byte[] bytes, String mimeType) {
}
