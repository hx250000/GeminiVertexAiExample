package org.example.vertexaiexample.dto.response;

import org.junit.jupiter.api.Test;
import org.springframework.ai.converter.BeanOutputConverter;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class AiFileResponseTest {

    @Test
    void modelSchemaDescribesAllPayloadsUnderData() {
        String schema = new BeanOutputConverter<>(AiResponse.class).getJsonSchema();
        var file = new JsonMapper().readTree(schema).at("/properties/files/items");
        var fields = file.get("properties");
        assertThat(fields.has("excelData")).isFalse();
        assertThat(fields.has("imageData")).isFalse();
        var alternatives = fields.at("/data/anyOf");
        assertThat(alternatives.values()).anyMatch(option ->
                "string".equals(option.at("/properties/content/type").asString()));
        assertThat(alternatives.values()).anyMatch(option -> option.at("/properties/sheets").isObject());
        assertThat(alternatives.values()).anyMatch(option -> option.at("/properties/prompt").isObject()
                && option.at("/properties/aspectRatio").isObject());
    }
}
