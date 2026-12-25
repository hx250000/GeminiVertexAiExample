# 文件生成机制与源码导读

[项目进度与运行方法](../README.md)　·　[请求流程](#flow)　·　[数据模型](#models)　·　[解析与校验](#decode)　·　[文件分发](#dispatch)　·　[故障排查](#troubleshooting)　·　[新增文件类型](#extend)

一次请求可以同时生成北京夜景壁纸和旅游行程表。理解这条流程只需追踪两个值。**`fileType` 决定解析和执行方式，`data` 携带生成所需的参数。** 模型返回文件描述，文件写入成功后，服务才向客户端返回下载地址。

| 源码入口 | 负责的问题 | 读代码时关注 |
| --- | --- | --- |
| [AiFileResponse](../src/main/java/org/example/vertexaiexample/dto/response/AiFileResponse.java) | 模型给出的一个文件如何转成 Java 对象？ | `Deserializer.deserialize()` 和 `switch (type)` |
| [FileData](../src/main/java/org/example/vertexaiexample/dto/response/data/FileData.java) | 图片和表格怎样共用一个字段？ | 接口、多态、`@JsonSubTypes` |
| [ExcelData](../src/main/java/org/example/vertexaiexample/dto/response/data/excel/ExcelData.java) | 工作簿由什么组成？ | `List<ExcelSheet>` 和构造校验 |
| [ImageData](../src/main/java/org/example/vertexaiexample/dto/response/data/image/ImageData.java) | 生图模型需要哪些参数？ | `prompt`、`aspectRatio` |
| [FileService](../src/main/java/org/example/vertexaiexample/service/FileService.java) | 谁来生成文件、保存在哪里、失败怎么办？ | `Writer<T>`、`Generator<T>`、`generateFile()`、`getFile()` |

<a id="flow"></a>

## 1. 跟踪一次请求

用户在 `prompt` 中写「生成一张 16:9 的北京夜景壁纸，再生成一份北京两日游 Excel」。项目没有额外添加业务系统提示词。Spring AI 将从 Java 类型推导出的 JSON Schema 传给对话模型，约束返回结构。

```mermaid
flowchart TD
    A["用户提交 prompt 和可选附件"] --> B{"选择接口"}
    B -->|正式接口| C["ChatService.chat"]
    B -->|测试接口| D["AiService.call"]
    C --> D
    D --> E["对话模型返回结构化 JSON"]
    E --> F["Jackson 按 fileType 解析每个文件的 data"]
    F --> G{"调用方"}
    G -->|TestController| H["返回 AiResponse，结束"]
    G -->|ChatService| I{"needGenerateFile"}
    I -->|false| J["返回纯文本回答和空文件列表"]
    I -->|true| K["FileService 校验整批类型，依次执行"]
    K --> L{"当前文件的 fileType"}
    L -->|PNG| M["ImageGenerateService 调用生图模型"]
    L -->|XLSX| N["ExcelGenerateService 调用 Python"]
    M --> O["保存并检查文件"]
    N --> O
    O --> P["全部成功后返回 ChatResponse 和文件地址"]
```

### 1.1 模型给出的文件描述

[测试接口](../src/main/java/org/example/vertexaiexample/controller/TestController.java) 直接调用 [AiService](../src/main/java/org/example/vertexaiexample/service/AiService.java)，取出解析后的 [AiResponse](../src/main/java/org/example/vertexaiexample/dto/response/AiResponse.java)。下面只展示 HTTP 响应外层 `data` 中的业务对象。

```json
{
  "answer": "北京夜景壁纸与两日行程已整理。",
  "needGenerateFile": true,
  "files": [
    {
      "fileType": "PNG",
      "fileName": "北京夜景.png",
      "data": {
        "prompt": "雨后的北京国贸天际线，远处霓虹映入积水，前景保留传统飞檐。",
        "aspectRatio": "16:9"
      }
    },
    {
      "fileType": "XLSX",
      "fileName": "北京两日游.xlsx",
      "data": {
        "sheets": [
          {
            "sheetName": "行程",
            "headers": ["日期", "景点"],
            "rows": [["第一天", "故宫"], ["第二天", "长城"]]
          }
        ]
      }
    }
  ]
}
```

在这个阶段，`needGenerateFile: true` 表示模型判断需要生成文件。测试接口到此结束，`answer` 即便包含「已生成」也不能证明本地已有文件。

### 1.2 文件生成后的正式响应

[ChatService.chat()](../src/main/java/org/example/vertexaiexample/service/ChatService.java) 检查 `needGenerateFile`。需要生成时，将 `aiResponse.files()` 交给 `FileService.generateFile()`。它返回 [FileGenerateResponse](../src/main/java/org/example/vertexaiexample/dto/response/FileGenerateResponse.java) 列表，再由 [ChatResponse.from()](../src/main/java/org/example/vertexaiexample/dto/response/ChatResponse.java) 设置 `hasFile`、复制列表并写入回复时间。

下面是正式接口的完整示例。UUID、大小与时间均为示例值。

```json
{
  "code": 200,
  "message": "请求成功",
  "data": {
    "answer": "北京夜景壁纸与两日行程已整理。",
    "hasFile": true,
    "files": [
      {
        "fileName": "北京夜景.png",
        "fileType": "PNG",
        "fileUrl": "/api/files/2026/12/93267851-5645-420c-9b47-3269df2ae618",
        "fileSize": 2548632
      },
      {
        "fileName": "北京两日游.xlsx",
        "fileType": "XLSX",
        "fileUrl": "/api/files/2026/12/8093c2ba-e8ad-407b-a3e9-0609b8a31832",
        "fileSize": 5364
      }
    ],
    "repliedAt": "2026-12-23T09:30:00Z"
  }
}
```

客户端用 `hasFile` 判断是否展示文件入口，再读取每项的 `fileUrl`。`fileSize` 单位为字节。正式请求会重新调用对话模型，测试接口的结果不会被缓存或复用。

<a id="models"></a>

## 2. 数据模型如何协作

图中的实线表示对象持有的数据，虚线空心箭头表示实现接口。每个文件只有一个 `data`，同一批文件可以使用不同实现。

```mermaid
classDiagram
    class FileData {
        <<interface>>
    }
    class AiFileResponse {
        FileType fileType
        String fileName
        FileData data
    }
    class ImageData {
        String prompt
        String aspectRatio
    }
    AiResponse "1" --> "0..*" AiFileResponse : files
    AiFileResponse "1" --> "1" FileData : data
    FileData <|.. ImageData
    FileData <|.. ExcelData
    ExcelData "1" --> "1..*" ExcelSheet : sheets
```

### 2.1 AiFileResponse 描述单个文件

```java
@JsonDeserialize(using = AiFileResponse.Deserializer.class)
public record AiFileResponse(
        FileType fileType,
        String fileName,
        FileData data
) {
    // 自定义反序列化器见第 3 节
}
```

`file.fileType()` 是枚举，决定如何解释 `data` 以及后续调用哪个生成器。`file.fileName()` 是建议展示名，后端自行生成磁盘路径。`file.data()` 是生成参数，实际对象可以是 `ImageGenerateParams` 或 `ExcelData`。

这里的 `record` 由 Java 自动提供构造方法、同名访问器、`equals()`、`hashCode()` 和 `toString()`。记录的字段引用不能重新赋值，但如果字段引用了可变列表，列表内容仍然可以变化。

### 2.2 FileData 让不同文件共用一个字段

```java
@JsonSubTypes({
        @JsonSubTypes.Type(ExcelData.class),
        @JsonSubTypes.Type(ImageData.class)
})
public interface FileData {
}
```

接口没有规定方法，用来标记可以放进 `data` 的业务对象。下面两个变量的声明类型相同，实际对象不同。

```java
FileData image = new ImageData("北京夜景", "16:9");
ExcelSheet sheet = new ExcelSheet("行程", List.of("日期", "景点"),
        List.of(List.of("第一天", "故宫"), List.of("第二天", "长城")));
FileData workbook = new ExcelData(List.of(sheet));
```

在 `AiService.call()` 中，`responseEntity(AiResponse.class, spec -> spec.useProviderStructuredOutput())` 开启提供方结构化输出。当前 Spring AI 版本根据 `@JsonSubTypes` 生成 `data.anyOf`。其中一支描述 `sheets`，另一支描述 `prompt` 和 `aspectRatio`。

**`anyOf` 只要求数据符合至少一种候选结构。** 它没有把同级字段 `fileType` 与具体分支绑定。比如 `PNG` 配上完整的 `sheets` 可能符合某个候选结构，仍然无法作为生图参数使用。后端因此还要按文件类型解析和校验。

### 2.3 ExcelData 描述整个工作簿

```java
public record ExcelData(List<ExcelSheet> sheets) implements FileData {
    public ExcelData {
        Assert.notEmpty(sheets, "Excel 至少需要一个工作表");
        Assert.noNullElements(sheets, "工作表不能为空");
    }
}
```

`public ExcelData { ... }` 是 record 的紧凑构造方法。手动 `new ExcelData(...)` 和 Jackson 构造对象都会执行校验。`sheets` 至少包含一个工作表，且不能包含 `null`。

每个 [ExcelSheet](../src/main/java/org/example/vertexaiexample/dto/response/data/excel/ExcelSheet.java) 负责一个工作表。

| 字段 | Java 类型 | 约束 |
| --- | --- | --- |
| `sheetName` | `String` | 至少包含一个非空白字符 |
| `headers` | `List<String>` | 至少有一列表头 |
| `rows` | `List<List<String>>` | 必须提供，可为 `[]`。每行必须存在，列数与表头一致 |

有两列表头时，`[["第一天", "故宫"]]` 是一行两列。`[["第一天"]]` 缺少一列，会在构造工作表时失败。一个文件需要多个工作表时，增加 `sheets` 项即可。要生成多个独立文件，则增加 `files` 项。

### 2.4 ImageData 描述一张图片

```java
public record ImageData(String prompt, String aspectRatio) implements FileData {
    public ImageData {
        Assert.hasText(prompt, "生图提示词不能为空");
    }
}
```

`prompt` 是对话模型整理后的画面描述。原始用户问题还可能包含生成表格的要求，生图服务只接收当前文件的画面描述和比例。空白提示词会导致构造失败。

模型 Schema 要求提供 `aspectRatio`。Java 构造方法只检查 `prompt`，生图服务会去除比例字符串两端的空白，并在比例为空时使用 `1:1`。当前没有比例白名单，具体可用值取决于生图模型。画面描述中写「8K」也不会自动设置输出像素尺寸。

<a id="decode"></a>

## 3. Jackson 怎样根据 fileType 解析 data

`FileData` 是接口，Jackson 需要一个具体类才能创建对象。`@JsonDeserialize(using = AiFileResponse.Deserializer.class)` 将单个文件对象交给内部静态类 `Deserializer`，它继承 `ValueDeserializer<AiFileResponse>`。`JsonParser` 提供当前的 JSON 输入，`DeserializationContext` 负责类型转换和报告错误。

以下是核心分支。完整的判空逻辑见 [AiFileResponse.java](../src/main/java/org/example/vertexaiexample/dto/response/AiFileResponse.java)。

```java
FileData data = switch (type) {
    case XLSX -> context.readTreeAsValue(payload, ExcelData.class);
    case PNG -> context.readTreeAsValue(payload, ImageData.class);
    default -> context.reportInputMismatch(AiFileResponse.class, "不支持的文件类型 %s", type);
};
return new AiFileResponse(type, name, data);
```

| 步骤 | 代码行为 | 使用北京壁纸示例得到的值 |
| --- | --- | --- |
| 1 | `context.readTree(parser)` 读取单个文件节点 | 包含文件名、类型和生成参数的对象。`data` 写在 `fileType` 前面也能解析 |
| 2 | 读取 `fileType` 为枚举，读取 `fileName` 为字符串 | `FileType.PNG`、`北京夜景.png` |
| 3 | `file.get("data")` 取出参数并检查 `isObject()` | 一个包含提示词和比例的 JSON 对象 |
| 4 | `switch` 选中具体类，再由 Jackson 构造并校验 | `ImageGenerateParams`，其中 `aspectRatio()` 为 `16:9` |
| 5 | 创建 `AiFileResponse` 并存入 `AiResponse.files()` | `file.data()` 声明类型为 `FileData`，运行时类型为 `ImageGenerateParams` |

`data` 缺失、为 `null`、字符串或数组时，反序列化器会直接报错。空对象 `{}` 可以通过对象检查，随后会因缺少 `prompt` 或 `sheets` 触发构造校验。即便模型提供了旧字段 `imageData` 或 `excelData`，也无法替代 `data`。

### 为什么以前生成图片会报「Excel 至少需要一个工作表」

早期文件描述将两类参数并列。可选字段允许模型省略它，但模型仍可能给图片附带空工作簿对象。Jackson 一旦尝试构造 `ExcelData`，就会触发工作表校验，生图服务甚至还没开始执行。现在 PNG 分支只构造 `ImageGenerateParams`，真正的 XLSX 请求仍然要求至少一个工作表。

<a id="dispatch"></a>

## 4. FileService 怎样找到并执行生成器

### 4.1 将数据类型与方法绑定

[FileService](../src/main/java/org/example/vertexaiexample/service/FileService.java) 内部的 `Writer` 统一两个生成服务的方法签名。`Generator` 把一项具体类型和一个接收该类型的方法放在一起。

```java
@FunctionalInterface
private interface Writer<T extends FileData> {
    void write(T data, Path path) throws IOException, InterruptedException;
}

private record Generator<T extends FileData>(Class<T> dataType, Writer<T> writer) {
    void generate(FileData data, Path path) throws IOException, InterruptedException {
        writer.write(dataType.cast(data), path);
    }
}
```

- **`T extends FileData`** 限定 `T` 的范围。构造 `Generator<ImageData>` 时，编译器会检查传入的写入方法能否接收 `ImageGenerateParams`。
- **`Class<T>`** 在运行时保留具体类。`isInstance` 用来检查实际对象，`cast` 在执行时进行类型转换。传入内容已经是 Java 对象，此处不会再次解析 JSON。
- **`@FunctionalInterface`** 让编译器检查接口只有一个抽象方法。`imageGenerateService::generate` 是方法引用，等价于 `(data, path) -> imageGenerateService.generate(data, path)`。
- **`Generator<?>`** 允许同一张 Map 保存不同类型的生成器。单个生成器内部仍然使用相同的 `T` 约束数据类和写入方法。

Spring 在构造 `FileService` 时注入生成服务和输出目录。下面的注册过程只保存方法引用，不会立即生成文件。

```java
this.generators = Map.of(
        FileType.XLSX, new Generator<>(ExcelData.class, excelGenerateService::generate),
        FileType.PNG, new Generator<>(ImageData.class, imageGenerateService::generate)
);
```

`generateOne()` 通过一行代码执行分发。

```java
generators.get(file.fileType()).generate(file.data(), path);
```

以壁纸为例，`get(PNG)` 找到图片生成器，`ImageData.class.cast(file.data())` 得到具体参数，随后调用 `imageGenerateService.generate(imageData, path)`。Excel 走相同入口，但执行的是另一个方法引用。

### 4.2 整批检查、逐个执行、失败清理

`generateFile(List<AiFileResponse> files)` 先遍历一次进行检查，然后按列表顺序同步生成文件。

1. **检查整批类型。** 拒绝空列表、空项、缺失类型、未注册类型和类型不匹配的对象。即使其他 Java 代码绕过 Jackson，直接构造了 `XLSX + ImageData`，也能在调用模型前发现。这里不保证磁盘写入、脚本校验和远程调用一定成功。
2. **分配本地路径。** 创建输出目录，为每项生成 UUID。`outputPath()` 用 `Locale.ROOT` 将枚举名转换为小写扩展名，再通过 `Path.resolve` 拼出 `{uuid}.png` 或 `{uuid}.xlsx`。展示名不参与路径拼接。
3. **执行并检查文件。** 先把路径记入 `outputs`，再调用 `generateOne()`。生成器返回后用 `NOFOLLOW_LINKS` 读取属性，仅接受非空普通文件。结果写入 `results`，缺少展示名时退回磁盘文件名。
4. **处理失败。** 捕获 I/O 异常、中断或运行时异常后，尝试删除本次 `outputs` 中的文件，包括可能只写了一部分的文件。删除失败的异常通过 `addSuppressed` 附到原异常，保留最初原因。已产生的模型调用费用无法撤销。

例如先生成了图片，随后表格因为工作表名称重复而被 Python 拒绝。本次请求会失败，服务会尝试删除刚生成的图片，之前请求留下的文件不在清理列表中。

### 4.3 两种生成器分别做什么

| 处理环节 | [ImageGenerateService](../src/main/java/org/example/vertexaiexample/service/generate/ImageGenerateService.java) | [ExcelGenerateService](../src/main/java/org/example/vertexaiexample/service/generate/ExcelGenerateService.java) |
| --- | --- | --- |
| 输入 | `ImageGenerateParams` 和输出路径 | `ExcelData` 和输出路径 |
| 执行 | 复用 [VertexAiConfig](../src/main/java/org/example/vertexaiexample/config/VertexAiConfig.java) 的 Google 客户端，请求文字与图片 | 启动 `python3 scripts/generate_excel.py`，将单个工作簿对象写入标准输入并关闭输入流 |
| 写入 | 跳过文字和推理图片，读取第一张可解码的最终图片，用 ImageIO 编码成 PNG | [Python 脚本](../scripts/generate_excel.py) 校验表名、行列和单元格，先写临时文件，再替换目标文件 |
| 注意事项 | 每个 PNG 描述保存一张图，当前不调用 `scripts/generate_image.py` | 写完输入后最多等待进程退出 60 秒。类似公式的字符串、前导零和错误码按文本保存 |

### 4.4 下载与上传走两套检查

**下载。** [FileController](../src/main/java/org/example/vertexaiexample/controller/FileController.java) 接收 `GET /api/files/{year}/{month}/{id}`，也支持在 UUID 后追加扩展名。`getFile()` 在指定年月目录下查找支持的文件类型，只接受普通文件并拒绝符号链接。指定扩展名时只查找对应类型，找不到就返回 404。控制器按资源文件名推导 MIME 类型，PNG 使用 `inline`，其他文件使用 `attachment`。当前响应头里的文件名取自磁盘，和 JSON 中的中文展示名可能不同。UUID 可避免同名覆盖，但不能替代权限校验。

**上传。** [ChatRequest](../src/main/java/org/example/vertexaiexample/dto/request/ChatRequest.java) 过滤无文件名且无内容的表单占位项，`AiService` 拒绝有文件名的空文件。`attachmentName()` 去掉客户端路径并清理换行等控制字符。`resolveMimeType()` 按 [SupportMimeType](../src/main/java/org/example/vertexaiexample/service/SupportMimeType.java) 检查客户端声明的 MIME 类型，没有检查文件字节。文件名清单与媒体内容分别交给对话模型。

<a id="troubleshooting"></a>

## 5. 按失败阶段排查

先确认当前调用的接口。下表中的 HTTP 错误码以正式接口 `/api/chat` 和下载接口为准。测试接口直接调用 `AiService`，绕过了 `ChatService` 对 Jackson 异常的转换，相同的解析错误在测试接口可能表现为 500。

| 现象 | 首先检查 | 判断依据 |
| --- | --- | --- |
| 测试接口返回 200，但没有下载地址 | 请求路径 | `/api/test/chat/airesponse` 只返回生成参数。用 `/api/chat` 执行文件生成 |
| 400，提示上传文件无效 | `prompt`、文件是否为空、声明的 MIME 类型 | 空提示词、有文件名的零字节附件、未支持的上传类型都会被拒绝 |
| 502，模型返回的数据不符合预期结构 | `files[i].fileType` 和 `files[i].data` | 核对统一字段、非空提示词、工作表数组及行列数。只提供旧参数字段会失败 |
| 503，尚未配置生图模型 | `AI_IMAGE_MODEL` | 检查应用进程实际读取到的环境变量或本地配置 |
| 502，生图模型调用失败或没有有效图片 | `ImageGenerateService.requestImage()`、`savePng()` | 核对模型权限、比例以及是否有可解码的图片数据。只有文本不会产生 PNG |
| 500 或 504，工作簿生成失败 | 工作目录、`python3`、openpyxl 和脚本标准错误 | 检查非法或重复表名、脚本退出码。等待退出超时会返回 504 |
| 404，找不到下载文件 | 返回的完整 `fileUrl`、输出目录、文件是否存在 | 查看对应 UUID 的文件，确认服务当前工作目录和配置一致 |

结构化输出解析失败时，按 `requestId` 查看异常类型 `errorType`、抛出位置 `source` 和 Jackson 解析路径 `path`。例如，`$.files[0].data.sheets[0]` 指向第一个文件的第一张工作表。行列数错误还会记录 `row`、`expectedColumns` 和 `actualColumns`，其中第 1 行是表头。解析日志不输出完整模型响应。

Excel 脚本失败时，按输出文件名 `file` 关联 Java 日志和脚本标准错误。Java 记录进程号和退出码，超时时记录等待秒数。脚本记录异常类型、来源和原因。

按 `requestId` 查找同一次聊天的文件生成记录，再按 `file`（UUID 文件名）关联每张图片的模型调用。各条日志的 `durationMs` 都以毫秒计，统计范围有重叠。

| 日志 | 统计范围 |
| --- | --- |
| `Chat request completed` | 整次聊天请求，包含对话和文件生成 |
| 批量生成完成 | 整批校验、创建目录和所有文件生成 |
| 文件生成完成 | 单个文件生成、写入和检查，`sizeBytes` 为文件字节数 |
| 生图模型用量 | 单次模型调用，包含在 PNG 文件生成耗时内 |
| 文件生成失败 | `durationMs` 为整批到失败时的耗时，`fileDurationMs` 为当前文件耗时。若生成前就失败，后者为 `null` |

`Chat model usage` 和「生图模型用量」分别记录两次调用的 Token。生图的 `inputTokens`、`outputTokens`、`thinkingTokens` 和 `totalTokens` 直接取自 Gemini 的 `usageMetadata`。输出计数涵盖模型返回的候选内容，可能同时包含文本和图片。未提供的计数显示为 `null`。

<a id="extend"></a>

## 6. 如何扩展 DOCX 生成

以下是开发示例，当前可生成的文件仍限 PNG 和 XLSX。[FileType](../src/main/java/org/example/vertexaiexample/common/FileType.java) 已经包含 `DOCX`。加入枚举后还需要把模型结构、Java 解析和生成服务连接起来。

### 第一步 · 定义 WordData

```java
public record WordData(String title, List<String> paragraphs) implements FileData {
    public WordData {
        Assert.hasText(title, "文档标题不能为空");
        Assert.notEmpty(paragraphs, "至少需要一个段落");
        Assert.noNullElements(paragraphs, "段落不能为 null");
    }
}
```

### 第二步 · 注册结构与解析分支

在 `FileData` 的 `@JsonSubTypes` 列表添加 `@JsonSubTypes.Type(WordData.class)`，再在 `AiFileResponse.Deserializer` 的 `switch` 中加入分支。

```java
case DOCX -> context.readTreeAsValue(payload, WordData.class);
```

### 第三步 · 实现生成器并注入 FileService

新增 Spring 服务 `WordGenerateService`，实现 `void generate(WordData data, Path path)`。例如使用项目已有的 Apache POI 创建文档，将标题和段落写入指定路径，确保关闭文档和输出流。构造方法注入新服务后，在 `SupportMimeType` 和 `validateFile()` 中登记类型，并在 `generateOne()` 中增加一个分支。

```java
FileType.DOCX, new Generator<>(WordData.class, wordGenerateService::generate)
```

### 第四步 · 检查扩展是否完整

- 模型 Schema 的 `data.anyOf` 能看到标题和段落字段，现有 PNG、XLSX 结构仍然存在。
- 有效的 DOCX 参数能解析为 `WordData`，空标题、空段落列表、类型与参数不匹配均被拒绝。
- 正式接口返回可下载的文件，下载后能打开并读回标题和正文。检查 MIME 类型和下载文件名。
- 同一批次后续文件失败时，已生成的 DOCX 也会被清理。已有 PNG、XLSX 测试继续通过。

---

**示例验证记录** · 2026-12-23 在临时项目副本中直接读取第 1 节两段 JSON。使用 Spring AI 的 `BeanOutputConverter<AiResponse>` 解析文件描述，调用 `FileService`，通过 MockMvc 分别取回两个文件。图片使用本地模拟的 JPEG 响应，转换后的 PNG 尺寸为 160 × 90。表格由实际 Python 脚本生成，Apache POI 回读到「行程」工作表第二天的景点为「长城」。示例验证独立于 [项目测试基线](../README.md)，没有调用远程模型。
