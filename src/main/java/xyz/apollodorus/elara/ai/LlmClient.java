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

/**
 * Dual-model OpenAI-compatible HTTP/1.1 client:
 * <ul>
 *   <li>{@link #complete} — strictly uses primary conversation/roleplay model ({@code llm.model}); never degrades
 *       roleplay quality to {@code fastModel}.</li>
 *   <li>{@link #completeFast} — lightweight decision model ({@code llm.fastModel} -> fallback {@code llm.model})
 *       for autonomous play-together decisions, Mem0 RAG fact extraction &amp; memory compression.</li>
 *   <li>Automatically detects degraded gateway fallback models (e.g. {@code ministral-3-3b}) in HTTP 200
 *       responses and keeps retrying on the requested model until a valid model responds (default up to 20 retries),
 *       plus retries transient HTTP 5xx/429 responses.</li>
 * </ul>
 */
public final class LlmClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/llm");
    private static final Gson GSON = new Gson();
    private static final JsonObject REJECTED_MODEL_SENTINEL = new JsonObject();
    private static final JsonObject TRANSIENT_HTTP_SENTINEL = new JsonObject();

    private final HttpClient http = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    public boolean isConfigured() {
        ElaraConfig.Llm cfg = ConfigManager.get().llm;
        return cfg.baseURL != null && !cfg.baseURL.isBlank()
            && cfg.model != null && !cfg.model.isBlank();
    }

    /** Primary roleplay/chat completion — strictly uses {@code llm.model}, retrying until non-rejected model replies. */
    public JsonObject complete(JsonArray messages, JsonArray tools) {
        ElaraConfig.Llm cfg = ConfigManager.get().llm;
        return completeWithModel(cfg, cfg.model, cfg.temperature, cfg.requestTimeoutSeconds, messages, tools);
    }

    /** Lightweight fast-model completion for CompanionPlanner, Mem0 RAG extraction, and memory compaction. */
    public JsonObject completeFast(JsonArray messages, JsonArray tools, double temperature) {
        ElaraConfig.Llm cfg = ConfigManager.get().llm;
        int timeout = Math.max(8, Math.min(25, cfg.requestTimeoutSeconds));
        return completeWithModel(cfg, cfg.effectiveFastModel(), temperature, timeout, messages, tools);
    }

    public JsonObject completeFast(JsonArray messages, double temperature) {
        return completeFast(messages, null, temperature);
    }

    private JsonObject completeWithModel(ElaraConfig.Llm cfg, String model, double temperature,
                                         int timeoutSeconds, JsonArray messages, JsonArray tools) {
        if (cfg.baseURL == null || cfg.baseURL.isBlank() || model == null || model.isBlank()) {
            return null;
        }
        String reqModel = model.trim();
        boolean hasTools = tools != null && !tools.isEmpty();

        int maxRejectedRetries = Math.max(12, cfg.rejectedModelMaxRetries);
        JsonObject result = sendUntilValid(cfg, reqModel, temperature, timeoutSeconds, messages, tools, maxRejectedRetries);
        if (result != null) return result;

        if (hasTools) {
            LOGGER.warn("[elara] tools request failed on {}; retrying without tools", reqModel);
            return sendUntilValid(cfg, reqModel, temperature, timeoutSeconds, messages, null, maxRejectedRetries);
        }
        return null;
    }

    /**
     * Retries persistently whenever the gateway returns a rejected degraded model (e.g. {@code ministral-3-3b})
     * until a valid primary model responds, and also retries transient HTTP 5xx/429 glitches (up to 3 times).
     */
    private JsonObject sendUntilValid(ElaraConfig.Llm cfg, String model, double temperature,
                                      int timeoutSeconds, JsonArray messages, JsonArray tools,
                                      int maxRejectedRetries) {
        int rejectedCount = 0;
        int transientCount = 0;
        while (true) {
            JsonObject res = sendOnce(cfg, model, temperature, timeoutSeconds, messages, tools);
            if (res == REJECTED_MODEL_SENTINEL) {
                rejectedCount++;
                if (rejectedCount > maxRejectedRetries) {
                    LOGGER.warn("[elara] LLM request on '{}' aborted after {} consecutive rejected-model responses", model, rejectedCount);
                    return null;
                }
                long sleepMs = Math.min(600L, 250L + rejectedCount * 50L);
                LOGGER.warn("[elara] retrying '{}' after degraded fallback model ({}/{}, sleep {}ms)",
                    model, rejectedCount, maxRejectedRetries, sleepMs);
                if (!sleepQuietly(sleepMs)) return null;
                continue;
            }
            if (res == TRANSIENT_HTTP_SENTINEL) {
                transientCount++;
                if (transientCount > 3) {
                    LOGGER.warn("[elara] LLM request on '{}' aborted after {} transient HTTP 5xx/429 responses", model, transientCount);
                    return null;
                }
                long sleepMs = 600L * transientCount;
                LOGGER.warn("[elara] retrying '{}' after transient HTTP error ({}/3, sleep {}ms)", model, transientCount, sleepMs);
                if (!sleepQuietly(sleepMs)) return null;
                continue;
            }
            return res;
        }
    }

    private static boolean sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return false;
        }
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
            int status = resp.statusCode();
            if (status / 100 != 2) {
                LOGGER.warn("[elara] LLM HTTP {} (model={}, msgs={}, tools={}): {}",
                    status, model, messages.size(), withTools, abbreviate(resp.body()));
                if (status == 429 || status == 500 || status == 502 || status == 503 || status == 504) {
                    return TRANSIENT_HTTP_SENTINEL;
                }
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
            if (reqNorm.equals(bad)) continue;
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
