package xyz.apollodorus.elara.ai;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dual-model OpenAI-compatible HTTP/1.1 client:
 * <ul>
 *   <li>{@link #complete} — primary conversation/roleplay model ({@code llm.model})</li>
 *   <li>{@link #completeFast} — fast/lightweight model ({@code llm.fastModel} -> fallback {@code llm.model})
 *       for autonomous play-together decisions, Mem0 RAG fact extraction &amp; memory compression</li>
 *   <li>Automatically detects degraded gateway fallback models (e.g. {@code ministral-3-3b}) in HTTP 200
 *       responses, treats them as failures, and retries automatically.</li>
 * </ul>
 */
public final class LlmClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/llm");
    private static final Gson GSON = new Gson();
    private static final JsonObject REJECTED_MODEL_SENTINEL = new JsonObject();
    private static final long TOOLS_DEGRADED_COOLDOWN_MS = 10 * 60_000L; // 10 minutes
    /** Tracks models whose gateway silently degrades OpenAI tool-calling requests to a rejected fallback model. */
    private final Map<String, Long> toolsDegradedUntilMs = new ConcurrentHashMap<>();

    private final HttpClient http = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    public boolean isConfigured() {
        ElaraConfig.Llm cfg = ConfigManager.get().llm;
        return cfg.baseURL != null && !cfg.baseURL.isBlank()
            && cfg.model != null && !cfg.model.isBlank();
    }

    public JsonObject complete(JsonArray messages, JsonArray tools) {
        ElaraConfig.Llm cfg = ConfigManager.get().llm;
        return completeWithModel(cfg, cfg.model, cfg.temperature, cfg.requestTimeoutSeconds, messages, tools);
    }

    public JsonObject completeFast(JsonArray messages, JsonArray tools, double temperature) {
        ElaraConfig.Llm cfg = ConfigManager.get().llm;
        int timeout = Math.max(8, Math.min(20, cfg.requestTimeoutSeconds));
        return completeWithModel(cfg, cfg.effectiveFastModel(), temperature, timeout, messages, tools);
    }

    public JsonObject completeFast(JsonArray messages, double temperature) {
        return completeFast(messages, null, temperature);
    }

    public boolean isToolsDegradedForPrimary() {
        ElaraConfig.Llm cfg = ConfigManager.get().llm;
        if (cfg.model == null || cfg.model.isBlank()) return false;
        return System.currentTimeMillis() < toolsDegradedUntilMs.getOrDefault(cfg.model.trim().toLowerCase(Locale.ROOT), 0L);
    }

    public boolean hasDistinctFastModel() {
        ElaraConfig.Llm cfg = ConfigManager.get().llm;
        String mainM = cfg.model == null ? "" : cfg.model.trim();
        String fastM = cfg.effectiveFastModel();
        return !fastM.isBlank() && !fastM.equalsIgnoreCase(mainM);
    }

    private JsonObject completeWithModel(ElaraConfig.Llm cfg, String model, double temperature,
                                         int timeoutSeconds, JsonArray messages, JsonArray tools) {
        if (cfg.baseURL == null || cfg.baseURL.isBlank() || model == null || model.isBlank()) {
            return null;
        }
        String reqModel = model.trim();
        String normKey = reqModel.toLowerCase(Locale.ROOT);
        boolean hasTools = tools != null && !tools.isEmpty();

        // If this model's gateway recently degraded tool-calling requests to a rejected fallback model (e.g. ministral-3-3b),
        // skip straight to a clean non-tool request so conversation stays fast and reliable!
        if (hasTools && System.currentTimeMillis() < toolsDegradedUntilMs.getOrDefault(normKey, 0L)) {
            JsonObject noToolRes = sendWithRejectedModelRetry(cfg, reqModel, temperature, timeoutSeconds, messages, null, Math.max(2, cfg.rejectedModelMaxRetries));
            return noToolRes == REJECTED_MODEL_SENTINEL ? null : noToolRes;
        }

        // Cap retries with tools to at most 1 retry (2 total attempts) so gateway tool-rejection falls back quickly
        int toolRetries = hasTools ? Math.min(1, Math.max(0, cfg.rejectedModelMaxRetries)) : Math.max(0, cfg.rejectedModelMaxRetries);
        JsonObject result = sendWithRejectedModelRetry(cfg, reqModel, temperature, timeoutSeconds, messages, tools, toolRetries);

        if (result == REJECTED_MODEL_SENTINEL && hasTools) {
            LOGGER.warn("[elara] model '{}' degraded to rejected fallback on tool request; caching tools-bypass and retrying without tools", reqModel);
            toolsDegradedUntilMs.put(normKey, System.currentTimeMillis() + TOOLS_DEGRADED_COOLDOWN_MS);
            result = sendWithRejectedModelRetry(cfg, reqModel, temperature, timeoutSeconds, messages, null, Math.max(2, cfg.rejectedModelMaxRetries));
        }
        if (result == REJECTED_MODEL_SENTINEL) {
            return null;
        }
        if (result == null && hasTools) {
            LOGGER.warn("[elara] tools request failed on {}; retrying once without tools", reqModel);
            result = sendWithRejectedModelRetry(cfg, reqModel, temperature, timeoutSeconds, messages, null, Math.max(1, cfg.rejectedModelMaxRetries));
            if (result == REJECTED_MODEL_SENTINEL) return null;
        }
        return result;
    }

    private JsonObject sendWithRejectedModelRetry(ElaraConfig.Llm cfg, String model, double temperature,
                                                  int timeoutSeconds, JsonArray messages, JsonArray tools, int maxRetries) {
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            JsonObject res = sendOnce(cfg, model, temperature, timeoutSeconds, messages, tools);
            if (res != REJECTED_MODEL_SENTINEL) {
                return res;
            }
            if (attempt < maxRetries) {
                long sleepMs = 350L * (attempt + 1);
                LOGGER.warn("[elara] retrying LLM request after degraded fallback model (attempt {}/{}, sleep {}ms)",
                    attempt + 1, maxRetries, sleepMs);
                try {
                    Thread.sleep(sleepMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return REJECTED_MODEL_SENTINEL;
                }
            }
        }
        LOGGER.warn("[elara] LLM request aborted after {} retries: gateway kept returning rejected fallback model", maxRetries);
        return REJECTED_MODEL_SENTINEL;
    }

    private JsonObject sendOnce(ElaraConfig.Llm cfg, String model, double temperature,
                                int timeoutSeconds, JsonArray messages, JsonArray tools) {
        boolean withTools = tools != null && !tools.isEmpty();
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.add("messages", messages);
        body.addProperty("temperature", temperature);
        if (withTools) {
            body.add("tools", tools);
            body.addProperty("tool_choice", "auto");
        }
        String url = trimTrailingSlash(cfg.baseURL.trim()) + "/chat/completions";
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(Math.max(5, timeoutSeconds)))
                .header("Content-Type", "application/json");
            if (cfg.apiKey != null && !cfg.apiKey.isBlank()) {
                rb.header("Authorization", "Bearer " + cfg.apiKey.trim());
            }
            HttpResponse<String> resp = http.send(
                rb.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() / 100 != 2) {
                LOGGER.warn("[elara] LLM HTTP {} (model={}, msgs={}, tools={}): {}",
                    resp.statusCode(), model, messages.size(), withTools, abbreviate(resp.body()));
                return null;
            }
            JsonObject root = GSON.fromJson(resp.body(), JsonObject.class);
            if (root == null) return null;

            String respModel = (root.has("model") && root.get("model").isJsonPrimitive())
                ? root.get("model").getAsString() : "";
            if (isRejectedResponseModel(cfg, model, respModel)) {
                LOGGER.warn("[elara] LLM response used rejected degraded model '{}' (requested '{}')", respModel, model);
                return REJECTED_MODEL_SENTINEL;
            }

            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) return null;
            return choices.get(0).getAsJsonObject().getAsJsonObject("message");
        } catch (Exception e) {
            LOGGER.warn("[elara] LLM request failed (model={}): {}", model, e.toString());
            return null;
        }
    }

    static boolean isRejectedResponseModel(ElaraConfig.Llm cfg, String requestedModel, String responseModel) {
        if (cfg == null || responseModel == null || responseModel.isBlank()) return false;
        List<String> rejected = cfg.rejectedResponseModels;
        if (rejected == null || rejected.isEmpty()) return false;
        String respNorm = responseModel.trim().toLowerCase(Locale.ROOT);
        String reqNorm = requestedModel == null ? "" : requestedModel.trim().toLowerCase(Locale.ROOT);
        for (String item : rejected) {
            if (item == null || item.isBlank()) continue;
            String bad = item.trim().toLowerCase(Locale.ROOT);
            if (reqNorm.equals(bad)) continue; // user explicitly configured this exact model
            if (respNorm.equals(bad) || respNorm.contains(bad)) {
                return true;
            }
        }
        return false;
    }

    private static String trimTrailingSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    private static String abbreviate(String s) {
        return s == null ? "" : (s.length() > 300 ? s.substring(0, 300) + "..." : s);
    }
}
