package xyz.apollodorus.elara.client.tts;

import com.google.gson.Gson;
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
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Breeze TTS client (POST /tts JSON -> WAV playback via Java Sound). */
public final class TtsClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/tts");
    private static final Gson GSON = new Gson();

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build();

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "elara-tts");
        t.setDaemon(true);
        return t;
    });

    private TtsClient() {}

    public static void speak(String text, boolean formTwo) {
        ElaraConfig.Tts cfg = ConfigManager.get().tts;
        if (!cfg.enabled || text == null || text.isBlank()) return;
        if (cfg.url == null || (!cfg.url.startsWith("http://") && !cfg.url.startsWith("https://"))) return;

        String cleaned = cleanForSpeech(text);
        if (cleaned.isBlank()) return;

        EXEC.submit(() -> {
            try {
                String endpoint = resolveEndpoint(cfg.url);
                JsonObject payload = buildPayload(cfg, cleaned, formTwo);
                HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(Math.max(5, cfg.requestTimeoutSeconds)))
                    .header("Content-Type", "application/json; charset=utf-8");
                if (cfg.apiKey != null && !cfg.apiKey.isBlank()) {
                    String k = cfg.apiKey.trim();
                    rb.header("Authorization", "Bearer " + k);
                    rb.header("X-API-Key", k);
                }
                HttpResponse<byte[]> resp = HTTP.send(
                    rb.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
                if (resp.statusCode() / 100 == 2 && resp.body() != null && resp.body().length > 44) {
                    AudioPlayback.play(resp.body());
                } else {
                    LOGGER.warn("[elara] Breeze TTS HTTP {} (endpoint={})", resp.statusCode(), endpoint);
                }
            } catch (Exception e) {
                LOGGER.warn("[elara] Breeze TTS failed: {}", e.toString());
            }
        });
    }

    private static String resolveEndpoint(String rawUrl) {
        String u = rawUrl.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (u.endsWith("/tts") || u.endsWith("/speech")) return u;
        return u + "/tts";
    }

    private static JsonObject buildPayload(ElaraConfig.Tts cfg, String text, boolean formTwo) {
        JsonObject body = new JsonObject();
        body.addProperty("text", text);
        if (cfg.speaker != null && !cfg.speaker.isBlank()) {
            body.addProperty("speaker", cfg.speaker.trim());
        }
        String fmt = (cfg.outputFormat != null && !cfg.outputFormat.isBlank()) ? cfg.outputFormat.trim() : "wav";
        body.addProperty("output_format", fmt);
        body.addProperty("speed", cfg.speed > 0.0 ? cfg.speed : 1.0);
        body.addProperty("volume", cfg.volume > 0.0 ? cfg.volume : 1.0);
        String instruction = (cfg.instruction != null && !cfg.instruction.isBlank())
            ? cfg.instruction.trim()
            : (formTwo ? "语速稍快、认真清亮" : "甜俏轻快、自然灵动少女感");
        if (!instruction.isBlank()) body.addProperty("instruction", instruction);
        if (cfg.extraParams != null) {
            for (Map.Entry<String, String> e : cfg.extraParams.entrySet()) {
                if (e.getKey() != null && !e.getKey().isBlank() && e.getValue() != null) {
                    body.addProperty(e.getKey().trim(), e.getValue());
                }
            }
        }
        return body;
    }

    private static String cleanForSpeech(String text) {
        String s = text
            .replaceAll("（[^）]{1,30}）", " ")
            .replaceAll("\\([^\\)]{1,30}\\)", " ")
            .replaceAll("[♪♡★☆✧✦~～]+", " ")
            .replaceAll("\\s+", " ")
            .trim();
        return s.isBlank() ? text.trim() : s;
    }
}
