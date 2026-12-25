package org.example.vertexaiexample.service;

import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.BusinessException;
import org.example.vertexaiexample.dto.request.ChatRequest;
import org.example.vertexaiexample.dto.response.AiResponse;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Slf4j
@Service
public class AiService {

    private final ChatClient chatClient;
    private final FileService fileService;

    public AiService(ChatClient.Builder chatClientBuilder, FileService fileService) {
        this.chatClient = chatClientBuilder.build();
        this.fileService = fileService;
    }

    public ResponseEntity<
            ChatResponse,
            AiResponse
            > call(ChatRequest request) {
        String prompt = request.prompt();
        List<MultipartFile> files = request.files();
        log.info("本次请求上传文件数量: {}", files.size());

        return chatClient.prompt()
                .user(user -> {
                    if (files.isEmpty()) {
                        user.text(prompt);
                        return;
                    }
                    StringBuilder names = new StringBuilder("附件文件名：\n");
                    int index = 1;
                    for (MultipartFile file : files) {
                        if (file.isEmpty()) {
                            log.warn("call 上传的文件不能为空 attachmentIndex={} fileCount={}", index, files.size());
                            throw new BusinessException("上传的文件不能为空");
                        }
                        String filename = fileService.attachmentName(file);
                        MimeType mimeType = fileService.resolveMimeType(file);
                        // 转换为 AI 支持的 MIME 类型
                        MimeType aiMimeType = fileService.resolveAiMimeType(mimeType);
                        log.info("附件校验通过 attachmentIndex={} contentType={} aiMimeType={}", index, mimeType, aiMimeType);
                        names.append(index++).append("、 ").append(filename).append('\n');
                        user.media(aiMimeType, file.getResource());
                    }
                    user.text(names + "\n用户问题：\n" + prompt);
                })
                .call()
                .responseEntity(
                        AiResponse.class,
                        spec -> spec.useProviderStructuredOutput()
                );
    }
}
