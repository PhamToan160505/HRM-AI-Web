package com.hrm.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.netty.resolver.DefaultAddressResolverGroup;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

@Service
@Slf4j
public class GeminiClientService {

    private static final long COOLDOWN_AUTH_OR_CONFIG_MS = 120_000L; // 2 phút nếu API key lỗi/không hợp lệ
    private static final long COOLDOWN_QUOTA_MS = 45_000L;           // 45 giây nếu hết quota 429 trên mọi model

    private final WebClient webClient;
    private final String apiKey;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicLong chatUnavailableUntilMs = new AtomicLong(0L);
    private final AtomicReference<String> lastUnavailableReason = new AtomicReference<>("");

    @Value("${app.gemini.model:gemini-3.5-flash-lite}")
    private String model;

    @Value("${app.gemini.fallback-models:gemini-3.1-flash-lite,gemini-flash-lite-latest}")
    private String fallbackModelsCsv;

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public boolean isChatInCooldown() {
        return System.currentTimeMillis() < chatUnavailableUntilMs.get();
    }

    public String getLastUnavailableReason() {
        return lastUnavailableReason.get();
    }

    public void resetCooldown() {
        chatUnavailableUntilMs.set(0L);
        lastUnavailableReason.set("");
    }

    private List<String> resolveChatCandidateModels() {
        Set<String> ordered = new LinkedHashSet<>();
        if (model != null && !model.isBlank()) {
            ordered.add(model.trim());
        }
        if (fallbackModelsCsv != null && !fallbackModelsCsv.isBlank()) {
            Arrays.stream(fallbackModelsCsv.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .forEach(ordered::add);
        }
        if (ordered.isEmpty()) {
            ordered.add("gemini-3.1-flash-lite");
        }
        return new ArrayList<>(ordered);
    }

    private boolean isPermanentAuthOrConfigError(String msg) {
        if (msg == null) return false;
        String lower = msg.toLowerCase(Locale.ROOT);
        return lower.contains("401")
                || lower.contains("403")
                || lower.contains("api_key_invalid")
                || lower.contains("api key not valid")
                || lower.contains("permission_denied");
    }

    private boolean isModelNotFoundOrQuotaError(String msg) {
        if (msg == null) return false;
        String lower = msg.toLowerCase(Locale.ROOT);
        return lower.contains("404")
                || lower.contains("429")
                || lower.contains("resource_exhausted")
                || lower.contains("quota")
                || lower.contains("not found")
                || lower.contains("503")
                || lower.contains("overloaded");
    }

    private boolean isQuotaError(String msg) {
        if (msg == null) return false;
        String lower = msg.toLowerCase(Locale.ROOT);
        return lower.contains("429") || lower.contains("resource_exhausted") || lower.contains("quota");
    }

    private boolean isTransientError(Throwable t) {
        if (t == null) return false;
        String msg = t.getMessage() != null ? t.getMessage().toLowerCase(Locale.ROOT) : "";
        if (msg.contains("http 400") || msg.contains("http 401") || msg.contains("http 403") || msg.contains("http 404")
                || msg.contains("api_key_invalid") || msg.contains("api key not valid")) {
            return false;
        }
        return msg.contains("429")
                || msg.contains("500")
                || msg.contains("502")
                || msg.contains("503")
                || msg.contains("504")
                || msg.contains("timeout")
                || msg.contains("connection reset")
                || t instanceof java.util.concurrent.TimeoutException;
    }

    public GeminiClientService(WebClient.Builder webClientBuilder,
                               @Value("${app.gemini.base-url}") String baseUrl,
                               @Value("${app.gemini.api-key}") String apiKey) {
        this.apiKey = apiKey;
        // Dùng OS/JVM DNS resolver (DefaultAddressResolverGroup) thay vì Netty async DNS
        // để khắc phục triệt để lỗi "Failed to resolve 'generativelanguage.googleapis.com' [A(1), AAAA(28)]" trên Windows.
        HttpClient httpClient = HttpClient.create()
                .resolver(DefaultAddressResolverGroup.INSTANCE);
        this.webClient = webClientBuilder
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .baseUrl(baseUrl)
                .defaultHeader("Content-Type", "application/json")
                .build();
        log.info("[Gemini] Configured baseUrl={}, keyPrefix={}", baseUrl,
                apiKey != null && apiKey.length() > 8 ? apiKey.substring(0, 8) + "..." : "EMPTY");
    }

    /**
     * Gọi Gemini API với text prompt thông thường.
     * Cơ chế Retry (2 lần) và Timeout (120s).
     */
    public Mono<String> callGemini(String prompt) {
        return callGemini(prompt, 120, 2);
    }

    public Mono<String> callGemini(String prompt, int timeoutSeconds, int maxRetry) {
        return callGeminiInternal(prompt, timeoutSeconds, maxRetry, false);
    }

    /**
     * Gọi Gemini API với chế độ ép trả JSON chuẩn (responseMimeType = application/json),
     * nhanh hơn và ổn định hơn rõ rệt cho các tác vụ có cấu trúc (AI chia Sprint, chia Task).
     */
    public Mono<String> callGeminiJson(String prompt, int timeoutSeconds, int maxRetry) {
        return callGeminiInternal(prompt, timeoutSeconds, maxRetry, true);
    }

    private Mono<String> callGeminiInternal(String prompt, int timeoutSeconds, int maxRetry, boolean jsonMode) {
        String url = "/models/" + model + ":generateContent?key=" + apiKey;

        String requestBody;
        try {
            ObjectNode rootNode = objectMapper.createObjectNode();
            rootNode.putArray("contents")
                    .addObject()
                    .putArray("parts")
                    .addObject()
                    .put("text", prompt == null ? "" : prompt);
            if (jsonMode) {
                ObjectNode genCfg = rootNode.putObject("generationConfig");
                genCfg.put("responseMimeType", "application/json");
                genCfg.put("temperature", 0.2);
            }
            requestBody = objectMapper.writeValueAsString(rootNode);
        } catch (Exception e) {
            return Mono.error(new RuntimeException("Lỗi serialize JSON cho Gemini: " + e.getMessage()));
        }

        log.debug("[Gemini] Calling model={}, jsonMode={}, promptLen={}", model, jsonMode, prompt != null ? prompt.length() : 0);

        return webClient.post()
                .uri(url)
                .bodyValue(requestBody)
                .retrieve()
                .onStatus(status -> status.is4xxClientError() || status.is5xxServerError(),
                        response -> response.bodyToMono(String.class).flatMap(body -> {
                            log.error("[Gemini] HTTP {} error: {}", response.statusCode(), body);
                            return Mono.error(new RuntimeException(
                                    "Gemini API lỗi HTTP " + response.statusCode() + ": " + body));
                        }))
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .retryWhen(Retry.backoff(Math.max(0, maxRetry), Duration.ofSeconds(2))
                        .doBeforeRetry(sig -> log.warn("[Gemini] Retry #{} vì: {}",
                                sig.totalRetriesInARow() + 1, sig.failure().getMessage())))
                .onErrorResume(e -> {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    String errMsg = cause.getMessage() != null ? cause.getMessage() : e.getMessage();
                    log.error("[Gemini] Lỗi cuối cùng: {} - {}", cause.getClass().getSimpleName(), errMsg);
                    return Mono.error(new RuntimeException("Lỗi khi gọi Gemini API: " + errMsg));
                });
    }

    /**
     * Gọi Gemini Vision API — gửi danh sách ảnh Base64 + text prompt.
     * Dùng để OCR file PDF dạng hình ảnh (scan).
     * Gemini Vision hiểu bố cục 2D (2 cột, header/footer) tốt hơn OCR truyền thống đọc trái→phải.
     */
    public Mono<String> callGeminiVision(List<String> base64Images, String textPrompt) {
        String url = "/models/" + model + ":generateContent?key=" + apiKey;

        // Xây dựng mảng "parts": mỗi trang ảnh là một inline_data part, cuối là text prompt
        StringBuilder partsBuilder = new StringBuilder();
        for (String b64 : base64Images) {
            if (partsBuilder.length() > 0) partsBuilder.append(",");
            partsBuilder.append("{\"inline_data\": {\"mime_type\": \"image/png\", \"data\": \"")
                        .append(b64)
                        .append("\"}}");
        }
        // Thêm text prompt hướng dẫn cách đọc
        if (!base64Images.isEmpty()) partsBuilder.append(",");
        partsBuilder.append("{\"text\": \"").append(escapeJson(textPrompt)).append("\"}");

        String requestBody = "{\"contents\": [{\"parts\": [" + partsBuilder + "]}]}";

        log.info("[Gemini Vision] OCR {} trang PDF bằng Gemini Vision", base64Images.size());

        return webClient.post()
                .uri(url)
                .bodyValue(requestBody)
                .retrieve()
                .onStatus(status -> status.is4xxClientError() || status.is5xxServerError(),
                        response -> response.bodyToMono(String.class).flatMap(body -> {
                            log.error("[Gemini Vision] HTTP {} error: {}", response.statusCode(), body);
                            return Mono.error(new RuntimeException(
                                    "Gemini Vision API lỗi: " + response.statusCode() + " - " + body));
                        }))
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(180))
                .retryWhen(Retry.backoff(1, Duration.ofSeconds(10))
                        .doBeforeRetry(sig -> log.warn("[Gemini Vision] Retry #{} vì: {}",
                                sig.totalRetriesInARow() + 1, sig.failure().getMessage())))
                .onErrorResume(e -> {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    String errMsg = cause.getMessage() != null ? cause.getMessage() : e.getMessage();
                    log.error("[Gemini Vision] Lỗi OCR: {}", errMsg);
                    return Mono.error(new RuntimeException("Lỗi Gemini Vision OCR: " + errMsg));
                });
    }

    /**
     * Trích xuất text từ response JSON của Gemini (cả text và vision đều cùng format).
     */
    public String extractTextFromGeminiResponse(String rawResponse) {
        if (rawResponse == null) return "";
        try {
            JsonNode root = objectMapper.readTree(rawResponse);
            if (root.has("candidates") && root.get("candidates").isArray() && root.get("candidates").size() > 0) {
                JsonNode content = root.get("candidates").get(0).get("content");
                if (content != null && content.has("parts") && content.get("parts").isArray()
                        && content.get("parts").size() > 0) {
                    // Gemini có thể chia một câu trả lời thành nhiều text part, phải ghép đủ (bỏ qua thought part)
                    String fallbackThought = null;
                    StringBuilder answer = new StringBuilder();
                    for (JsonNode part : content.get("parts")) {
                        if (part.has("text")) {
                            if (part.path("thought").asBoolean(false)) {
                                if (fallbackThought == null) fallbackThought = part.get("text").asText("").trim();
                                continue;
                            }
                            answer.append(part.get("text").asText(""));
                        }
                    }
                    if (!answer.toString().isBlank()) return answer.toString().trim();
                    if (fallbackThought != null) return fallbackThought;
                    return ""; // Không có text part (ví dụ: chỉ có functionCall)
                }
            }
        } catch (Exception e) {
            log.warn("[Gemini] Không parse được response JSON, trả nguyên chuỗi: {}", e.getMessage());
        }
        return rawResponse.trim();
    }

    /**
     * Tương tác nhiều lượt (multi-turn) với Gemini, hỗ trợ System Prompt, Function Calling,
     * chuỗi model dự phòng (model fallback) và cơ chế ngắt mạch nhanh (fast-fail cooldown)
     * để Chatbot / @AI-pv / @AI-pl không bị treo khi Gemini API gặp sự cố hoặc hết quota.
     */
    public Mono<String> callGeminiChat(String systemPrompt, List<com.hrm.ai.entity.ChatMessage> history, JsonNode tools) {
        if (!isConfigured()) {
            return Mono.error(new RuntimeException("GEMINI_NOT_CONFIGURED: Chưa cấu hình GEMINI_API_KEY."));
        }
        if (isChatInCooldown()) {
            return Mono.error(new RuntimeException("GEMINI_COOLDOWN: " + lastUnavailableReason.get()));
        }

        ObjectNode requestBodyNode = objectMapper.createObjectNode();

        // System Instruction
        if (systemPrompt != null && !systemPrompt.isEmpty()) {
            ObjectNode sysInstNode = requestBodyNode.putObject("system_instruction");
            sysInstNode.putArray("parts").addObject().put("text", systemPrompt);
        }

        // Contents (History) - Đảm bảo tính luân phiên của role (user -> model -> user) và bỏ qua nội dung rỗng
        var contentsArray = requestBodyNode.putArray("contents");
        String lastRole = null;
        ObjectNode lastMsgNode = null;

        if (history != null) {
            for (var msg : history) {
                if (msg == null || msg.getContent() == null || msg.getContent().isBlank()) {
                    continue;
                }
                String rawRole = msg.getRole() != null ? msg.getRole() : "user";
                String role = rawRole.equals("assistant") || rawRole.equals("model") ? "model" : "user";

                // Gemini yêu cầu lượt đầu tiên trong contents phải là "user"
                if (contentsArray.isEmpty() && !"user".equals(role)) {
                    continue;
                }

                if (role.equals(lastRole) && lastMsgNode != null) {
                    lastMsgNode.withArray("parts").addObject().put("text", "\n\n" + msg.getContent());
                } else {
                    ObjectNode msgNode = contentsArray.addObject();
                    msgNode.put("role", role);
                    msgNode.putArray("parts").addObject().put("text", msg.getContent());

                    lastRole = role;
                    lastMsgNode = msgNode;
                }
            }
        }

        if (contentsArray.isEmpty()) {
            return Mono.error(new RuntimeException("GEMINI_EMPTY_HISTORY: Không có nội dung hội thoại để gửi."));
        }

        // Tools (Function Calling)
        if (tools != null && tools.isArray() && tools.size() > 0) {
            requestBodyNode.set("tools", tools);
        }

        final String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(requestBodyNode);
        } catch (Exception e) {
            return Mono.error(new RuntimeException("Lỗi serialize JSON cho Gemini chat: " + e.getMessage()));
        }

        List<String> candidates = resolveChatCandidateModels();
        // Giới hạn tối đa 3 model ứng viên trong 1 lượt chat tương tác để đảm bảo phản hồi nhanh
        List<String> modelsToTry = candidates.size() > 3 ? candidates.subList(0, 3) : candidates;
        return tryChatWithModels(modelsToTry, 0, requestBody, history != null ? history.size() : 0, tools != null);
    }

    private Mono<String> tryChatWithModels(List<String> models, int index, String requestBody, int historySize, boolean hasTools) {
        String targetModel = models.get(index);
        String url = "/models/" + targetModel + ":generateContent?key=" + apiKey;
        Duration timeout = index == 0 ? Duration.ofSeconds(18) : Duration.ofSeconds(12);

        log.info("[Gemini Chat] Gọi model={} ({}/{}), historySize={}, có tools={}",
                targetModel, index + 1, models.size(), historySize, hasTools);

        return webClient.post()
                .uri(url)
                .bodyValue(requestBody)
                .retrieve()
                .onStatus(status -> status.is4xxClientError() || status.is5xxServerError(),
                        response -> response.bodyToMono(String.class).defaultIfEmpty("").flatMap(body -> {
                            String compactBody = body.length() > 300 ? body.substring(0, 300) + "..." : body;
                            log.warn("[Gemini Chat] model={} HTTP {} error: {}", targetModel, response.statusCode(), compactBody);
                            return Mono.error(new RuntimeException(
                                    "Gemini Chat lỗi HTTP " + response.statusCode() + ": " + compactBody));
                        }))
                .bodyToMono(String.class)
                .timeout(timeout)
                .retryWhen(Retry.backoff(1, Duration.ofSeconds(1))
                        // Hết hạn mức thì chuyển ngay sang model dự phòng, gọi lại cùng model chỉ tốn thêm lượt.
                        .filter(t -> isTransientError(t)
                                && !(index + 1 < models.size() && isQuotaError(t.getMessage())))
                        .doBeforeRetry(sig -> log.warn("[Gemini Chat] model={} tạm bận, thử lại nhanh lần 1: {}",
                                targetModel, sig.failure().getMessage())))
                .doOnSuccess(resp -> resetCooldown())
                .onErrorResume(e -> {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    String errMsg = cause.getMessage() != null ? cause.getMessage() : e.getMessage();

                    if (isPermanentAuthOrConfigError(errMsg)) {
                        chatUnavailableUntilMs.set(System.currentTimeMillis() + COOLDOWN_AUTH_OR_CONFIG_MS);
                        lastUnavailableReason.set("API Key Google Gemini không hợp lệ hoặc không có quyền truy cập");
                        log.error("[Gemini Chat] Ngắt mạch 2 phút do lỗi xác thực API Key: {}", errMsg);
                        return Mono.error(new RuntimeException("Lỗi xác thực Gemini API: " + errMsg));
                    }

                    if (index + 1 < models.size() && isModelNotFoundOrQuotaError(errMsg)) {
                        log.warn("[Gemini Chat] model={} không khả dụng ({}), chuyển sang model dự phòng {}",
                                targetModel, errMsg, models.get(index + 1));
                        return tryChatWithModels(models, index + 1, requestBody, historySize, hasTools);
                    }

                    if (errMsg != null && (errMsg.contains("429") || errMsg.toLowerCase(Locale.ROOT).contains("quota")
                            || errMsg.toLowerCase(Locale.ROOT).contains("resource_exhausted"))) {
                        chatUnavailableUntilMs.set(System.currentTimeMillis() + COOLDOWN_QUOTA_MS);
                        lastUnavailableReason.set("Google Gemini API tạm hết hạn mức (429 Quota)");
                    }

                    log.error("[Gemini Chat] Thất bại trên model={}: {}", targetModel, errMsg);
                    return Mono.error(new RuntimeException("Lỗi khi gọi Gemini API Chat: " + errMsg));
                });
    }

    private String escapeJson(String input) {
        if (input == null) return "";
        return input.replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\b", "\\b")
                    .replace("\f", "\\f")
                    .replace("\n", "\\n")
                    .replace("\r", "\\r")
                    .replace("\t", "\\t");
    }

    /**
     * Gọi Gemini API với raw JSON body (dùng cho group chat AI).
     */
    public String generateContent(String jsonBody) {
        String url = "/models/" + model + ":generateContent?key=" + apiKey;

        return webClient.post()
                .uri(url)
                .bodyValue(jsonBody)
                .retrieve()
                .onStatus(status -> status.is4xxClientError() || status.is5xxServerError(),
                        response -> response.bodyToMono(String.class).flatMap(body -> {
                            log.error("[Gemini generateContent] HTTP {} error: {}", response.statusCode(), body);
                            return Mono.error(new RuntimeException(
                                    "Gemini API lỗi HTTP " + response.statusCode() + ": " + body));
                        }))
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(120))
                .retryWhen(Retry.backoff(2, Duration.ofSeconds(5)))
                .block();
    }

    /**
     * Gọi Gemini Embedding API để lấy vector ngữ nghĩa (Semantic Embedding).
     * Fail-fast trong 6 giây (không retry lặp lâu) để không làm treo Chatbot khi Gemini gián đoạn.
     */
    public String getEmbedding(String text) {
        if (!isConfigured() || isChatInCooldown() || text == null || text.isBlank()) {
            return null;
        }
        String url = "/models/gemini-embedding-2:embedContent?key=" + apiKey;

        String requestBody = """
            {
              "model": "models/gemini-embedding-2",
              "content": {
                "parts": [{"text": "%s"}]
              }
            }
            """.formatted(escapeJson(text));

        log.debug("[Gemini] Gọi Embedding model, textLen={}", text.length());

        try {
            String rawResponse = webClient.post()
                    .uri(url)
                    .bodyValue(requestBody)
                    .retrieve()
                    .onStatus(status -> status.is4xxClientError() || status.is5xxServerError(),
                            response -> response.bodyToMono(String.class).defaultIfEmpty("").flatMap(body -> {
                                log.warn("[Gemini Embedding] HTTP {} error: {}", response.statusCode(),
                                        body.length() > 200 ? body.substring(0, 200) : body);
                                return Mono.error(new RuntimeException(
                                        "Gemini Embedding lỗi HTTP " + response.statusCode()));
                            }))
                    .bodyToMono(String.class)
                    .timeout(Duration.ofSeconds(6))
                    .block();

            JsonNode root = objectMapper.readTree(rawResponse);
            if (root.has("embedding") && root.get("embedding").has("values")) {
                return root.get("embedding").get("values").toString(); // Trả về chuỗi JSON "[0.12, -0.34, ...]"
            }
        } catch (Exception e) {
            log.warn("[Gemini Embedding] Không lấy được vector embedding, chuyển sang so khớp cục bộ: {}", e.getMessage());
        }
        return null;
    }
}
