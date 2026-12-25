package org.example.vertexaiexample.controller;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

import org.example.vertexaiexample.common.GlobalExceptionHandler;
import org.example.vertexaiexample.service.AiService;
import org.example.vertexaiexample.service.ChatService;
import org.example.vertexaiexample.service.FileService;
import org.example.vertexaiexample.service.generate.DocumentGenerateService;
import org.example.vertexaiexample.service.generate.ExcelGenerateService;
import org.example.vertexaiexample.service.generate.ImageGenerateService;
import org.example.vertexaiexample.service.generate.TextGenerateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(OutputCaptureExtension.class)
class ChatControllerTest {

    private MockMvc mvc;
    private UserMessage sent;
    private String reply = """
            {"answer":"你好","needGenerateFile":false,"files":[]}
            """;
    private final MockMultipartFile placeholder =
            new MockMultipartFile("files", "", "application/octet-stream", new byte[0]);

    @BeforeEach
    void setUp(@TempDir Path outputDir) {
        var mapper = new JsonMapper();
        var files = new FileService(new ExcelGenerateService(mapper),
                new ImageGenerateService(null, ""), new TextGenerateService(),
                new DocumentGenerateService(mapper), outputDir);
        var ai = new AiService(ChatClient.builder(prompt -> {
            sent = prompt.getUserMessage();
            return new ChatResponse(List.of(new Generation(new AssistantMessage(reply))));
        }), files);
        var service = new ChatService(ai, files);
        var controller = new ChatController();
        ReflectionTestUtils.setField(controller, "chatService", service);
        var testController = new TestController();
        ReflectionTestUtils.setField(testController, "aiService", ai);
        mvc = MockMvcBuilders.standaloneSetup(controller, testController, new FileController(files))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void downloadsGeneratedPdfFromChat() throws Exception {
        reply = """
                {"answer":"已整理","needGenerateFile":true,"files":[{
                  "fileType":"PDF","fileName":"街景报告.pdf","data":{
                    "title":"城市街景","blocks":[
                      {"type":"HEADING","level":1,"text":"交通"},
                      {"type":"PARAGRAPH","text":"行人正在过街。","level":null},
                      {"type":"TABLE","headers":["位置","特征"],"rows":[["路口","交通灯"]]}
                    ]
                  }
                }]}
                """;
        var response = mvc.perform(multipart("/api/chat").param("prompt", "生成街景报告 PDF"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasFile").value(true))
                .andExpect(jsonPath("$.data.files[0].fileType").value("PDF"))
                .andExpect(jsonPath("$.data.files[0].fileName").value("街景报告.pdf"))
                .andReturn().getResponse();
        var file = new JsonMapper().readTree(response.getContentAsByteArray()).at("/data/files/0");
        var download = mvc.perform(get(file.get("fileUrl").asString()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andReturn().getResponse();
        assertThat(download.getContentAsByteArray()).hasSize(file.get("fileSize").asInt())
                .startsWith("%PDF-".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void downloadsEditableWordReportFromUploadedImage() throws Exception {
        var image = new MockMultipartFile("files", "街景.png", "image/png", new byte[]{1, 2, 3});
        reply = """
                {"answer":"已整理图片描述","needGenerateFile":true,"files":[{
                  "fileType":"DOCX","fileName":"街景报告.docx","data":{
                    "title":"城市街景","blocks":[
                      {"type":"HEADING","level":1,"text":"概述","items":null},
                      {"type":"PARAGRAPH","text":"道路两旁有商铺。","level":null},
                      {"type":"BULLET_LIST","items":["公交车","行人"]},
                      {"type":"TABLE","headers":["位置","特征"],"rows":[["路口","交通灯"]]}
                    ]
                  }
                }]}
                """;
        var response = mvc.perform(multipart("/api/chat").file(image)
                        .param("prompt", "描述这张图片并生成相应的 Word 文档"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasFile").value(true))
                .andExpect(jsonPath("$.data.files[0].fileType").value("DOCX"))
                .andExpect(jsonPath("$.data.files[0].fileName").value("街景报告.docx"))
                .andReturn().getResponse();
        assertThat(sent.getMedia()).hasSize(1);
        var file = new JsonMapper().readTree(response.getContentAsByteArray()).at("/data/files/0");
        var download = mvc.perform(get(file.get("fileUrl").asString()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                .andReturn().getResponse();
        assertThat(download.getHeader("Content-Disposition")).startsWith("attachment");
        byte[] bytes = download.getContentAsByteArray();
        assertThat(bytes).hasSize(file.get("fileSize").asInt());
        String url = file.get("fileUrl").asString();
        mvc.perform(get(url + ".docx"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(download.getContentType()))
                .andExpect(content().bytes(bytes));
        mvc.perform(get(url + ".pdf")).andExpect(status().isNotFound());
        mvc.perform(get(url + ".docx.txt")).andExpect(status().isNotFound());
        try (var document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            assertThat(document.getParagraphs()).extracting(p -> p.getText())
                    .containsExactly("城市街景", "概述", "道路两旁有商铺。", "公交车", "行人");
            assertThat(document.getTables().getFirst().getRow(1).getCell(1).getText()).isEqualTo("交通灯");
        }
    }

    @ParameterizedTest
    @CsvSource({"MD,md,# 城市晚霞", "TXT,txt,城市晚霞"})
    void generatesDownloadableTextFromUploadedImage(String type, String extension, String title) throws Exception {
        var image = new MockMultipartFile("files", "晚霞.png", "image/png", new byte[]{1, 2, 3});
        reply = """
                {"answer":"已整理图片描述","needGenerateFile":true,"files":[{
                  "fileType":"%s","fileName":"描述.%s","data":{"content":"%s\\n\\n夕阳映照着城市。\\n"}
                }]}
                """.formatted(type, extension, title);
        var response = mvc.perform(multipart("/api/chat").file(image)
                        .param("prompt", "根据图片内容写一个简短的描述，并生成." + extension + "文件，要有标题和正文"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasFile").value(true))
                .andExpect(jsonPath("$.data.files[0].fileType").value(type))
                .andExpect(jsonPath("$.data.files[0].fileName").value("描述." + extension))
                .andReturn().getResponse();
        assertThat(sent.getMedia()).hasSize(1);
        var file = new JsonMapper().readTree(response.getContentAsByteArray()).at("/data/files/0");
        byte[] expected = (title + "\n\n夕阳映照着城市。\n").getBytes(StandardCharsets.UTF_8);
        assertThat(file.get("fileSize").asInt()).isEqualTo(expected.length);
        mvc.perform(get(file.get("fileUrl").asString()))
                .andExpect(status().isOk())
                .andExpect(content().bytes(expected));
    }

    private String jsonFileReply(String json) {
        return """
                {"answer":"已转换","needGenerateFile":true,"files":[{
                  "fileType":"JSON","fileName":"通知.json","data":{"content":%s}
                }]}
                """.formatted(JsonMapper.shared().writeValueAsString(json));
    }

    @Test
    void downloadsJsonWithOriginalFormatting() throws Exception {
        String json = """
                {
                  "标题": "安全事项",
                  "项目": [1, 2]
                }
                """;
        reply = jsonFileReply(json);
        var response = mvc.perform(multipart("/api/chat").param("prompt", "生成 JSON 文件"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.files[0].fileType").value("JSON"))
                .andReturn().getResponse();
        var url = JsonMapper.shared().readTree(response.getContentAsByteArray()).at("/data/files/0/fileUrl");
        mvc.perform(get(url.asString()))
                .andExpect(status().isOk())
                .andExpect(content().bytes(json.getBytes(StandardCharsets.UTF_8)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"private\":1,}", "[1,2", "{} {}", "[] 说明", "/* 注释 */ {}", "~~~json\n{}\n~~~"})
    void rejectsInvalidJsonFromModel(String json) throws Exception {
        reply = jsonFileReply(json);
        mvc.perform(multipart("/api/chat").param("prompt", "生成 JSON 文件"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(502))
                .andExpect(jsonPath("$.message").value("模型返回的 JSON 格式无效"));
    }

    @Test
    void returnsTypedDataForImagesAndSpreadsheetsInTheSameReply() throws Exception {
        reply = """
                {"answer":"已整理","needGenerateFile":true,"files":[
                  {"data":{"prompt":"山景","aspectRatio":"16:9"},"fileType":"PNG","fileName":"山景.png"},
                  {"fileType":"XLSX","fileName":"表格.xlsx","data":{"sheets":[
                    {"sheetName":"清单","headers":["项目"],"rows":[["山景"]]}
                  ]}}
                ]}
                """;
        mvc.perform(multipart("/api/test/chat/airesponse").param("prompt", "生成图片和表格"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.files[0].data.prompt").value("山景"))
                .andExpect(jsonPath("$.data.files[0].data.aspectRatio").value("16:9"))
                .andExpect(jsonPath("$.data.files[0].data.sheets").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.files[1].data.sheets[0].rows[0][0]").value("山景"))
                .andExpect(jsonPath("$.data.files[1].data.prompt").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.files[1].excelData").doesNotHaveJsonPath());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            """
            {"fileType":"PNG","fileName":"山景.png","imageData":{"prompt":"山景","aspectRatio":"16:9"}}
            """,
            """
            {"fileType":"XLSX","fileName":"表格.xlsx","excelData":{"sheets":[
              {"sheetName":"清单","headers":["项目"],"rows":[]}
            ]}}
            """
    })
    void rejectsLegacyPayloadsWithoutData(String file) throws Exception {
        reply = """
                {"answer":"已整理","needGenerateFile":true,"files":[%s]}
                """.formatted(file);
        mvc.perform(multipart("/api/chat").param("prompt", "生成文件"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("模型返回的数据不符合预期结构"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "{\"sheets\":[]}"})
    void rejectsInvalidImageData(String data) throws Exception {
        reply = """
                {"answer":"图片","needGenerateFile":true,"files":[{
                  "fileType":"PNG","fileName":"图片.png","data":%s
                }]}
                """.formatted(data);
        mvc.perform(multipart("/api/chat").param("prompt", "生成图片"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("模型返回的数据不符合预期结构"));
    }

    @Test
    void stillRejectsEmptySheetsForExcelRequests() throws Exception {
        reply = """
                {"answer":"表格","needGenerateFile":true,"files":[{
                  "fileType":"XLSX","fileName":"表格.xlsx","data":{"sheets":[]}
                }]}
                """;
        mvc.perform(multipart("/api/chat").param("prompt", "生成 Excel"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("模型返回的数据不符合预期结构"));
    }

    @Test
    void returnsTwoExcelSheetsWithSeparateRowsAndColumns() throws Exception {
        reply = """
                {"answer":"已整理","needGenerateFile":true,"files":[{
                  "fileType":"XLSX","fileName":"转写.xlsx","data":{"sheets":[
                    {"sheetName":"完整对话转写","headers":["序号","发言内容"],"rows":[["1","你好"],["2","好的"]]},
                    {"sheetName":"任务清单","headers":["任务名称","完成期限"],"rows":[["跑通开源库","一周内"]]}
                  ]}
                }]}
                """;
        var response = mvc.perform(multipart("/api/chat").param("prompt", "整理成两个 Excel 工作表"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasFile").value(true))
                .andExpect(jsonPath("$.data.files[0].fileType").value("XLSX"))
                .andExpect(jsonPath("$.data.files[0].fileName").value("转写.xlsx"))
                .andReturn().getResponse();
        var file = new JsonMapper().readTree(response.getContentAsByteArray()).at("/data/files/0");
        byte[] bytes = mvc.perform(get(file.get("fileUrl").asString()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(bytes.length).isEqualTo(file.get("fileSize").asInt());
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
            var first = workbook.getSheetAt(0);
            assertThat(first.getSheetName()).isEqualTo("完整对话转写");
            assertThat(first.getRow(0).getCell(1).getStringCellValue()).isEqualTo("发言内容");
            assertThat(first.getRow(1).getCell(0).getStringCellValue()).isEqualTo("1");
            assertThat(first.getRow(2).getCell(1).getStringCellValue()).isEqualTo("好的");
            var second = workbook.getSheetAt(1);
            assertThat(second.getSheetName()).isEqualTo("任务清单");
            assertThat(second.getRow(1).getCell(1).getStringCellValue()).isEqualTo("一周内");
        }
    }

    @Test
    void rejectsFlattenedSheetsFromModel() throws Exception {
        reply = """
                {"answer":"已整理","needGenerateFile":true,"files":[{
                  "fileType":"XLSX","fileName":"转写.xlsx",
                  "data":{"sheets":["工作表名称","完整对话转写","序号","时间戳","1","00:00 - 00:11"]}
                }]}
                """;
        mvc.perform(multipart("/api/chat").param("prompt", "整理成 Excel"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(502))
                .andExpect(jsonPath("$.message").value("模型返回的数据不符合预期结构"));
    }

    @Test
    void rejectsRowsWithMissingColumns(CapturedOutput output) throws Exception {
        reply = """
                {"answer":"已整理","needGenerateFile":true,"files":[{
                  "fileType":"XLSX","fileName":"任务.xlsx",
                  "data":{"sheets":[{"sheetName":"任务清单","headers":["任务","期限"],"rows":[["跑通开源库"]]}]}
                }]}
                """;
        mvc.perform(multipart("/api/chat").param("prompt", "整理成 Excel"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(502));
        assertThat(output.getOut())
                .contains("ExcelSheet", "row=2 expectedColumns=2 actualColumns=1",
                        "模型返回的数据不符合预期结构 requestId=", "path=$.files[0].data.sheets[0]")
                .doesNotContain("跑通开源库", "请求处理失败");
    }

    @Test
    void acceptsPromptWithoutFilesField() throws Exception {
        mvc.perform(multipart("/api/chat").param("prompt", "你好"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasFile").value(false))
                .andExpect(jsonPath("$.data.files").isEmpty());

        assertThat(sent.getText().lines().findFirst()).contains("你好");
        assertThat(sent.getMedia()).isEmpty();
    }

    @Test
    void treatsUnselectedFileInputAsTextOnly() throws Exception {
        mvc.perform(multipart("/api/chat").file(placeholder).param("prompt", "你好"))
                .andExpect(status().isOk());

        assertThat(sent.getText().lines().findFirst()).contains("你好");
        assertThat(sent.getMedia()).isEmpty();
    }

    @Test
    void skipsUnselectedInputWhenAnotherFileIsPresent() throws Exception {
        var note = new MockMultipartFile("files", "note.txt", "text/plain", new byte[]{1});
        mvc.perform(multipart("/api/chat").file(placeholder).file(note).param("prompt", "总结"))
                .andExpect(status().isOk());

        assertThat(sent.getText()).contains("1、 note.txt").doesNotContain("未命名附件");
        assertThat(sent.getMedia()).hasSize(1);
        assertThat(sent.getMedia().getFirst().getData()).isEqualTo(note.getBytes());
    }

    @Test
    void rejectsNamedZeroByteFile(CapturedOutput output) throws Exception {
        var empty = new MockMultipartFile("files", "empty.txt", "text/plain", new byte[0]);
        mvc.perform(multipart("/api/chat").file(empty).param("prompt", "总结"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("上传的文件不能为空"));

        assertThat(sent).isNull();
        assertThat(output.getOut()).contains("上传的文件不能为空 attachmentIndex=1 fileCount=1",
                "对话请求失败 requestId=", "source=org.example.vertexaiexample.service.AiService")
                .doesNotContain("empty.txt", "总结");
    }

    @Test
    void logsMvcBindingFailureWithoutEchoingInvalidId(CapturedOutput output) throws Exception {
        mvc.perform(get("/api/files/2020/1/private-invalid-id"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求参数错误"));
        assertThat(output.getOut()).contains("请求校验失败 status=400 errorType=MethodArgumentTypeMismatchException source=")
                .doesNotContain("private-invalid-id");
    }

    @ParameterizedTest
    @CsvSource({"2020,0", "2020,13", "0,1", "2147483647,1"})
    void rejectsInvalidDownloadDateBeforeLookup(int year, int month, CapturedOutput output) throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(get("/api/files/{year}/{month}/{id}", year, month, id))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("下载年月无效"));
        assertThat(output.getOut()).contains("下载年月无效 fileId=" + id + " year=" + year + " month=" + month)
                .doesNotContain("请求处理失败", "下载文件不存在");
    }

    @Test
    void rejectsUnsafeMimeTypeWithoutLoggingRawInput(CapturedOutput output) throws Exception {
        var file = new MockMultipartFile("files", "private.txt", "text/plain\nforged-entry", new byte[]{1});
        mvc.perform(multipart("/api/chat").file(file).param("prompt", "总结"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("不支持的文件类型"));
        assertThat(output.getOut()).contains("resolveMimeType 不支持的文件类型 contentType=<invalid> sizeBytes=1")
                .doesNotContain("forged-entry", "private.txt");
    }
}
