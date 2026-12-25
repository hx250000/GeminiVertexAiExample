package org.example.vertexaiexample.dto.response.data;

import com.fasterxml.jackson.annotation.JsonSubTypes;

@JsonSubTypes({
        @JsonSubTypes.Type(DocumentData.class),
        @JsonSubTypes.Type(ExcelData.class),
        @JsonSubTypes.Type(ImageGenerateParams.class),
        @JsonSubTypes.Type(TextData.class)
})
public sealed interface FileData permits DocumentData, ExcelData, ImageGenerateParams, TextData {
}
