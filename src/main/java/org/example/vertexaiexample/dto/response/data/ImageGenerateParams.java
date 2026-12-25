package org.example.vertexaiexample.dto.response.data;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import lombok.extern.slf4j.Slf4j;
import org.example.vertexaiexample.common.ExceptionLog;
import org.springframework.util.Assert;

import java.util.List;

@Slf4j
public record ImageGenerateParams(
        @JsonPropertyDescription(
                "生图或图片编辑提示词："
                        + "文生图时若用户需求模糊，可以合理补充画面细节。"
                        + "图生图时严格遵循用户的修改要求，"
                        + "保留原图中用户未要求修改的内容、构图和主体特征，"
                        + "避免擅自增加其他修改要求。"
        )
        String prompt,

        String aspectRatio,

        @JsonPropertyDescription("根据用户提示词和图片用途选择分辨率，取值为 1K、2K 或 4K。")
        String imageSize,

        @JsonPropertyDescription(
                "按传入附件的编号，填写所需图片在全部附件清单中的原始编号。"
                        + "如传入1、PDF，2、png，3、docx，4、png，返回[2,4]"
                        + "纯文生图或无需参考图时填 []。"
        )
        List<Integer> referenceImageIndexes
) implements FileData {
    public ImageGenerateParams {
        Assert.hasText(prompt, ExceptionLog.validation(log, "生图提示词不能为空"));
        referenceImageIndexes = referenceImageIndexes == null ? List.of() : List.copyOf(referenceImageIndexes);
    }

    public ImageGenerateParams(String prompt, String aspectRatio, List<Integer> referenceImageIndexes) {
        this(prompt, aspectRatio, null, referenceImageIndexes);
    }

    public ImageGenerateParams(String prompt, String aspectRatio) {
        this(prompt, aspectRatio, List.of());
    }
}
