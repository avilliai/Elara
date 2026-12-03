package xyz.apollodorus.elara.ai;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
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
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dual-provider vector embedding client modeled after Eridanus {@code rag_memory.py}:
 * <ul>
 *   <li><b>{@code cloudflare}</b>: Cloudflare Workers AI
 *       {@code POST https://api.cloudflare.com/client/v4/accounts/{account_id}/ai/run/{model}}
 *       with {@code Authorization: Bearer {api_token}} and {@code {"text": [...]}} (default {@code @cf/baai/bge-m3}).</li>
 *   <li><b>{@code openai}</b>: OpenAI-compatible {@code POST {baseUrl}/embeddings}
 *       with {@code {"model": ..., "input": [...]}} sorted by response {@code index}.</li>
 * </ul>
 * Performs strict finite-value validation, L2 unit-vector normalization, SHA-256 namespace isolation
 * across providers/models, automatic context-overflow half-batch splitting, and short-TTL query vector caching.
 */
public final class EmbeddingClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/rag-embed");
    private static final Gson GSON = new Gson();
    private static final long QUERY_CACHE_TTL_MS = 120_000L;
    private static final int QUERY_CACHE_MAX = 128;

    private final HttpClient http = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    private final Map<String, CachedVector> queryCache = new ConcurrentHashMap<>();

    private record CachedVector(float[] vector, long expiresAtMs) {}

    public String activeProvider() {
        ElaraConfig.Rag rag = ConfigManager.get().rag;
        String p = rag == null || rag.provider == null ? "cloudflare" : rag.provider.trim().toLowerCase(Locale.ROOT);
        return "openai".equals(p) ? "openai" : "cloudflare";
    }

    public boolean isConfigured() {
        ElaraConfig cfg = ConfigManager.get();
        ElaraConfig.Rag rag = cfg.rag;
        if (rag == null || !rag.enabled) return false;
        if ("openai".equals(activeProvider())) {
            String base = effectiveOpenAiBaseUrl(cfg);
            String model = rag.openaiModel == null ? "" : rag.openaiModel.trim();
            return !base.isBlank() && !model.isBlank();
        }
        String acc = rag.cloudflareAccountId == null ? "" : rag.cloudflareAccountId.trim();
        String tok = rag.cloudflareApiToken == null ? "" : rag.cloudflareApiToken.trim();
        String model = rag.cloudflareModel == null ? "" : rag.cloudflareModel.trim();
        return !acc.isBlank() && !tok.isBlank() && !model.isBlank();
    }

    /** Stable 16-hex namespace tying stored vectors strictly to (provider, endpoint/account, model). */
    public String namespaceKey() {
        ElaraConfig cfg = ConfigManager.get();
        ElaraConfig.Rag rag = cfg.rag;
        String prov = activeProvider();
        String seed;
        if ("openai".equals(prov)) {
            String base = trimTrailingSlash(effectiveOpenAiBaseUrl(cfg)).toLowerCase(Locale.ROOT);
            String model = rag.openaiModel == null ? "" : rag.openaiModel.trim().toLowerCase(Locale.ROOT);
            seed = "openai|" + base + "|" + model;
        } else {
            String acc = rag.cloudflareAccountId == null ? "" : rag.cloudflareAccountId.trim().toLowerCase(Locale.ROOT);
            String model = rag.cloudflareModel == null ? "" : rag.cloudflareModel.trim().toLowerCase(Locale.ROOT);
            seed = "cloudflare|" + acc + "|" + model;
        }
        return sha256Hex16(seed);
    }

    public String activeModelLabel() {
        ElaraConfig.Rag rag = ConfigManager.get().rag;
        if ("openai".equals(activeProvider())) {
            return rag.openaiModel == null ? "" : rag.openaiModel.trim();
        }
        return rag.cloudflareModel == null ? "" : rag.cloudflareModel.trim();
    }

    /** Embeds a single search query with optional queryInstruction + 120s TTL cache. Returns null on failure. */
    public float[] embedQuery(String queryText) {
        if (queryText == null || queryText.isBlank() || !isConfigured()) return null;
        String ns = namespaceKey();
        String normQuery = queryText.trim();
        String cacheKey = ns + "|" + normQuery;
        long now = System.currentTimeMillis();
        CachedVector cached = queryCache.get(cacheKey);
        if (cached != null && cached.expiresAtMs > now) {
            return cached.vector;
        }

        ElaraConfig.Rag rag = ConfigManager.get().rag;
        String instruction = "openai".equals(activeProvider())
            ? safeTrim(rag.openaiQueryInstruction)
            : safeTrim(rag.cloudflareQueryInstruction);
        String payloadText = instruction.isBlank() ? normQuery : (instruction + ": " + normQuery);

        List<float[]> vecs = embedBatch(List.of(payloadText));
        if (vecs == null || vecs.isEmpty() || vecs.get(0) == null) return null;

        if (queryCache.size() >= QUERY_CACHE_MAX) {
            queryCache.entrySet().removeIf(e -> e.getValue().expiresAtMs <= now);
            if (queryCache.size() >= QUERY_CACHE_MAX) queryCache.clear();
        }
        queryCache.put(cacheKey, new CachedVector(vecs.get(0), now + QUERY_CACHE_TTL_MS));
        return vecs.get(0);
    }

    /** Embeds document/memory texts (without query instruction). Returns list aligned 1:1 with input (null entries on failure). */
    public List<float[]> embedDocuments(List<String> texts) {
        if (texts == null || texts.isEmpty() || !isConfigured()) return List.of();
        return embedBatch(texts);
    }

    private List<float[]> embedBatch(List<String> texts) {
        ElaraConfig cfg = ConfigManager.get();
        try {
            return embedRecursive(cfg, texts, 0);
        } catch (Exception e) {
            LOGGER.warn("[elara] embedding batch failed (provider={}): {}", activeProvider(), e.toString());
            return null;
        }
    }

    private List<float[]> embedRecursive(ElaraConfig cfg, List<String> texts, int depth) throws Exception {
        if (texts.isEmpty()) return List.of();
        try {
            return "openai".equals(activeProvider())
                ? requestOpenAi(cfg, texts)
                : requestCloudflare(cfg, texts);
        } catch (ContextOverflowException overflow) {
            if (texts.size() > 1 && depth < 5) {
                int mid = texts.size() / 2;
                List<float[]> left = embedRecursive(cfg, texts.subList(0, mid), depth + 1);
                List<float[]> right = embedRecursive(cfg, texts.subList(mid, texts.size()), depth + 1);
                List<float[]> merged = new ArrayList<>(texts.size());
                merged.addAll(left);
                merged.addAll(right);
                return merged;
            }
            if (texts.size() == 1 && depth < 3) {
                String single = texts.get(0);
                if (single.length() > 120) {
                    String shorter = single.substring(0, (int) (single.length() * 0.72));
                    return embedRecursive(cfg, List.of(shorter), depth + 1);
                }
            }
            throw overflow;
        }
    }

    private List<float[]> requestCloudflare(ElaraConfig cfg, List<String> texts) throws Exception {
        ElaraConfig.Rag rag = cfg.rag;
        String accountId = safeTrim(rag.cloudflareAccountId);
        String token = safeTrim(rag.cloudflareApiToken);
        String model = safeTrim(rag.cloudflareModel);
        if (model.startsWith("/")) model = model.substring(1);

        String url = "https://api.cloudflare.com/client/v4/accounts/" + accountId + "/ai/run/" + model;
        JsonObject body = new JsonObject();
        JsonArray arr = new JsonArray();
        for (String t : texts) arr.add(t == null ? "" : t);
        body.add("text", arr);

        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(Math.max(5, rag.timeoutSeconds)))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8))
            .build();

        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() / 100 != 2) {
            checkOverflow(resp.statusCode(), resp.body());
            throw new IllegalStateException("Cloudflare AI HTTP " + resp.statusCode() + ": " + abbreviate(resp.body()));
        }

        JsonObject root = GSON.fromJson(resp.body(), JsonObject.class);
        if (root == null) throw new IllegalStateException("Cloudflare AI returned empty JSON");
        if (root.has("success") && root.get("success").isJsonPrimitive() && !root.get("success").getAsBoolean()) {
            throw new IllegalStateException("Cloudflare AI success=false: " + abbreviate(resp.body()));
        }
        JsonObject result = root.has("result") && root.get("result").isJsonObject() ? root.getAsJsonObject("result") : null;
        JsonArray data = result != null && result.has("data") && result.get("data").isJsonArray()
            ? result.getAsJsonArray("data") : null;
        if (data == null || data.size() != texts.size()) {
            throw new IllegalStateException("Cloudflare AI unexpected data count: " + (data == null ? 0 : data.size()));
        }

        List<float[]> out = new ArrayList<>(data.size());
        for (JsonElement el : data) {
            if (!el.isJsonArray()) throw new IllegalStateException("Cloudflare AI vector is not array");
            out.add(parseAndNormalize(el.getAsJsonArray()));
        }
        return out;
    }

    private List<float[]> requestOpenAi(ElaraConfig cfg, List<String> texts) throws Exception {
        ElaraConfig.Rag rag = cfg.rag;
        String base = trimTrailingSlash(effectiveOpenAiBaseUrl(cfg));
        String apiKey = effectiveOpenAiApiKey(cfg);
        String model = safeTrim(rag.openaiModel);
        String url = base.endsWith("/embeddings") ? base : (base + "/embeddings");

        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        JsonArray arr = new JsonArray();
        for (String t : texts) arr.add(t == null ? "" : t);
        body.add("input", arr);

        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(Math.max(5, rag.timeoutSeconds)))
            .header("Content-Type", "application/json");
        if (!apiKey.isBlank()) {
            rb.header("Authorization", "Bearer " + apiKey);
        }

        HttpResponse<String> resp = http.send(
            rb.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8)).build(),
            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() / 100 != 2) {
            checkOverflow(resp.statusCode(), resp.body());
            throw new IllegalStateException("OpenAI Embedding HTTP " + resp.statusCode() + ": " + abbreviate(resp.body()));
        }

        JsonObject root = GSON.fromJson(resp.body(), JsonObject.class);
        JsonArray data = (root != null && root.has("data") && root.get("data").isJsonArray())
            ? root.getAsJsonArray("data") : null;
        if (data == null || data.size() != texts.size()) {
            throw new IllegalStateException("OpenAI Embedding unexpected data count: " + (data == null ? 0 : data.size()));
        }

        record IndexedVec(int idx, float[] vec) {}
        List<IndexedVec> parsed = new ArrayList<>(data.size());
        for (int i = 0; i < data.size(); i++) {
            JsonObject obj = data.get(i).getAsJsonObject();
            int idx = obj.has("index") && obj.get("index").isJsonPrimitive() ? obj.get("index").getAsInt() : i;
            JsonArray emb = obj.getAsJsonArray("embedding");
            if (emb == null) throw new IllegalStateException("OpenAI Embedding missing 'embedding' field");
            parsed.add(new IndexedVec(idx, parseAndNormalize(emb)));
        }
        parsed.sort(Comparator.comparingInt(IndexedVec::idx));
        List<float[]> out = new ArrayList<>(parsed.size());
        for (IndexedVec iv : parsed) out.add(iv.vec);
        return out;
    }

    private static float[] parseAndNormalize(JsonArray arr) {
        if (arr == null || arr.isEmpty()) throw new IllegalStateException("Empty embedding vector");
        float[] v = new float[arr.size()];
        double normSq = 0.0;
        for (int i = 0; i < arr.size(); i++) {
            float x = arr.get(i).getAsFloat();
            if (!Float.isFinite(x)) throw new IllegalStateException("Non-finite embedding value at index " + i);
            v[i] = x;
            normSq += (double) x * (double) x;
        }
        if (normSq <= 1e-12) throw new IllegalStateException("Zero-norm embedding vector");
        float invNorm = (float) (1.0 / Math.sqrt(normSq));
        for (int i = 0; i < v.length; i++) v[i] *= invNorm;
        return v;
    }

    private static void checkOverflow(int status, String body) throws ContextOverflowException {
        if (status == 413) throw new ContextOverflowException("HTTP 413 payload too large");
        if (status == 400 && body != null) {
            String low = body.toLowerCase(Locale.ROOT);
            if (low.contains("context length") || low.contains("maximum context") || low.contains("too many tokens")
                    || low.contains("token limit") || low.contains("input is too long")) {
                throw new ContextOverflowException("Token/context overflow");
            }
        }
    }

    private static String effectiveOpenAiBaseUrl(ElaraConfig cfg) {
        String custom = safeTrim(cfg.rag.openaiBaseUrl);
        return custom.isBlank() ? safeTrim(cfg.llm.baseURL) : custom;
    }

    private static String effectiveOpenAiApiKey(ElaraConfig cfg) {
        String custom = safeTrim(cfg.rag.openaiApiKey);
        return custom.isBlank() ? safeTrim(cfg.llm.apiKey) : custom;
    }

    private static String safeTrim(String s) { return s == null ? "" : s.trim(); }
    private static String trimTrailingSlash(String s) {
        String u = safeTrim(s);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }
    private static String abbreviate(String s) {
        return s == null ? "" : (s.length() > 260 ? s.substring(0, 260) + "..." : s);
    }

    private static String sha256Hex16(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", dig[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private static final class ContextOverflowException extends Exception {
        ContextOverflowException(String msg) { super(msg); }
    }
}
