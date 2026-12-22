package xyz.apollodorus.elara.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dual-Tier Dynamic Companion Dialogue Engine:
 * <ol>
 *   <li><b>Primary (AI Live + Prefetch Batch Pool)</b>: When the user's primary LLM ({@code llm.model}) is configured,
 *       pops an instant 0ms AI-authored line from the per-event pool and asynchronously refills 6 brand-new varied lines
 *       in the background (strictly using primary roleplay model, NEVER {@code fastModel}, ZERO hardcoded keys!).</li>
 *   <li><b>Seamless Fallback ({@link OfflineLineBank})</b>: When AI is unconfigured, offline, busy, or slower than 2.2s,
 *       instantly draws from the 10,000+ natural pre-generated zero-chuunibyou offline line bank so 2077 cinematics
 *       NEVER run silent and NEVER repeat canned sentences!</li>
 * </ol>
 */
public final class DynamicCompanionLines {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/dynlines");
    private static final LlmClient LLM = new LlmClient();

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "elara-dyn-lines");
        t.setDaemon(true);
        return t;
    });

    /** Per-event AI-generated line cache (key = eventKey -> deque of fresh AI lines). */
    private static final Map<String, Deque<String>> AI_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> REFILLING = ConcurrentHashMap.newKeySet();
    private static final Map<String, Long> LAST_REFILL_FAIL_MS = new ConcurrentHashMap<>();
    private static final long FAIL_BACKOFF_MS = 45_000L;

    /**
     * Special / important companion events that ALWAYS synthesize TTS voice (100%) when a valid voice API is configured.
     * All other daily ambient/idle/work events speak casually with configurable random TTS probability so she never feels noisy!
     */
    private static final Set<String> IMPORTANT_EVENTS = Set.of(
        "underwater_kiss", "goodnight_kiss", "morning_breakfast", "night_bed_invite",
        "lap_cuddle_start", "lap_headpat", "lap_tickle",
        "behind_poke_startle", "behind_back_hug",
        "gaze_pull_kiss", "gaze_pout_scold", "gaze_hug", "gaze_headpat_ask",
        "gaze_headpat_happy", "gaze_shy_peek", "gaze_dust_brush", "gaze_whisper_ear",
        "bed_duck_sit_pat", "bed_duck_sit_poke", "day_nap_tuck", "day_nap_wake_tease",
        "idle_read_share", "idle_read_tease", "home_cozy_pat", "home_cozy_poke",
        "chest_offer", "hand_walk_start_chest", "hand_walk_start_bed",
        "hand_arrive_chest", "hand_arrive_bed",
        "mom_revive", "mom_heal", "build_done"
    );

    public static boolean isImportantEvent(String eventKey) {
        return eventKey != null && IMPORTANT_EVENTS.contains(eventKey);
    }

    private DynamicCompanionLines() {}

    /** Speaks a fresh dynamic line for {@code eventKey} (AI-first with instant buffer + massive offline bank fallback). */
    public static void speak(ElaraEntity elara, String eventKey, String scenePromptHint) {
        speak(elara, eventKey, scenePromptHint, Map.of(), null);
    }

    /** Speaks a fresh dynamic line with optional placeholder variables (e.g. {@code {meal}}, {@code {building}}). */
    public static void speak(ElaraEntity elara, String eventKey, String scenePromptHint,
                             Map<String, String> vars, String emergencyFallback) {
        if (elara == null || eventKey == null || eventKey.isBlank()) return;
        MinecraftServer server = elara.getEntityWorld().getServer();
        if (server == null) return;

        boolean hasVars = vars != null && !vars.isEmpty();
        boolean aiAvailable = isAiReady();
        boolean important = isImportantEvent(eventKey);

        // 1. Instant 0ms AI-cache hit for non-templated events!
        if (aiAvailable && !hasVars) {
            Deque<String> q = AI_CACHE.computeIfAbsent(eventKey, k -> new ArrayDeque<>());
            String cached;
            int remaining;
            synchronized (q) {
                cached = q.pollFirst();
                remaining = q.size();
            }
            if (cached != null && !cached.isBlank()) {
                SpeechBus.speak(elara, cached, important);
                if (remaining < 2) {
                    scheduleBackgroundRefill(elara, eventKey, scenePromptHint);
                }
                return;
            }
            // Cache empty -> race live AI batch generation against 2.2s beat timeout so animation is never silent!
            raceLiveAiOrOffline(server, elara, eventKey, scenePromptHint, vars, emergencyFallback, important);
            return;
        }

        // 2. Templated events (e.g. specific meal name or building name): live AI if configured & not backed off, else instant offline bank!
        if (aiAvailable && hasVars && !isBackedOff(eventKey)) {
            raceLiveAiOrOffline(server, elara, eventKey, scenePromptHint, vars, emergencyFallback, important);
            return;
        }

        // 3. Offline / AI unconfigured: instant rich OfflineLineBank!
        String line = OfflineLineBank.pick(elara, eventKey, vars, emergencyFallback);
        if (line != null && !line.isBlank()) {
            SpeechBus.speak(elara, line, important);
        }
    }

    private static void raceLiveAiOrOffline(MinecraftServer server, ElaraEntity elara, String eventKey,
                                            String scenePromptHint, Map<String, String> vars, String emergencyFallback,
                                            boolean important) {
        final UUID entityUuid = elara.getUuid();
        final AtomicBoolean delivered = new AtomicBoolean(false);
        final String name = elara.getEffectiveDisplayName();
        final String personaHint = buildCompactPersona(name);

        // Schedule a crisp 2.2s fallback on the server thread via a timer task so 2077 scenes NEVER stay silent!
        POOL.submit(() -> {
            try {
                Thread.sleep(2200L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            if (delivered.compareAndSet(false, true)) {
                server.execute(() -> {
                    if (elara.isAlive() && !elara.isRemoved() && elara.getUuid().equals(entityUuid)) {
                        String line = OfflineLineBank.pick(elara, eventKey, vars, emergencyFallback);
                        if (line != null && !line.isBlank()) SpeechBus.speak(elara, line, important);
                    }
                });
            }
        });

        // Fire primary LLM batch call in parallel!
        POOL.submit(() -> {
            try {
                boolean hasVars = vars != null && !vars.isEmpty();
                int wantCount = hasVars ? 1 : 5;
                String prompt = buildPrompt(scenePromptHint, vars, wantCount);
                var lines = fetchAiLines(personaHint, prompt);
                if (lines.isEmpty()) {
                    LAST_REFILL_FAIL_MS.put(eventKey, System.currentTimeMillis());
                    if (delivered.compareAndSet(false, true)) {
                        server.execute(() -> {
                            if (elara.isAlive() && !elara.isRemoved()) {
                                String line = OfflineLineBank.pick(elara, eventKey, vars, emergencyFallback);
                                if (line != null && !line.isBlank()) SpeechBus.speak(elara, line, important);
                            }
                        });
                    }
                    return;
                }
                String first = lines.get(0);
                // Cache remaining variations for future 0ms instant AI triggers!
                if (!hasVars && lines.size() > 1) {
                    Deque<String> q = AI_CACHE.computeIfAbsent(eventKey, k -> new ArrayDeque<>());
                    synchronized (q) {
                        for (int i = 1; i < lines.size(); i++) {
                            if (q.size() < 12) q.addLast(lines.get(i));
                        }
                    }
                }
                if (delivered.compareAndSet(false, true)) {
                    server.execute(() -> {
                        if (elara.isAlive() && !elara.isRemoved()) {
                            SpeechBus.speak(elara, first, important);
                        }
                    });
                } else if (!hasVars) {
                    // Fallback already spoke on beat -> save line #1 into cache too so nothing is wasted!
                    Deque<String> q = AI_CACHE.computeIfAbsent(eventKey, k -> new ArrayDeque<>());
                    synchronized (q) {
                        if (q.size() < 12) q.addLast(first);
                    }
                }
            } catch (Exception e) {
                LAST_REFILL_FAIL_MS.put(eventKey, System.currentTimeMillis());
                LOGGER.debug("[elara] dynamic line AI generation skipped for {}: {}", eventKey, e.toString());
            }
        });
    }

    private static void scheduleBackgroundRefill(ElaraEntity elara, String eventKey, String scenePromptHint) {
        if (!isAiReady() || isBackedOff(eventKey)) return;
        if (!REFILLING.add(eventKey)) return;
        final String personaHint = buildCompactPersona(elara.getEffectiveDisplayName());
        POOL.submit(() -> {
            try {
                String prompt = buildPrompt(scenePromptHint, Map.of(), 6);
                var lines = fetchAiLines(personaHint, prompt);
                if (lines.isEmpty()) {
                    LAST_REFILL_FAIL_MS.put(eventKey, System.currentTimeMillis());
                    return;
                }
                Deque<String> q = AI_CACHE.computeIfAbsent(eventKey, k -> new ArrayDeque<>());
                synchronized (q) {
                    for (String line : lines) {
                        if (q.size() < 14) q.addLast(line);
                    }
                }
            } catch (Exception e) {
                LAST_REFILL_FAIL_MS.put(eventKey, System.currentTimeMillis());
            } finally {
                REFILLING.remove(eventKey);
            }
        });
    }

    private static java.util.List<String> fetchAiLines(String systemPrompt, String userPrompt) {
        java.util.List<String> out = new java.util.ArrayList<>();
        JsonArray msgs = new JsonArray();
        JsonObject sys = new JsonObject();
        sys.addProperty("role", "system");
        sys.addProperty("content", systemPrompt);
        msgs.add(sys);
        JsonObject usr = new JsonObject();
        usr.addProperty("role", "user");
        usr.addProperty("content", userPrompt);
        msgs.add(usr);

        // Strictly primary roleplay model (NEVER degrades to fastModel!)
        JsonObject resp = LLM.complete(msgs, null);
        if (resp == null || !resp.has("choices")) return out;
        JsonArray choices = resp.getAsJsonArray("choices");
        if (choices.isEmpty()) return out;
        JsonObject msg = choices.get(0).getAsJsonObject().getAsJsonObject("message");
        if (msg == null || !msg.has("content") || msg.get("content").isJsonNull()) return out;
        String raw = msg.get("content").getAsString();
        if (raw == null || raw.isBlank()) return out;

        for (String line : raw.split("\\r?\\n")) {
            String s = line.trim();
            // Strip list numbering / markdown / quotes
            s = s.replaceFirst("^(\\d+[.)、\\s]+|[-*•]+\\s*)", "").trim();
            if ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("「") && s.endsWith("」"))) {
                s = s.substring(1, s.length() - 1).trim();
            }
            if (s.length() < 4 || s.length() > 75) continue;
            // Strict zero-chuunibyou filter!
            if (s.contains("星辉") || s.contains("星穹") || s.contains("庇护") || s.contains("审判")) continue;
            out.add(s);
        }
        return out;
    }

    private static String buildCompactPersona(String name) {
        ElaraConfig.Llm llm = ConfigManager.get().llm;
        String base = (llm != null && llm.systemPrompt != null && !llm.systemPrompt.isBlank())
            ? llm.systemPrompt.replace("{name}", name).substring(0, Math.min(260, llm.systemPrompt.replace("{name}", name).length()))
            : "你是 " + name + "，温柔可爱、略带俏皮的 Minecraft 贴身女伴。";
        return base + "\n规则：用自然生活化的现实女友中文口语回复，每条12~34字，绝不要中二招式名（禁止星辉/星穹/庇护等词），绝不要解释或加多余前后缀。";
    }

    private static String buildPrompt(String sceneHint, Map<String, String> vars, int count) {
        StringBuilder sb = new StringBuilder();
        sb.append("当前情境：").append(sceneHint);
        if (vars != null && !vars.isEmpty()) {
            sb.append("（必须自然包含：");
            vars.forEach((k, v) -> sb.append(k).append("=").append(v).append(" "));
            sb.append("）");
        }
        sb.append("。\n请直接输出 ").append(count).append(" 条完全不同、自然生动、不重复的台词，每行一条，不要序号。");
        return sb.toString();
    }

    private static boolean isAiReady() {
        ElaraConfig.Llm cfg = ConfigManager.get().llm;
        return cfg != null && cfg.baseURL != null && !cfg.baseURL.isBlank()
            && cfg.model != null && !cfg.model.isBlank()
            && LLM.isConfigured();
    }

    private static boolean isBackedOff(String eventKey) {
        Long t = LAST_REFILL_FAIL_MS.get(eventKey);
        return t != null && (System.currentTimeMillis() - t) < FAIL_BACKOFF_MS;
    }

    public static void clearCache() {
        AI_CACHE.clear();
        LAST_REFILL_FAIL_MS.clear();
    }
}
