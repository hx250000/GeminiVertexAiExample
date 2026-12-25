package org.example.vertexaiexample.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import org.example.vertexaiexample.dto.request.ChatRequest;
import org.example.vertexaiexample.service.generate.DocumentGenerateService;
import org.example.vertexaiexample.service.generate.ExcelGenerateService;
import org.example.vertexaiexample.service.generate.ImageGenerateService;
import org.example.vertexaiexample.service.generate.TextGenerateService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class ChatServiceTest {

    private UserMessage sent;
    private final ChatService service;

    ChatServiceTest(@TempDir Path outputDir) {
        var mapper = new JsonMapper();
        var files = new FileService(new ExcelGenerateService(mapper),
                new ImageGenerateService(null, ""), new TextGenerateService(),
                new DocumentGenerateService(mapper), outputDir);
        var ai = new AiService(ChatClient.builder(prompt -> {
            sent = prompt.getUserMessage();
            return new ChatResponse(List.of(new Generation(new AssistantMessage("""
                    {"answer":"你好","needGenerateFile":false,"files":[]}
                    """))));
        }), files);
        service = new ChatService(ai, files);
    }

    @Test
    void listsFilenamesInMediaOrderAndKeepsContentsSeparate() throws IOException, InterruptedException {
        var readme = new MockMultipartFile("files", "README.md", "text/markdown",
                "# Example".getBytes(StandardCharsets.UTF_8));
        var note = new MockMultipartFile("files", "来自 ChatGPT 的便笺.txt", "text/plain",
                "便笺正文".getBytes(StandardCharsets.UTF_8));

        service.chat(new ChatRequest("上传了哪些文件？", List.of(readme, note)));

        assertThat(sent.getText()).containsSubsequence("1、 README.md", "2、 来自 ChatGPT 的便笺.txt", "上传了哪些文件？")
                .doesNotContain("# Example", "便笺正文");
        assertThat(sent.getMedia()).hasSize(2);
        assertThat(sent.getMedia().get(0).getData()).isEqualTo(readme.getBytes());
        assertThat(sent.getMedia().get(1).getData()).isEqualTo(note.getBytes());
    }

    @Test
    void keepsEachFilenameOnOneLineWithoutClientPaths() throws IOException, InterruptedException {
        var file = new MockMultipartFile("files", "C:\\fakepath\\a\nb.txt", "text/plain", new byte[]{1});
        var unnamed = new MockMultipartFile("files", "", "text/plain", new byte[]{2});
        service.chat(new ChatRequest("列出文件", List.of(file, unnamed)));

        assertThat(sent.getText()).contains("1、 a b.txt\n2、 未命名附件").doesNotContain("fakepath");
    }

    @Test
    void keepsUserTextBeforeStructuredOutputInstructionsWithoutFiles() throws IOException, InterruptedException {
        service.chat(new ChatRequest("你好"));

        assertThat(sent.getText().lines().findFirst()).contains("你好");
        assertThat(sent.getMedia()).isEmpty();
    }
}
