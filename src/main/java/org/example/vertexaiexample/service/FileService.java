package org.example.vertexaiexample.service;

import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.BusinessException;
import org.example.vertexaiexample.common.ExceptionLog;
import org.example.vertexaiexample.common.FileType;
import org.example.vertexaiexample.dto.response.AiFileResponse;
import org.example.vertexaiexample.dto.response.FileGenerateResponse;
import org.example.vertexaiexample.dto.response.data.*;
import org.example.vertexaiexample.service.generate.DocumentGenerateService;
import org.example.vertexaiexample.service.generate.ExcelGenerateService;
import org.example.vertexaiexample.service.generate.ImageGenerateService;
import org.example.vertexaiexample.service.generate.TextGenerateService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.YearMonth;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class FileService {

    private static final Set<String> SUPPORTED_MIME_TYPES = SupportedType.getSupportedUploadedMimeTypes();
    private static final Set<FileType> SUPPORTED_FILE_TYPES = SupportedType.getSupportedOutputFileTypes();
    private final Path outputDir;

    private final ExcelGenerateService excelGenerateService;
    private final ImageGenerateService imageGenerateService;
    private final TextGenerateService textGenerateService;
    private final DocumentGenerateService documentGenerateService;

    public FileService(ExcelGenerateService excelGenerateService,
                       ImageGenerateService imageGenerateService,
                       TextGenerateService textGenerateService,
                       DocumentGenerateService documentGenerateService,
                       @Value("${app.files.output-dir:./storage/output}") Path outputDir) {
        this.excelGenerateService = excelGenerateService;
        this.imageGenerateService = imageGenerateService;
        this.textGenerateService = textGenerateService;
        this.documentGenerateService = documentGenerateService;
        this.outputDir = outputDir;
    }

    public List<FileGenerateResponse> generateFile(List<AiFileResponse> files) throws IOException, InterruptedException {
        return generateFile(UUID.randomUUID(), files, List.of());
    }

    List<FileGenerateResponse> generateFile(UUID requestId, List<AiFileResponse> filesToGenerate, List<MultipartFile> uploadedFiles)
            throws IOException, InterruptedException {
        long batchStart = System.nanoTime();
        long fileStart = 0;
        YearMonth yearMonth = YearMonth.now();
        List<FileGenerateResponse> results = new ArrayList<>();
        List<Path> outputs = new ArrayList<>();
        try {
            if (filesToGenerate == null || filesToGenerate.isEmpty()) {
                log.error("generateFile 模型未提供待生成的文件 requestId={}", requestId);
                throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型未提供待生成的文件");
            }
            // 先检查整批文件，避免后续类型不受支持时已调用生图模型。
            int fileIndex = 1;
            for (AiFileResponse file : filesToGenerate) {
                validateFile(file, requestId, fileIndex++);
            }

            Path currentOutputDir = outputDir(yearMonth);
            Files.createDirectories(currentOutputDir);

            for (AiFileResponse file : filesToGenerate) {
                UUID id = UUID.randomUUID();
                Path path = outputPath(currentOutputDir, id, file.fileType());
                outputs.add(path);
                log.info("开始生成文件 requestId={} file={} fileType={} yearMonth={}",
                        requestId, path.getFileName(), file.fileType(), yearMonth);
                fileStart = System.nanoTime();
                var result = generateOne(file, id, path, uploadedFiles);
                results.add(result);
                log.info("文件生成完成 requestId={} file={} fileType={} sizeBytes={} durationMs={}",
                        requestId, path.getFileName(), file.fileType(), result.fileSize(), elapsedMillis(fileStart));
            }
            log.info("批量生成完成 requestId={} fileCount={} durationMs={}",
                    requestId, results.size(), elapsedMillis(batchStart));
            return results;
        } catch (IOException | InterruptedException | RuntimeException ex) {
            // 整批失败时客户端拿不到下载地址，清理本次已创建的文件。
            log.warn("文件生成失败 requestId={} file={} fileDurationMs={} completedCount={} fileCount={} durationMs={} errorType={} source={} yearMonth={}",
                    requestId, outputs.isEmpty() ? null : outputs.getLast().getFileName(),
                    outputs.isEmpty() ? null : elapsedMillis(fileStart), results.size(), filesToGenerate == null ? 0 : filesToGenerate.size(),
                    elapsedMillis(batchStart), ex.getClass().getSimpleName(), ExceptionLog.source(ex), yearMonth);
            cleanup(outputs, ex);
            throw ex;
        }
    }

    private static long elapsedMillis(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private FileGenerateResponse generateOne(AiFileResponse fileToGenerate, UUID id, Path path, List<MultipartFile> uploadedFiles)
            throws IOException, InterruptedException {
        var fileType = fileToGenerate.fileType();
        switch (fileToGenerate.data()) {
            case ExcelData excel ->
                    excelGenerateService.generate(excel, path);

            case ImageGenerateParams image -> {
                List<ImageData> referenceImages = resolveReferenceImages(
                        image.referenceImageIndexes(),
                        uploadedFiles
                );
                imageGenerateService.generate(
                        image,
                        referenceImages,
                        path
                );
            }

            case TextData textData -> textGenerateService.generate(
                    fileType,
                    textData,
                    path
            );

            case DocumentData documentData ->
                    documentGenerateService.generate(fileType, documentData, path);
        }
        var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || attributes.size() == 0) {
            log.error("generateOne 未生成有效文件 file={} regularFile={} sizeBytes={}",
                    path.getFileName(), attributes.isRegularFile(), attributes.size());
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "未生成有效文件");
        }
        String name = StringUtils.hasText(fileToGenerate.fileName()) ? fileToGenerate.fileName() : path.getFileName().toString();
        return new FileGenerateResponse(name, fileType, downloadPath(path, id), attributes.size());
    }

    public FileSystemResource getFile(int year, int month, UUID id) {
        return getFile(year, month, id, null);
    }

    public FileSystemResource getFile(int year, int month, UUID id, String extension) {
        if (year < 1 || year > YearMonth.now().getYear() || month < 1 || month > 12) {
            log.warn("下载年月无效 fileId={} year={} month={}", id, year, month);
            throw new BusinessException("下载年月无效");
        }
        YearMonth yearMonth = YearMonth.of(year, month);
        Path directory = outputDir(yearMonth);
        for (FileType type : SUPPORTED_FILE_TYPES) {
            if (extension != null && !type.name().equalsIgnoreCase(extension)) {
                continue;
            }
            Path path = outputPath(directory, id, type);

            if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                log.info("找到下载文件 fileId={} yearMonth={} fileType={}", id, yearMonth, type);
                return new FileSystemResource(path);
            }
        }
        log.warn("下载文件不存在或已被删除 fileId={} yearMonth={}", id, yearMonth);
        throw new BusinessException(HttpStatus.NOT_FOUND, "文件不存在或已被删除");
    }

    private void cleanup(List<Path> outputs, Throwable ex) {
        for (Path path : outputs) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException cleanupError) {
                log.warn("cleanup 删除本批次文件失败 file={}", path.getFileName(), cleanupError);
                ex.addSuppressed(cleanupError);
            }
        }
    }

    // 生成和下载共用同一个年月目录。
    private Path outputDir(YearMonth yearMonth) {
        return outputDir.resolve(String.valueOf(yearMonth.getYear()))
                .resolve(String.valueOf(yearMonth.getMonthValue()));
    }

    // 目录项添加文件名
    private Path outputPath(Path currentOutputDir, UUID id, FileType type) {
        return currentOutputDir.resolve(id + "." + type.name().toLowerCase(Locale.ROOT));
    }

    private String downloadPath(Path outputPath, UUID id) {
        Path dir = outputDir.relativize(outputPath.getParent());
        return "/api/files/" + dir.getName(0) + "/" + dir.getName(1) + "/" + id;
    }

    public String attachmentName(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null) {
            return "未命名附件";
        }
        // 只发送文件名，避免客户端路径或换行混入附件清单。
        int lastSeparator = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        name = name.substring(lastSeparator + 1).replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", " ");
        return name.isBlank() ? "未命名附件" : name;
    }

    public MimeType resolveMimeType(MultipartFile file) {
        String contentType = file.getContentType();

        if (contentType == null || !SUPPORTED_MIME_TYPES.contains(contentType)) {
            log.warn("resolveMimeType 不支持的文件类型 contentType={} sizeBytes={}",
                    ExceptionLog.safeToken(contentType), file.getSize());
            throw new BusinessException("不支持的文件类型");
        }

        return MimeTypeUtils.parseMimeType(contentType);
    }

    /**
     * 将上传文件的 MIME 类型转换为 AI 支持的 MIME 类型
     */
    public MimeType resolveAiMimeType(MimeType mimeType) {
        return switch (mimeType.toString()) {
            case "application/json",
                 "application/xml",
                 "text/xml",
                 "text/html",
                 "text/csv",
                 "text/markdown" -> MimeTypeUtils.TEXT_PLAIN;

            default -> mimeType;
        };
    }

    private void validateFile(AiFileResponse file, UUID requestId, int fileIndex) {
        if (file == null || file.fileType() == null) {
            log.error("validateFile 模型未提供完整的文件信息 requestId={} fileIndex={} missing={}",
                    requestId, fileIndex, file == null ? "file" : "fileType");
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型未提供完整的文件信息");
        }
        if (!SUPPORTED_FILE_TYPES.contains(file.fileType())) {
            log.error("validateFile 暂不支持的文件类型 requestId={} fileIndex={} fileType={}",
                    requestId, fileIndex, file.fileType());
            throw new BusinessException(
                    HttpStatus.BAD_GATEWAY, "暂不支持的文件类型 " + file.fileType());
        }
        if (file.data() == null) {
            log.error("validateFile 模型未提供完整的文件信息 requestId={} fileIndex={} fileType={} missing=data",
                    requestId, fileIndex, file.fileType());
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "模型未提供完整的文件信息");
        }
        boolean matched = switch (file.fileType()) {
            case DOCX, PDF -> file.data() instanceof DocumentData;
            case XLSX -> file.data() instanceof ExcelData;
            case PNG -> file.data() instanceof ImageGenerateParams;
            case TXT, MD, JSON, HTML, XML -> file.data() instanceof TextData;
            default -> {
                log.error("未配置文件类型校验 requestId={} fileIndex={} fileType={}",
                        requestId, fileIndex, file.fileType());
                throw new BusinessException("不支持的文件类型");
            }
        };
        if (!matched) {
            log.error("文件类型与 data 不匹配 requestId={} fileIndex={} fileType={} dataType={}",
                    requestId, fileIndex, file.fileType(), file.data().getClass().getSimpleName());
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "文件类型与 data 不匹配");
        }
    }

    private List<ImageData> resolveReferenceImages(
            List<Integer> indexes,
            List<MultipartFile> uploadedFiles
    ) throws IOException {
        if (indexes.isEmpty()) {
            return List.of();
        }
        List<ImageData> images = new ArrayList<>();
        for (Integer index : indexes) {
            // 检查模型返回的附件编号
            if (index < 1 || index > uploadedFiles.size()) {
                log.error("resolveReferenceImages 参考图片编号超出附件范围 referenceIndex={} attachmentCount={}",
                        index, uploadedFiles.size());
                throw new BusinessException(
                        HttpStatus.BAD_GATEWAY,
                        "参考图片编号超出附件范围"
                );
            }
            // 按编号提取附件，附件编号从1开始，List下标从0开始
            MultipartFile file = uploadedFiles.get(index - 1);
            // 复用现有的MIME类型检查
            MimeType mimeType = resolveMimeType(file);
            if (!"image".equals(mimeType.getType()) || file.isEmpty()) {
                log.error("resolveReferenceImages 参考附件不是有效的图片 referenceIndex={} contentType={} sizeBytes={}",
                        index, mimeType, file.getSize());
                throw new BusinessException(
                        HttpStatus.BAD_GATEWAY,
                        "参考附件不是有效的图片"
                );
            }
            images.add(new ImageData(
                    file.getBytes(),
                    mimeType.toString()
            ));
        }
        return images;
    }
}
