package org.example.vertexaiexample.dto.response;

import java.time.Instant;
import java.util.List;

public record ChatResponse(
        String answer,
        Boolean hasFile,
        List<FileGenerateResponse> files,
        Instant repliedAt
) {
    public static ChatResponse from(
            AiResponse response,
            List<FileGenerateResponse> files,
            Instant repliedAt)
    {
        return new ChatResponse(
                response.answer(),
                !files.isEmpty(),
                List.copyOf(files),
                repliedAt
        );
    }
}
