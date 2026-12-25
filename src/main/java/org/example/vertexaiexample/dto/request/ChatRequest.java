package org.example.vertexaiexample.dto.request;

import java.util.List;
import java.util.Objects;

import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

public record ChatRequest(
        String prompt,
        List<MultipartFile> files
) {
    public ChatRequest {
        // 未选择文件时，表单可能仍会提交一个无文件名、无内容的占位项。
        files = files == null ? List.of() : files.stream()
                .filter(Objects::nonNull)
                .filter(file -> !file.isEmpty() || StringUtils.hasText(file.getOriginalFilename()))
                .toList();
    }

    public ChatRequest(String prompt) {
        this(prompt, List.of());
    }
}
