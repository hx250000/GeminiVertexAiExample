package org.example.vertexaiexample.dto.response;

import org.example.vertexaiexample.common.FileType;

public record FileGenerateResponse(
        String fileName,
        FileType fileType,
        String fileUrl,
        Long fileSize
) {
}
