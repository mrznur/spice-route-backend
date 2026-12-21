
package com.spiceroute.feedback.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spiceroute.feedback.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(
        name = "app.ai.provider",
        havingValue = "nvidia"
)
public class NvidiaClient implements AiProvider {

    private static final Logger log =
            LoggerFactory.getLogger(NvidiaClient.class);

    private final String apiKey;
    private final String model;
    private final String endpoint;
    private final Duration timeout;
    private final int maxOutputTokens;
    private final HttpClient http;
    private final ObjectMapper mapper;

    public NvidiaClient(
            @Value("${app.nvidia.api-key:disabled}") String apiKey,
            @Value("${app.nvidia.base-url:https://integrate.api.nvidia.com/v1}") String baseUrl,
            @Value("${app.nvidia.model:nvidia/nemotron-3.5-super-vl-120b-a12b}") String model,
            @Value("${app.nvidia.timeout-seconds:120}") int timeoutSeconds,
            @Value("${app.nvidia.max-output-tokens:8192}") int maxOutputTokens,
            ObjectMapper mapper) {

        this.apiKey = apiKey;
        this.model = model;
        this.endpoint = baseUrl.replaceAll("/+$", "") + "/chat/completions";
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.maxOutputTokens = maxOutputTokens;
        this.mapper = mapper;

        if (timeoutSeconds <= 0 || maxOutputTokens <= 0) {
            throw new IllegalArgumentException(
                    "NVIDIA timeout and maximum output tokens must be positive."
            );
        }

        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        if ("disabled".equals(apiKey) || apiKey.isBlank()) {
            log.warn("NVIDIA_API_KEY is not configured.");
        }
    }

    @Override
    public AiGenerationResult generate(String prompt) {

        if ("disabled".equals(apiKey) || apiKey.isBlank()) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AI features are not configured."
            );
        }

        Map<String, Object> payload = Map.of(
                "model", model,
                "messages", List.of(
                        Map.of(
                                "role", "user",
                                "content", prompt
                        )
                ),
                "temperature", 0.2,
                "max_tokens", maxOutputTokens,
                "chat_template_kwargs", Map.of(
                        "enable_thinking", false
                ),
                "stream", false
        );

        final String body;

        try {
            body = mapper.writeValueAsString(payload);
        } catch (Exception ex) {
            log.error("Failed to serialize NVIDIA request.");
            throw new ApiException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to build AI request"
            );
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .timeout(timeout)
                .build();

        final HttpResponse<String> response;

        try {
            response = http.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

        } catch (java.net.http.HttpTimeoutException ex) {
            log.warn("NVIDIA request timed out after {} seconds.",
                    timeout.getSeconds());

            throw new ApiException(
                    HttpStatus.GATEWAY_TIMEOUT,
                    "AI service timed out. Please try again."
            );

        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();

            log.warn("NVIDIA request was interrupted.");

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "AI service unavailable"
            );

        } catch (IOException ex) {
            log.error("NVIDIA I/O error: {}",
                    ex.getClass().getSimpleName());

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "AI service unavailable"
            );
        }

        if (response.statusCode() != 200) {
            String errorBody = response.body();

            if (errorBody != null && errorBody.length() > 2000) {
                errorBody = errorBody.substring(0, 2000);
            }

            log.warn(
                    "NVIDIA returned HTTP status {}. Error response: {}",
                    response.statusCode(),
                    errorBody
            );

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "AI service returned an error. Please try again."
            );
        }

        try {
            JsonNode root = mapper.readTree(response.body());
            JsonNode choices = root.path("choices");

            if (!choices.isArray() || choices.isEmpty()) {
                throw new IllegalStateException(
                        "NVIDIA response contains no choices."
                );
            }

            JsonNode message = choices.get(0).path("message");
            JsonNode content = message.path("content");

            if (!content.isTextual() || content.asText().isBlank()) {
                log.warn(
                        "NVIDIA returned no text content. Finish reason: {}",
                        choices.get(0).path("finish_reason").asText("unknown")
                );

                throw new IllegalStateException(
                        "NVIDIA response contains no usable text."
                );
            }

            JsonNode usage = root.path("usage");

            int inputTokens = usage.path("prompt_tokens").asInt(0);
            int outputTokens = usage.path("completion_tokens").asInt(0);

            return new AiGenerationResult(
                    content.asText().trim(),
                    inputTokens,
                    outputTokens
            );

        } catch (Exception ex) {
            log.error("Failed to parse NVIDIA response: {}",
                    ex.getClass().getSimpleName());

            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "Could not parse AI response"
            );
        }
    }
}
