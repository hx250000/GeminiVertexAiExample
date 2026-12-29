# VertexAiExample

基于 Spring AI 和 Vertex AI Express Mode 的 Gemini 聊天示例。通过 `POST /api/chat` 可以直接提问、上传多个附件，或在一次请求中生成多个文件。接口同步返回回答和文件链接，支持 **PNG、XLSX、DOCX、PDF、TXT、MD、JSON、HTML、XML** 共 9 种输出格式。

## 本地运行

需要 JDK 21 和 Maven。生成 XLSX、DOCX、PDF 还需要 Python 3 和相应依赖。项目使用 Spring Boot 4.1.2 和 Spring AI 2.0.2，详见 [pom.xml](pom.xml)。

### 1. 配置模型

通过环境变量或项目根目录的 `.env` 配置。Spring 按 Java Properties 格式读取 `.env`，请将示例值替换为自己的凭据和模型 ID。

```properties
GEMINI_API_KEY=你的Vertex-AI-Express-Mode密钥
AI_MODEL=支持结构化输出的对话模型ID
AI_IMAGE_MODEL=支持图片生成的模型ID
```

- 启动时会检查 `GEMINI_API_KEY`。请勿提交 `.env` 或生成的文件。
- `AI_MODEL` 用于对话和生成文件描述。可选的 `AI_THINKING_LEVEL` 用于设置对话模型的思考级别。
- 仅生成或编辑 PNG 时需要 `AI_IMAGE_MODEL`。未配置时，生图请求返回 HTTP 503。

### 2. 安装依赖并启动

在包含 `pom.xml` 的项目根目录执行。以下命令适用于 macOS 和 Linux。

```bash
python3 -m venv .venv
source .venv/bin/activate
python3 -m pip install -r scripts/requirements.txt
mvn spring-boot:run
```

启动后访问 [http://localhost:8083/](http://localhost:8083/) 即可提问、添加附件、预览生成的 PNG 和下载文件。点击示例可填入提示词，按 Ctrl / ⌘ + Enter 发送。每次请求只包含当前输入和附件。

服务默认监听 [8083 端口](src/main/resources/application.yml)。脚本路径相对于工作目录。Excel 直接调用 `PATH` 中的 `python3`，Word 和 PDF 优先使用 `.venv/bin/python3`，找不到时再调用 `python3`。从 IDE 启动时也要确保进程的 `PATH` 能找到安装了 openpyxl 的解释器。

**PDF 需要可嵌入的中文 TrueType 字体。** [PDF 脚本](scripts/generate_pdf.py)会查找 `scripts/fonts/NotoSansSC-Regular.ttf` 和常见系统字体。若找不到，可在启动服务或运行测试前执行 `export DOCUMENT_PDF_FONT=/实际路径/中文字体.ttf`。该变量由 Python 从进程环境读取，只写入 Spring 的 `.env` 不会传给脚本。

## 调用示例

在另一个终端执行。正式聊天和测试接口都会调用对话模型，每个 PNG 还会在实际生成时单独调用生图模型，可能产生费用。只想验证本地实现时可直接运行[离线测试](#离线测试)。

### 生成并下载文件

`POST /api/chat` 接收 `multipart/form-data`。必填字段 `prompt` 不能全为空白，可选字段 `files` 可重复提交。普通问答只需更换提示词。

```bash
base='http://localhost:8083'
curl -sS "$base/api/chat" \
  --form-string 'prompt=请生成一份北京两日游攻略，按天列出景点和交通方式，导出为 Markdown 文件。'
```

下面是成功响应示例，文件地址、大小和时间仅作示意。

```json
{
  "code": 200,
  "message": "请求成功",
  "data": {
    "answer": "已按天整理景点和交通方式。",
    "hasFile": true,
    "files": [
      {
        "fileName": "北京两日游.md",
        "fileType": "MD",
        "fileUrl": "/api/files/2026/12/6bcfc5d7-14ea-4d6e-bf09-c77fcb399b02",
        "fileSize": 854
      }
    ],
    "repliedAt": "2026-12-25T08:30:00Z"
  }
}
```

没有生成文件时，`hasFile` 为 `false`，`files` 为空数组。`fileSize` 的单位为字节。将下面的 `fileUrl` 换成实际返回值，即可在同一终端下载文件。

```bash
fileUrl='/api/files/2026/12/6bcfc5d7-14ea-4d6e-bf09-c77fcb399b02'
curl -fS "$base$fileUrl" -o '北京两日游.md'
```

`GET /api/files/{year}/{month}/{id}` 直接返回文件内容。PNG 可在浏览器内预览，其他格式以附件下载。地址也可追加实际扩展名，如 `.md`。扩展名不匹配或文件不存在时返回 HTTP 404。

### 上传附件并编辑图片

将本地文件路径替换为实际路径。以下示例中，附件 1 是说明文件，附件 2 是待编辑的图片。

```bash
curl -sS "$base/api/chat" \
  --form-string 'prompt=按照附件 1 的说明修改附件 2，保留主体和构图，输出一张 2K PNG。' \
  -F 'files=@instructions.txt;type=text/plain' \
  -F 'files=@photo.jpg;type=image/jpeg'
```

对话模型会收到按上传顺序编号的附件清单和附件内容。生图模型只接收选中的参考图片和生图提示词。编号从 **1** 开始，按全部有效附件计算，因此本例的 `referenceImageIndexes` 应为 `[2]`。纯文生图时可以省略附件，例如要求“生成一张 16:9 的北京夜景 PNG 壁纸”。

- 单个文件上限 **64 MB**，整个请求上限 **70 MB**。未选择文件的空占位项会被忽略，有文件名的零字节附件会被拒绝。
- 服务按上传时声明的 MIME 类型检查附件，接受 JPEG、PNG、WebP、文本、PDF、Office 文件及部分音视频格式，完整列表见 [SupportedType.java](src/main/java/org/example/vertexaiexample/service/SupportedType.java)。
- JSON、XML、HTML、CSV 和 Markdown 以 `text/plain` 发送。其他附件沿用原 MIME 类型，实际能否解析取决于对话模型。可上传 PPT、PPTX 和 CSV，当前不支持生成这些格式。

## 调试文件生成

启动后打开[接口测试台](http://localhost:8083/index.html)，可分别调用下表中的接口和文件下载接口。页面实时预览 cURL，发送后可查看本次请求的 cURL、HTTP 状态、响应头、原始响应和格式化 JSON。带附件的 cURL 使用相对路径，请在附件所在目录执行或改为实际路径。

点击聊天结果中的「测试下载」可将 `fileUrl` 填入下载表单，按需追加扩展名后发送。二进制响应会展示前 512 字节的十六进制预览，可保存完整文件。

| 接口 | 行为 |
| --- | --- |
| `POST /api/test/chat/airesponse` | 使用与聊天相同的表单字段，返回解析后的 `answer`、`needGenerateFile` 和 `files`，跳过文件生成。 |
| `POST /api/chat` | 当模型返回 `needGenerateFile=true` 时生成文件，返回实际的 `hasFile`、文件信息和回复时间。 |
| `GET /api/test/chat` | 用固定提示词 `test` 执行完整聊天流程，会访问模型。 |

如果要检查模型如何拆分多文件任务，可以先查看文件描述。再次提交到正式接口会重新请求模型，两次结果可能不同。

```bash
curl -sS "$base/api/test/chat/airesponse" \
  --form-string 'prompt=生成一份北京两日游 PDF 行程单，再生成一份 XLSX 预算表，分交通和餐饮两个工作表。'
```

测试接口的 `data.files[]` 中，每项由 `fileType`、`fileName` 和 `data` 组成。下面的字段由模型生成，客户端只需提交提示词和可选附件。

| `fileType` | `files[].data` 的内容 | 生成方式 |
| --- | --- | --- |
| PNG | `prompt`、`aspectRatio`（默认 `1:1`）、`imageSize`（可选 `1K`、`2K`、`4K`）、`referenceImageIndexes`（无参考图时为 `[]`） | Google GenAI Java SDK 调用生图模型，将首张可解码的最终图片保存为 PNG。 |
| XLSX | 非空的 `sheets` 数组，每张表含 `sheetName`、`headers`、`rows`，每行列数须与表头一致 | [openpyxl](scripts/generate_excel.py) 生成多工作表，单元格按文本保存，保留前导零和公式原文。 |
| DOCX、PDF | `title` 和有序的 `blocks`，支持一至三级标题、段落、无序列表、有序列表、表格和分页符 | [python-docx](scripts/generate_word.py) 生成可编辑文档，[ReportLab](scripts/generate_pdf.py) 生成 PDF。 |
| TXT、MD、JSON、HTML、XML | `content` 为完整正文字符串 | Java 按 UTF-8 写入。JSON 会先校验语法并保留原文格式。 |

[FileService](src/main/java/org/example/vertexaiexample/service/FileService.java) 先检查整批文件类型和数据结构是否匹配，再按顺序生成。任一文件失败时，服务会尝试删除本批次已创建的文件。XLSX、DOCX、PDF 每个脚本的等待超时为 60 秒。

文件默认保存到 `./storage/output/{year}/{month}/{UUID}.{扩展名}`，可通过 Spring 配置项 `app.files.output-dir` 修改根目录。`fileName` 用于展示，磁盘文件名和下载响应头使用 UUID。当前没有下载鉴权或自动过期清理，请妥善保管文件链接。

排查失败时，先看 HTTP 状态码和响应中的 `message`，再用日志里的 `requestId` 和文件 UUID 关联对话、生成耗时与模型用量。常见的 HTTP 502 原因包括模型输出结构错误、参考图编号无效和 JSON 正文不合法。脚本超时返回 HTTP 504。

## 离线测试

在项目根目录执行。如果还没有虚拟环境，先运行 `python3 -m venv .venv`。测试依赖包含运行依赖和 pypdf，PDF 测试同样需要中文字体。

```bash
source .venv/bin/activate
python3 -m pip install -r scripts/requirements-test.txt
mvn test
python3 -B -m unittest discover -s scripts -v
```

2026-12-25 本地验证通过 **52 项 Java 测试和 15 项 Python 测试**。测试使用模拟的对话与生图响应，实际执行 Excel、Word 和 PDF 脚本，无需 API Key。测试覆盖附件处理、结构化输出、文件生成与下载、错误处理和失败清理。真实模型的可用性和生成效果需单独联调。

[文件生成机制与源码导读](docs/file-generation.md)记录了早期 PNG 和 XLSX 实现。当前文件结构见 [AiFileResponse](src/main/java/org/example/vertexaiexample/dto/response/AiFileResponse.java) 和 [FileData](src/main/java/org/example/vertexaiexample/dto/response/data/FileData.java)。
