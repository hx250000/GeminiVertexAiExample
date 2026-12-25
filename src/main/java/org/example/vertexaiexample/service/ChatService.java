package org.example.vertexaiexample.service;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.BusinessException;
import org.example.vertexaiexample.common.ExceptionLog;
import org.example.vertexaiexample.dto.request.ChatRequest;
import org.example.vertexaiexample.dto.response.AiResponse;
import org.example.vertexaiexample.dto.response.ChatResponse;
import org.example.vertexaiexample.dto.response.FileGenerateResponse;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.google.genai.metadata.GoogleGenAiUsage;
import org.springframework.ai.support.UsageCalculator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;

@Slf4j
@Service
public class ChatService {

    private final AiService aiService;
    private final FileService fileService;

    public ChatService(AiService aiService, FileService fileService) {
        this.aiService = aiService;
        this.fileService = fileService;
    }

    public ChatResponse chat(ChatRequest request) throws IOException, InterruptedException {
        long startedAtNanos = System.nanoTime();
        Instant receivedAt = Instant.now();
        UUID requestId = UUID.randomUUID();
        log.info("Chat request received: requestId={} receivedAt={}", requestId, receivedAt);

        if (request.prompt() == null || request.prompt().isBlank()) {
            log.warn("Chat request rejected: requestId={} reason=blank_prompt durationMs={}",
                    requestId, elapsedMillis(startedAtNanos));
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "prompt must not be blank");
        }

        AiResponse aiResponse;
        Usage usage;

        try {
            var result = aiService.call(request);
            // 获取结构化业务数据
            aiResponse = result.entity();
            // 获取模型原始响应
            var response = result.response();
            // 获取 Token 用量
            usage = aiResponse == null || response == null
                    ? null
                    : response.getMetadata().getUsage();
        } catch (JacksonException ex) {
            log.error("chat 模型返回的数据不符合预期结构 requestId={} durationMs={} errorType={} source={} path={}",
                    requestId, elapsedMillis(startedAtNanos), ex.getClass().getSimpleName(),
                    ExceptionLog.source(ex), ExceptionLog.jsonPath(ex));
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型返回的数据不符合预期结构", ex);
        } catch (RuntimeException ex) {
            log.warn("chat 对话请求失败 requestId={} durationMs={} errorType={} source={}",
                    requestId, elapsedMillis(startedAtNanos), ex.getClass().getSimpleName(), ExceptionLog.source(ex));
            throw ex;
        }
        if (aiResponse == null) {
            log.error("chat 模型未返回有效内容 requestId={} durationMs={}", requestId, elapsedMillis(startedAtNanos));
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型未返回有效内容");
        }

        // 在生成文件前记录对话用量，后续生成失败也能查到这次调用。
        boolean hasUsage = !UsageCalculator.isEmpty(usage);
        Integer thinkingTokens = usage instanceof GoogleGenAiUsage gemini
                ? gemini.getThoughtsTokenCount() : null;
        log.info("Chat model usage: requestId={} inputTokens={} outputTokens={} thinkingTokens={} totalTokens={}",
                requestId, hasUsage ? usage.getPromptTokens() : null, hasUsage ? usage.getCompletionTokens() : null,
                thinkingTokens, hasUsage ? usage.getTotalTokens() : null);

        List<FileGenerateResponse> files = List.of();
        if (aiResponse.needGenerateFile()) {
            files = fileService.generateFile(requestId, aiResponse.files(), request.files());
        }

        Instant repliedAt = Instant.now();
        log.info("Chat request completed: requestId={} receivedAt={} repliedAt={} durationMs={}",
                requestId, receivedAt, repliedAt, elapsedMillis(startedAtNanos));
        return ChatResponse.from(aiResponse, files, repliedAt);
    }

    private static long elapsedMillis(long startedAtNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos);
    }

}
