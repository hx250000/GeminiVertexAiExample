package org.example.vertexaiexample.controller;

import org.example.vertexaiexample.service.FileService;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/files")
public class FileController {

    private final FileService fileService;

    public FileController(FileService fileService) {
        this.fileService = fileService;
    }

    @GetMapping({"/{year}/{month}/{id:[^.]+}", "/{year}/{month}/{id:[^.]+}.{extension}"})
    public ResponseEntity<Resource> download(@PathVariable int year, @PathVariable int month,
                                             @PathVariable UUID id, @PathVariable(required = false) String extension) {
        var resource = fileService.getFile(year, month, id, extension);
        var mediaType = MediaTypeFactory.getMediaType(resource).orElse(MediaType.APPLICATION_OCTET_STREAM);
        var disposition = MediaType.IMAGE_PNG.equals(mediaType)
                ? ContentDisposition.inline() : ContentDisposition.attachment();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.filename(resource.getFilename()).build().toString())
                .contentType(mediaType)
                .body(resource);
    }

}
