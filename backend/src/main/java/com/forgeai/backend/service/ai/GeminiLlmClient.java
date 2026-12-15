package com.forgeai.backend.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.backend.dto.ChatMessageDto;
import com.forgeai.backend.exception.AiConfigurationException;
import com.forgeai.backend.exception.AiTimeoutException;
import com.forgeai.backend.exception.AiUpstreamException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.*;

@Component
public class GeminiLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiLlmClient.class);

    private final String apiKey;
    private final String model;
    private final String baseUrl;
    private final int timeoutSeconds;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public GeminiLlmClient(
            @Value("${ai.gemini.api-key:}") String apiKey,
            @Value("${ai.gemini.model:gemini-3.8-flash}") String model,
            @Value("${ai.gemini.base-url:https://generativelanguage.googleapis.com}") String baseUrl,
            @Value("${ai.chat.timeout-seconds:45}") int timeoutSeconds,
            ObjectMapper objectMapper) {
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.model = (model != null && !model.trim().isEmpty()) ? model.trim() : "gemini-3.8-flash";
        this.baseUrl = (baseUrl != null && !baseUrl.trim().isEmpty()) ? baseUrl.trim().replaceAll("/+$", "")
                : "https://generativelanguage.googleapis.com";
        this.timeoutSeconds = timeoutSeconds > 0 ? timeoutSeconds : 45;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(Math.min(this.timeoutSeconds, 15)))
                .build();
    }

    public String getModel() {
        return model;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    @Override
    public String getProviderName() {
        return "gemini";
    }

    @Override
    public String generateResponse(String systemPrompt, List<ChatMessageDto> messages) {
        if (!isConfigured()) {
            throw new AiConfigurationException(
                    "Gemini API key is not configured. Set the GEMINI_API_KEY environment variable.");
        }

        try {
            Map<String, Object> payload = new LinkedHashMap<>();

            // 1. System instruction
            if (systemPrompt != null && !systemPrompt.trim().isEmpty()) {
                Map<String, Object> systemPart = Collections.singletonMap("text", systemPrompt.trim());
                Map<String, Object> systemInstruction = Collections.singletonMap("parts",
                        Collections.singletonList(systemPart));
                payload.put("systemInstruction", systemInstruction);
            }

            // 2. Chat contents with alternating user/model turns (strict Gemini
            // requirement)
            List<Map<String, Object>> contents = new ArrayList<>();
            String lastRole = null;
            List<Map<String, Object>> currentParts = null;

            for (ChatMessageDto msg : messages) {
                if (msg == null || msg.getContent() == null || msg.getContent().trim().isEmpty()) {
                    continue;
                }
                String role = "user";
                if ("assistant".equalsIgnoreCase(msg.getRole()) || "model".equalsIgnoreCase(msg.getRole())) {
                    role = "model";
                }

                Map<String, Object> textPart = Collections.singletonMap("text", msg.getContent().trim());

                if (role.equals(lastRole) && currentParts != null) {
                    currentParts.add(textPart);
                } else {
                    Map<String, Object> turn = new LinkedHashMap<>();
                    turn.put("role", role);
                    currentParts = new ArrayList<>();
                    currentParts.add(textPart);
                    turn.put("parts", currentParts);
                    contents.add(turn);
                    lastRole = role;
                }
            }

            // Ensure first message is from "user"
            while (!contents.isEmpty() && "model".equals(contents.get(0).get("role"))) {
                contents.remove(0);
            }

            if (contents.isEmpty()) {
                throw new IllegalArgumentException("No chat messages provided for generation.");
            }

            payload.put("contents", contents);

            // Models to attempt: primary model first, followed by resilient fallbacks if
            // 404, 503, or timeout occurs
            List<String> modelsToTry = new ArrayList<>();
            modelsToTry.add(this.model);
            for (String fallback : List.of(
                    "gemini-3-flash-preview",
                    "gemini-3.8-flash",
                    "gemini-2.5-flash-lite",
                    "gemini-2.5-flash",
                    "gemini-flash-latest")) {
                if (!modelsToTry.contains(fallback)) {
                    modelsToTry.add(fallback);
                }
            }

            HttpResponse<String> response = null;
            HttpTimeoutException lastTimeoutException = null;
            long deadlineMs = System.currentTimeMillis() + (timeoutSeconds * 1000L);
            int perAttemptMaxSeconds = Math.max(10, Math.min(15, timeoutSeconds));

            for (int i = 0; i < modelsToTry.size(); i++) {
                long remainingMs = deadlineMs - System.currentTimeMillis();
                if (remainingMs <= 1000L) {
                    break;
                }
                int attemptTimeoutSeconds = (int) Math.min(perAttemptMaxSeconds, Math.max(1L, remainingMs / 1000L));
                String candidateModel = modelsToTry.get(i);
                String endpoint = String.format("%s/v1beta/models/%s:generateContent", baseUrl, candidateModel);

                // 3. Generation configuration (keep thinking minimal/low for fast chat responses)
                Map<String, Object> generationConfig = new LinkedHashMap<>();
                generationConfig.put("temperature", 0.7);
                generationConfig.put("maxOutputTokens", 2048);
                if (candidateModel.startsWith("gemini-3")) {
                    generationConfig.put("thinkingConfig", Collections.singletonMap("thinkingLevel", "LOW"));
                } else if (candidateModel.startsWith("gemini-2.5")) {
                    generationConfig.put("thinkingConfig", Collections.singletonMap("thinkingBudget", 0));
                }
                payload.put("generationConfig", generationConfig);

                String requestBody = objectMapper.writeValueAsString(payload);

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(endpoint))
                        .header("Content-Type", "application/json")
                        .header("x-goog-api-key", apiKey)
                        .timeout(Duration.ofSeconds(attemptTimeoutSeconds))
                        .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                        .build();

                long startMs = System.currentTimeMillis();
                log.info("Calling Gemini API model={} timeout={}s", candidateModel, attemptTimeoutSeconds);
                try {
                    response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                } catch (HttpTimeoutException e) {
                    long elapsedMs = System.currentTimeMillis() - startMs;
                    log.warn("Gemini model={} timed out after {}ms: {}", candidateModel, elapsedMs, e.getMessage());
                    lastTimeoutException = e;
                    response = null;
                    continue;
                }
                long elapsedMs = System.currentTimeMillis() - startMs;
                log.info("Gemini API responded model={} status={} elapsed={}ms", candidateModel, response.statusCode(), elapsedMs);

                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    JsonNode root = objectMapper.readTree(response.body());
                    JsonNode candidates = root.path("candidates");
                    if (candidates.isArray() && !candidates.isEmpty()) {
                        JsonNode candidate = candidates.get(0);
                        JsonNode partsNode = candidate.path("content").path("parts");
                        StringBuilder replyText = new StringBuilder();
                        if (partsNode.isArray()) {
                            for (JsonNode part : partsNode) {
                                if (part.path("thought").asBoolean(false)) {
                                    continue;
                                }
                                String partText = part.path("text").asText("");
                                if (!partText.isBlank()) {
                                    replyText.append(partText);
                                }
                            }
                        }
                        if (!replyText.toString().trim().isEmpty()) {
                            return replyText.toString().trim();
                        }
                        JsonNode finishReason = candidate.path("finishReason");
                        if (!finishReason.isMissingNode()) {
                            throw new AiUpstreamException(
                                    "Gemini generation finished with status: " + finishReason.asText());
                        }
                    }
                    throw new AiUpstreamException("Gemini returned empty or unexpected candidate format.");
                } else if ((response.statusCode() == 404 || response.statusCode() == 503 || response.statusCode() == 500 || response.statusCode() == 502)
                        && i < modelsToTry.size() - 1) {
                    // Model unavailable or overloaded; try next fallback candidate
                    log.warn("Gemini model={} returned HTTP {}, trying fallback model", candidateModel, response.statusCode());
                    continue;
                } else {
                    break;
                }
            }

            if (response == null) {
                if (lastTimeoutException != null) {
                    throw lastTimeoutException;
                }
                throw new AiUpstreamException("No response received from Gemini API.");
            }

            if (response.statusCode() == 429) {
                throw new AiUpstreamException(
                        "Gemini API rate limit exceeded. Please wait a moment before trying again.");
            } else if (response.statusCode() == 401 || response.statusCode() == 403) {
                throw new AiUpstreamException("Gemini authentication failed (HTTP " + response.statusCode()
                        + "). Check GEMINI_API_KEY validity.");
            } else {
                String errorDetail = "HTTP " + response.statusCode();
                try {
                    JsonNode errorRoot = objectMapper.readTree(response.body());
                    JsonNode messageNode = errorRoot.path("error").path("message");
                    if (!messageNode.isMissingNode() && !messageNode.asText().isEmpty()) {
                        errorDetail += ": " + messageNode.asText();
                    }
                } catch (Exception ignored) {
                }
                throw new AiUpstreamException("Gemini API error (" + errorDetail + ")");
            }
        } catch (HttpTimeoutException e) {
            log.error("Gemini API request timed out after {} seconds (model={}): {}", timeoutSeconds, model, e.getMessage());
            throw new AiTimeoutException("Gemini API request timed out after " + timeoutSeconds + " seconds.", e);
        } catch (AiConfigurationException | AiTimeoutException | AiUpstreamException e) {
            throw e;
        } catch (Exception e) {
            String safeMsg = (e.getMessage() != null) ? e.getMessage().replaceAll("key=[^&\\s]+", "key=REDACTED")
                    : "Unknown network error";
            throw new AiUpstreamException("Failed to communicate with Gemini API: " + safeMsg, e);
        }
    }
}
