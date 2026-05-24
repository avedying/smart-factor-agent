package com.example.smartfactory.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

public class ArkResponsesLlmClient implements LlmClient {

    private final ArkProperties props;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public ArkResponsesLlmClient(ArkProperties props, ObjectMapper objectMapper) {
        this.props = props;
        this.objectMapper = objectMapper;
        this.restClient = RestClient.builder()
                .baseUrl(props.getBaseUrl())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public String generateText(String prompt) {
        if (props.getBearerToken() == null || props.getBearerToken().isBlank()) {
            throw new IllegalStateException("ARK bearer token is empty. Set env ARK_BEARER_TOKEN or ark.bearer-token.");
        }

        Map<String, Object> body = Map.of(
                "model", props.getModel(),
                "input", List.of(
                        Map.of(
                                "role", "user",
                                "content", List.of(
                                        Map.of("type", "input_text", "text", prompt)
                                )
                        )
                )
        );

        String raw = restClient.post()
                .uri(props.getApiPath())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + props.getBearerToken())
                .body(body)
                .retrieve()
                .body(String.class);

        return extractTextBestEffort(raw);
    }

    private String extractTextBestEffort(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(rawJson);

            // Best-effort: support a few common "responses" formats.
            // 1) output_text (some APIs provide a direct field)
            JsonNode direct = root.get("output_text");
            if (direct != null && direct.isTextual()) {
                return direct.asText();
            }

            // 2) output[0].content[*].text
            JsonNode output = root.get("output");
            if (output != null && output.isArray() && output.size() > 0) {
                StringBuilder sb = new StringBuilder();
                for (JsonNode item : output) {
                    JsonNode content = item.get("content");
                    if (content != null && content.isArray()) {
                        for (JsonNode c : content) {
                            JsonNode text = c.get("text");
                            if (text != null && text.isTextual()) {
                                if (!sb.isEmpty()) sb.append("\n");
                                sb.append(text.asText());
                            }
                        }
                    }
                }
                if (!sb.isEmpty()) {
                    return sb.toString();
                }
            }

            // 3) fallback: message-like shapes
            JsonNode choices = root.get("choices");
            if (choices != null && choices.isArray() && choices.size() > 0) {
                JsonNode msg = choices.get(0).path("message").path("content");
                if (msg.isTextual()) {
                    return msg.asText();
                }
            }

            return rawJson;
        } catch (Exception e) {
            return rawJson;
        }
    }
}

