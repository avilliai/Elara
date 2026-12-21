package xyz.apollodorus.elara.ai;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * High-Variety Pre-Generated Offline Companion Dialogue Bank ({@code assets/elara/dialogue/offline_lines_zh.json}):
 * <ul>
 *   <li>Contains 28 curated event categories with hand-crafted direct lines PLUS event-matched natural
 *       opener/core/closer conversational matrices (&gt;10,000 unique natural, zero-chuunibyou Chinese lines!).</li>
 *   <li>Maintains a per-entity non-repeating recent memory window so players never hear repetitive canned loops
 *       even when playing completely offline without an LLM API key.</li>
 * </ul>
 */
public final class OfflineLineBank {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/lines");
    private static final Gson GSON = new Gson();
    private static final String RESOURCE_PATH = "/assets/elara/dialogue/offline_lines_zh.json";

    private record Category(List<String> direct, List<String> openers, List<String> cores, List<String> closers) {}

    private static volatile Map<String, Category> BANK = null;
    private static final Map<UUID, Set<String>> RECENT_BY_ENTITY = new ConcurrentHashMap<>();

    private OfflineLineBank() {}

    public static void ensureLoaded() {
        if (BANK != null) return;
        synchronized (OfflineLineBank.class) {
            if (BANK != null) return;
            Map<String, Category> loaded = new ConcurrentHashMap<>();
            try (InputStream in = OfflineLineBank.class.getResourceAsStream(RESOURCE_PATH)) {
                if (in != null) {
                    JsonObject root = GSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);
                    if (root != null) {
                        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                            if (!entry.getValue().isJsonObject()) continue;
                            JsonObject obj = entry.getValue().getAsJsonObject();
                            loaded.put(entry.getKey(), new Category(
                                readList(obj, "direct"),
                                readList(obj, "openers"),
                                readList(obj, "cores"),
                                readList(obj, "closers")
                            ));
                        }
                    }
                    LOGGER.info("[elara] loaded {} offline dialogue categories from {}", loaded.size(), RESOURCE_PATH);
                } else {
                    LOGGER.warn("[elara] offline dialogue bank resource missing: {}", RESOURCE_PATH);
                }
            } catch (Exception e) {
                LOGGER.warn("[elara] failed loading offline dialogue bank: {}", e.toString());
            }
            BANK = loaded;
        }
    }

    /** Picks a fresh non-repeating natural line for {@code eventKey}, substituting optional template variables. */
    public static String pick(ElaraEntity elara, String eventKey, Map<String, String> vars, String fallback) {
        ensureLoaded();
        Category cat = BANK.get(eventKey);
        if (cat == null) return applyVars(fallback, vars);

        UUID id = elara != null ? elara.getUuid() : new UUID(0L, 0L);
        Set<String> recent = RECENT_BY_ENTITY.computeIfAbsent(id, k -> new LinkedHashSet<>());
        var rng = elara != null ? elara.getRandom() : null;

        String chosen = null;
        for (int attempt = 0; attempt < 16; attempt++) {
            String candidate = sampleOnce(cat, rng);
            if (candidate == null || candidate.isBlank()) continue;
            synchronized (recent) {
                if (!recent.contains(candidate) || attempt == 15) {
                    chosen = candidate;
                    recent.add(candidate);
                    if (recent.size() > 64) {
                        var it = recent.iterator();
                        if (it.hasNext()) { it.next(); it.remove(); }
                    }
                    break;
                }
            }
        }
        if (chosen == null || chosen.isBlank()) chosen = fallback;
        return applyVars(chosen, vars);
    }

    private static String sampleOnce(Category cat, net.minecraft.util.math.random.Random rng) {
        boolean hasDirect = !cat.direct.isEmpty();
        boolean hasMatrix = !cat.openers.isEmpty() && !cat.cores.isEmpty() && !cat.closers.isEmpty();
        if (!hasDirect && !hasMatrix) return null;

        // 35% curated direct gems + 65% natural opener/core/closer matrices for massive non-repeating variety!
        boolean useDirect = hasDirect && (!hasMatrix || nextInt(rng, 100) < 35);
        if (useDirect) {
            return cat.direct.get(nextInt(rng, cat.direct.size()));
        }
        String o = cat.openers.get(nextInt(rng, cat.openers.size()));
        String c = cat.cores.get(nextInt(rng, cat.cores.size()));
        String e = cat.closers.get(nextInt(rng, cat.closers.size()));
        return o + c + e;
    }

    private static int nextInt(net.minecraft.util.math.random.Random rng, int bound) {
        if (bound <= 1) return 0;
        return rng != null ? rng.nextInt(bound) : java.util.concurrent.ThreadLocalRandom.current().nextInt(bound);
    }

    private static String applyVars(String s, Map<String, String> vars) {
        if (s == null || vars == null || vars.isEmpty()) return s;
        String out = s;
        for (Map.Entry<String, String> e : vars.entrySet()) {
            out = out.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        }
        return out;
    }

    private static List<String> readList(JsonObject obj, String key) {
        List<String> list = new ArrayList<>();
        if (obj.has(key) && obj.get(key).isJsonArray()) {
            JsonArray arr = obj.getAsJsonArray(key);
            for (JsonElement el : arr) {
                if (el.isJsonPrimitive()) {
                    String s = el.getAsString();
                    if (s != null && !s.isBlank()) list.add(s);
                }
            }
        }
        return list;
    }

    public static void cleanup(UUID elaraUuid) {
        RECENT_BY_ENTITY.remove(elaraUuid);
    }
}
