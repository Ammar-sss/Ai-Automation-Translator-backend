package com.just.AiAutomationTranslater.translatorservice.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageSerializationConfigTest {

    @Test
    void serializesPagesWithStablePagedModelShape() throws Exception {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(
                PageSerializationConfig.class, JacksonConfig.class)) {
            ObjectMapper objectMapper = context.getBean(ObjectMapper.class);
            PageImpl<String> page = new PageImpl<>(List.of("hello"), PageRequest.of(0, 20), 1);

            JsonNode result = objectMapper.readTree(objectMapper.writeValueAsString(page));

            assertThat(result.path("content").get(0).asText()).isEqualTo("hello");
            assertThat(result.path("page").path("totalElements").asLong()).isEqualTo(1);
            assertThat(result.has("totalElements")).isFalse();
        }
    }
}
