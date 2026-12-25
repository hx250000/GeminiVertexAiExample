package org.example.vertexaiexample.service.generate;

import com.google.genai.types.Candidate;
import com.google.genai.types.Content;
import com.google.genai.types.GenerateContentConfig;
import com.google.genai.types.GenerateContentResponse;
import com.google.genai.types.GenerateContentResponseUsageMetadata;
import com.google.genai.types.Part;
import org.example.vertexaiexample.common.BusinessException;
import org.example.vertexaiexample.common.FileType;
import org.example.vertexaiexample.controller.FileController;
import org.example.vertexaiexample.dto.response.AiFileResponse;
import org.example.vertexaiexample.dto.response.data.DocumentData;
import org.example.vertexaiexample.dto.response.data.ExcelData;
import org.example.vertexaiexample.dto.response.data.ExcelSheet;
import org.example.vertexaiexample.dto.response.data.ImageGenerateParams;
import org.example.vertexaiexample.service.FileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(OutputCaptureExtension.class)
class FileGenerationTest {

    @TempDir Path outputDir;
    private FileService files;
    private Part jpeg;
    private GenerateContentConfig sentConfig;
    private final AiFileResponse png = new AiFileResponse(FileType.PNG, "壁纸.png",
            new ImageGenerateParams("山景", "16:9"));

    @BeforeEach
    void setUp() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(16, 9, BufferedImage.TYPE_INT_RGB), "jpg", bytes);
        jpeg = Part.fromBytes(bytes.toByteArray(), "image/jpeg");
        var images = new ImageGenerateService(null, "offline") {
            @Override
            GenerateContentResponse requestImage(Content content, GenerateContentConfig config) {
                String prompt = content.parts().orElseThrow().getLast().text().orElseThrow();
                sentConfig = config;
                var candidate = Candidate.builder().finishReason("STOP");
                if ("山景".equals(prompt)) {
                    assertThat(config.imageConfig().orElseThrow().aspectRatio()).contains("16:9");
                    return GenerateContentResponse.builder()
                            .candidates(candidate.content(Content.fromParts(Part.fromText("图片如下"), jpeg)))
                            .usageMetadata(GenerateContentResponseUsageMetadata.builder()
                                    .promptTokenCount(12).candidatesTokenCount(100).thoughtsTokenCount(3)
                                    .totalTokenCount(115))
                            .build();
                }
                assertThat(config.imageConfig().orElseThrow().aspectRatio()).contains("1:1");
                return GenerateContentResponse.builder()
                        .candidates(candidate.content(Content.fromParts(
                                jpeg.toBuilder().thought(true).build(), Part.fromText("未生成图片"))))
                        .build();
            }
        };
        var mapper = new JsonMapper();
        files = new FileService(new ExcelGenerateService(mapper), images, new TextGenerateService(),
                new DocumentGenerateService(mapper), outputDir);
    }

    @Test
    void logsImageFailureAndPreservesCauseWithoutPrintingPayload(CapturedOutput output) {
        var cause = new IllegalArgumentException("private model payload");
        var images = new ImageGenerateService(null, "offline") {
            @Override
            GenerateContentResponse requestImage(Content content, GenerateContentConfig config) {
                throw cause;
            }
        };
        assertThatThrownBy(() -> images.generate(new ImageGenerateParams("山景", null),
                List.of(), outputDir.resolve("image.png")))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(ex.getReason()).isEqualTo("生图模型调用失败");
                    assertThat(ex.getCause()).isSameAs(cause);
                });
        assertThat(output.getOut()).contains("生图模型调用失败 file=image.png model=offline",
                "errorType=IllegalArgumentException", "source=")
                .doesNotContain("private model payload", "山景");
    }

    @Test
    void logsExcelScriptExitCodeForInvalidSheetName(CapturedOutput output) {
        var sheet = new ExcelSheet("invalid/name", List.of("private header"), List.of());
        var file = new AiFileResponse(FileType.XLSX, "report.xlsx", new ExcelData(List.of(sheet)));
        assertThatThrownBy(() -> files.generateFile(List.of(file)))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                    assertThat(ex.getReason()).isEqualTo("Excel 文件生成失败");
                });
        assertThat(output.getOut()).containsPattern("Excel 文件生成失败 file=\\S+\\.xlsx pid=\\d+ exitCode=1")
                .doesNotContain("invalid/name", "private header");
    }

    @Test
    void rejectsInvalidResolutionBeforeCallingImageModel(CapturedOutput output) {
        var params = new ImageGenerateParams("山景", "16:9", "8K", List.of());
        var file = new AiFileResponse(FileType.PNG, "壁纸.png", params);
        assertThatThrownBy(() -> files.generateFile(List.of(file)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
        assertThat(sentConfig).isNull();
        assertThat(output.getOut()).contains("图片分辨率无效 file=", "model=offline imageSize=8K",
                "文件生成失败 requestId=", "ImageGenerateService.generate(").doesNotContain("山景", "壁纸.png");
    }

    @ParameterizedTest
    @CsvSource({"1K,1K", "' 2k ',2K", "4K,4K", "'  ',", ","})
    void appliesResolutionAlongsideAspectRatio(String size, String expected) throws Exception {
        var params = new ImageGenerateParams("山景", "16:9", size, List.of());
        files.generateFile(List.of(new AiFileResponse(FileType.PNG, "壁纸.png", params)));
        var imageConfig = sentConfig.imageConfig().orElseThrow();
        assertThat(imageConfig.aspectRatio()).contains("16:9");
        assertThat(imageConfig.imageSize().orElse(null)).isEqualTo(expected);
    }

    @Test
    void logsImageUsageAndFileDuration(CapturedOutput output) throws Exception {
        var result = files.generateFile(List.of(png)).getFirst();
        String file = result.fileUrl().substring(result.fileUrl().lastIndexOf('/') + 1) + ".png";
        assertThat(output.getOut())
                .contains("生图模型用量 file=" + file + " model=offline")
                .contains("inputTokens=12 outputTokens=100 thinkingTokens=3 totalTokens=115")
                .containsPattern("文件生成完成 requestId=\\S+ file=" + file + " fileType=PNG sizeBytes=\\d+ durationMs=\\d+")
                .containsPattern("批量生成完成 requestId=\\S+ fileCount=1 durationMs=\\d+")
                .doesNotContain("山景");
    }

    @Test
    void servesGeneratedPngAtMonthlyRoute(CapturedOutput output) throws Exception {
        YearMonth before = YearMonth.now();
        var result = files.generateFile(List.of(png)).getFirst();
        assertThat(result.fileName()).isEqualTo("壁纸.png");
        assertThat(result.fileType()).isEqualTo(FileType.PNG);
        assertThat(result.fileUrl()).matches("/api/files/[0-9]{4}/[0-9]{1,2}/[0-9a-f-]{36}");
        String[] parts = result.fileUrl().substring("/api/files/".length()).split("/");
        YearMonth month = YearMonth.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
        assertThat(month).isIn(before, YearMonth.now());
        UUID id = UUID.fromString(parts[2]);
        Path stored = outputDir.resolve(parts[0]).resolve(parts[1]).resolve(id + ".png");
        var mvc = MockMvcBuilders.standaloneSetup(new FileController(files)).build();
        var response = mvc.perform(get(result.fileUrl()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andReturn().getResponse();
        assertThat(response.getHeader("Content-Disposition")).startsWith("inline");
        byte[] bytes = response.getContentAsByteArray();
        assertThat(bytes).isEqualTo(Files.readAllBytes(stored));
        assertThat(bytes.length).isEqualTo(result.fileSize().intValue());
        assertThat(bytes).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
        assertThat(output.getOut())
                .contains("file=" + id + ".png fileType=PNG yearMonth=" + month,
                        "找到下载文件 fileId=" + id + " yearMonth=" + month + " fileType=PNG")
                .doesNotContain(outputDir.toString(), "壁纸.png", "山景");
    }

    @Test
    void downloadsOnlyFromRequestedMonth(CapturedOutput output) throws Exception {
        UUID id = UUID.randomUUID();
        Path january = Files.createDirectories(outputDir.resolve("2020/1"));
        Files.writeString(january.resolve(id + ".txt"), "private content");
        var mvc = MockMvcBuilders.standaloneSetup(new FileController(files)).build();
        mvc.perform(get("/api/files/2020/1/" + id))
                .andExpect(status().isOk()).andExpect(content().string("private content"));
        mvc.perform(get("/api/files/2020/2/" + id)).andExpect(status().isNotFound());
        assertThat(outputDir.resolve("2020/2")).doesNotExist();
        assertThat(output.getOut()).contains("找到下载文件 fileId=" + id + " yearMonth=2020-01 fileType=TXT",
                        "下载文件不存在或已被删除 fileId=" + id + " yearMonth=2020-02")
                .doesNotContain(outputDir.toString(), "private content");
    }

    @Test
    void removesOnlyCurrentBatchIfModelReturnsNoFinalImage(CapturedOutput output) throws Exception {
        var previous = Files.writeString(outputDir.resolve(UUID.randomUUID() + ".xlsx"), "previous");
        var missing = new AiFileResponse(FileType.PNG, "无图.png", new ImageGenerateParams("无图", null));
        assertThatThrownBy(() -> files.generateFile(List.of(png, missing)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
        try (var remaining = Files.walk(outputDir)) {
            assertThat(remaining.filter(Files::isRegularFile)).containsExactly(previous);
        }
        assertThat(output.getOut())
                .contains("inputTokens=null outputTokens=null thinkingTokens=null totalTokens=null")
                .containsPattern("completedCount=1 fileCount=2 durationMs=\\d+ errorType=BusinessException");
    }

    @ParameterizedTest
    @CsvSource({"DOCX,报告.docx", "PDF,报告.pdf"})
    void removesCurrentBatchWhenDocumentScriptRejectsInvalidData(FileType type, String name,
                                                                 CapturedOutput output) throws Exception {
        var previous = Files.writeString(outputDir.resolve("previous.docx"), "previous");
        var invalid = new AiFileResponse(type, name, new DocumentData("私密标题", List.of()));
        assertThatThrownBy(() -> files.generateFile(List.of(png, invalid)))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(ex.getReason()).isEqualTo("模型返回的 " + type.name() + " 文档数据无效");
                });
        try (var remaining = Files.walk(outputDir)) {
            assertThat(remaining.filter(Files::isRegularFile)).containsExactly(previous);
        }
        assertThat(output.getOut()).contains("exitCode=3", "completedCount=1 fileCount=2")
                .doesNotContain("私密标题", name);
    }

    @Test
    void rejectsUnsupportedTypesAndMissingPayloads() {
        var pptx = new AiFileResponse(FileType.PPTX, "test.pptx", null);
        assertThatThrownBy(() -> files.generateFile(List.of(pptx)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("暂不支持");
        for (var type : List.of(FileType.PNG, FileType.XLSX, FileType.DOCX, FileType.PDF)) {
            var empty = new AiFileResponse(type, "empty", null);
            assertThatThrownBy(() -> files.generateFile(List.of(empty)))
                    .isInstanceOfSatisfying(BusinessException.class,
                            ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
        }
    }

    @Test
    void rejectsMismatchedPayloadBeforeGeneratingAnyFile(CapturedOutput output) {
        var invalid = new AiFileResponse(FileType.XLSX, "test.xlsx", new ImageGenerateParams("山景", "16:9"));
        assertThatThrownBy(() -> files.generateFile(List.of(png, invalid)))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
        assertThat(sentConfig).isNull();
        assertThat(output.getOut()).contains("文件类型与 data 不匹配 requestId=",
                "fileIndex=2 fileType=XLSX dataType=ImageGenerateParams").doesNotContain("山景");
    }

    @Test
    void refusesUnregisteredExtensionsAndSymlinks() throws Exception {
        UUID id = UUID.randomUUID();
        Path directory = Files.createDirectories(outputDir.resolve("2020/1"));
        var other = Files.writeString(directory.resolve(id + ".bin"), "private");
        Files.createSymbolicLink(directory.resolve(id + ".png"), other);
        assertThatThrownBy(() -> files.getFile(2020, 1, id)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
