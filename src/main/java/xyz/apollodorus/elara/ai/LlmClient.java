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

/**
 * Dual-model OpenAI-compatible HTTP/1.1 client:
 * <ul>
 *   <li>{@link #complete} — primary conversation/roleplay model ({@code llm.model})</li>
 *   <li>{@link #completeFast} — fast/lightweight model ({@code llm.fastModel} -> fallback {@code llm.model})
 *       for autonomous play-together decisions &amp; memory compression</li>
 * </ul>
 */
public final class LlmClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/llm");
    private static final Gson GSON = new Gson();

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

    private JsonObject completeWithModel(ElaraConfig.Llm cfg, String model, double temperature,
                                         int timeoutSeconds, JsonArray messages, JsonArray tools) {
        if (cfg.baseURL == null || cfg.baseURL.isBlank() || model == null || model.isBlank()) {
            return null;
        }
        JsonObject result = sendOnce(cfg, model.trim(), temperature, timeoutSeconds, messages, tools);
        if (result == null && tools != null && !tools.isEmpty()) {
            LOGGER.warn("[elara] tools request failed on {}; retrying once without tools", model);
            result = sendOnce(cfg, model.trim(), temperature, timeoutSeconds, messages, null);
        }
        return result;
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
            JsonArray choices = root == null ? null : root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) return null;
            return choices.get(0).getAsJsonObject().getAsJsonObject("message");
        } catch (Exception e) {
            LOGGER.warn("[elara] LLM request failed (model={}): {}", model, e.toString());
            return null;
        }
    }

    private static String trimTrailingSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    private static String abbreviate(String s) {
        return s == null ? "" : (s.length() > 300 ? s.substring(0, 300) + "..." : s);
    }
}
