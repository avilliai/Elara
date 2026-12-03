package xyz.apollodorus.elara.ai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.WorldSavePath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mem0-Architecture Semantic Long-Term Memory Engine (inspired by Eridanus {@code rag_memory.py},
 * {@code rag_retrieval.py}, and {@code rag_archive.py}):
 * <ul>
 *   <li><b>Dual-Provider Vector Embeddings</b>: Cloudflare Workers AI ({@code @cf/baai/bge-m3}) or OpenAI-compatible {@code /embeddings}.</li>
 *   <li><b>Mem0 Atomic Fact Extraction &amp; Consolidation</b>: uses the configured decision model ({@code llm.fastModel})
 *       to distill conversations &amp; Minecraft milestones into structured {@code ADD} / {@code UPDATE} / {@code DELETE}
 *       fact operations, avoiding duplicate bloat and blocking temporary conflicts ({@code memory_guard}).</li>
 *   <li><b>Hybrid Scoring Retrieval</b>: combines unit-vector cosine similarity (0.68) + Okapi BM25 over English words
 *       and Chinese 2/3-gram shingles (0.22) + 30-day half-life exponential recency decay (0.10), degrading cleanly
 *       to BM25+recency whenever embeddings are temporarily offline!</li>
 *   <li><b>Per-World Per-Owner Persistence</b>: stored at {@code <world>/elara-memory/rag-<ownerUuid>.json}.</li>
 * </ul>
 */
public final class RagMemoryEngine {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/rag");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern LATIN_WORD = Pattern.compile("[a-z0-9_]+");
    private static final double BM25_K1 = 1.2;
    private static final double BM25_B = 0.75;
    private static final double RECENCY_HALF_LIFE_DAYS = 30.0;

    private static final EmbeddingClient EMBEDDER = new EmbeddingClient();
    private static volatile Path dir;
    private static final Map<UUID, OwnerStore> STORES = new ConcurrentHashMap<>();
    private static final Map<UUID, List<TurnRecord>> PENDING_TURNS = new ConcurrentHashMap<>();

    private static ExecutorService worker;

    private RagMemoryEngine() {}

    public static final class FactItem {
        public String id = "";
        public String category = "milestone"; // profile | preference | milestone | location | plan | relationship
        public String content = "";
        public long createdAt;
        public long updatedAt;
        public String namespace = "";
        public float[] vector;
    }

    private static final class OwnerStore {
        List<FactItem> facts = new ArrayList<>();
    }

    private record TurnRecord(String playerName, String userText, String assistantText, long timestampMs) {}
    public record ScoredFact(FactItem fact, double score, double vecScore, double bm25Score) {}

    private static synchronized ExecutorService worker() {
        if (worker == null || worker.isShutdown() || worker.isTerminated()) {
            worker = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "elara-rag-mem0");
                t.setDaemon(true);
                return t;
            });
        }
        return worker;
    }

    public static void init(MinecraftServer server) {
        try {
            dir = server.getSavePath(WorldSavePath.ROOT).resolve("elara-memory");
            Files.createDirectories(dir);
        } catch (Exception e) {
            LOGGER.warn("[elara] RAG memory dir init failed: {}", e.toString());
        }
        STORES.clear();
        PENDING_TURNS.clear();
    }

    public static void flush() {
        for (Map.Entry<UUID, OwnerStore> en : STORES.entrySet()) {
            save(en.getKey(), en.getValue());
        }
        if (worker != null) {
            worker.shutdownNow();
            worker = null;
        }
    }

    /** Retrieves formatted {@code [长期回忆·RAG]} block for system-prompt injection. Returns "" if disabled or no hits. */
    public static String recallBlock(UUID ownerId, String queryText) {
        ElaraConfig.Rag rag = ConfigManager.get().rag;
        if (rag == null || !rag.enabled || ownerId == null || queryText == null || queryText.isBlank()) {
            return "";
        }
        List<ScoredFact> hits = search(ownerId, queryText, Math.max(1, rag.topK), rag.minScore);
        if (hits.isEmpty()) return "";

        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder("\n\n[长期回忆·RAG（你们以前真正一起经历或约定过的事，自然提及即可，不必刻意背诵）]\n");
        for (ScoredFact sf : hits) {
            sb.append("- [").append(categoryLabel(sf.fact.category))
              .append("·").append(relativeAge(now, sf.fact.updatedAt))
              .append("] ").append(sf.fact.content).append('\n');
        }
        return sb.toString();
    }

    /** Hybrid search: cosine similarity (0.68) + Okapi BM25 (0.22) + recency (0.10), with BM25 fallback if offline. */
    public static List<ScoredFact> search(UUID ownerId, String queryText, int topK, double minScore) {
        if (ownerId == null || queryText == null || queryText.isBlank()) return List.of();
        OwnerStore store = storeOf(ownerId);
        List<FactItem> snapshot;
        synchronized (store) {
            if (store.facts.isEmpty()) return List.of();
            snapshot = new ArrayList<>(store.facts);
        }

        String ns = EMBEDDER.namespaceKey();
        float[] queryVec = EMBEDDER.isConfigured() ? EMBEDDER.embedQuery(queryText) : null;

        List<String> queryTerms = tokenize(queryText);
        List<List<String>> docTerms = new ArrayList<>(snapshot.size());
        Map<String, Integer> df = new HashMap<>();
        double totalLen = 0.0;
        for (FactItem item : snapshot) {
            List<String> terms = tokenize(item.content);
            docTerms.add(terms);
            totalLen += terms.size();
            Set<String> seen = new HashSet<>(terms);
            for (String t : seen) df.merge(t, 1, Integer::sum);
        }
        double avgDl = Math.max(1.0, totalLen / snapshot.size());
        int docCount = snapshot.size();
        long now = System.currentTimeMillis();

        List<ScoredFact> scored = new ArrayList<>(snapshot.size());
        for (int i = 0; i < snapshot.size(); i++) {
            FactItem item = snapshot.get(i);
            double bm25Raw = bm25(queryTerms, docTerms.get(i), df, docCount, avgDl);
            double bm25Norm = bm25Raw <= 0.0 ? 0.0 : (bm25Raw / (bm25Raw + 2.0));

            double ageDays = Math.max(0.0, (now - Math.max(item.updatedAt, item.createdAt)) / 86_400_000.0);
            double recency = Math.exp(-Math.log(2.0) * ageDays / RECENCY_HALF_LIFE_DAYS);

            boolean hasVec = queryVec != null
                && item.vector != null
                && item.vector.length == queryVec.length
                && ns.equals(item.namespace);

            double vecScore = 0.0;
            double total;
            double effMin;
            if (hasVec) {
                vecScore = Math.max(0.0, dot(queryVec, item.vector));
                total = 0.68 * vecScore + 0.22 * bm25Norm + 0.10 * recency;
                effMin = minScore;
            } else {
                // Offline/unembedded graceful fallback: require real lexical overlap so noise doesn't leak in
                if (bm25Norm < 0.14) continue;
                total = 0.82 * bm25Norm + 0.18 * recency;
                effMin = Math.min(minScore, 0.24);
            }

            if (total >= effMin) {
                scored.add(new ScoredFact(item, total, vecScore, bm25Norm));
            }
        }

        scored.sort(Comparator.comparingDouble(ScoredFact::score).reversed());
        return scored.size() > topK ? scored.subList(0, topK) : scored;
    }

    /** Records a completed chat turn and schedules Mem0 fact extraction via {@code llm.fastModel} every N turns. */
    public static void recordTurn(UUID ownerId, String playerName, String userText, String assistantText) {
        ElaraConfig.Rag rag = ConfigManager.get().rag;
        if (rag == null || !rag.enabled || ownerId == null) return;
        if (userText == null || userText.isBlank() || assistantText == null || assistantText.isBlank()) return;

        List<TurnRecord> buf = PENDING_TURNS.computeIfAbsent(ownerId, k -> new ArrayList<>());
        List<TurnRecord> toExtract = null;
        int threshold = Math.max(1, rag.extractEveryTurns);
        synchronized (buf) {
            buf.add(new TurnRecord(playerName == null ? "玩家" : playerName, userText.trim(), assistantText.trim(), System.currentTimeMillis()));
            if (buf.size() >= threshold) {
                toExtract = new ArrayList<>(buf);
                buf.clear();
            }
        }
        if (toExtract != null) {
            final List<TurnRecord> batch = toExtract;
            submitSafe(() -> extractAndConsolidateTurns(ownerId, batch));
        }
    }

    /** Immediately ingests a notable Minecraft world milestone (death, dimension jump, structure learned, etc.) into Mem0. */
    public static void recordMilestone(UUID ownerId, String episodeText) {
        ElaraConfig.Rag rag = ConfigManager.get().rag;
        if (rag == null || !rag.enabled || ownerId == null || episodeText == null || episodeText.isBlank()) return;
        String clean = episodeText.trim();
        submitSafe(() -> upsertDirectFact(ownerId, "milestone", clean));
    }

    /** Forces immediate Mem0 extraction of any buffered turns for {@code ownerId} (e.g. via {@code /elara rag extract}). */
    public static int forceExtractNow(UUID ownerId) {
        if (ownerId == null) return 0;
        List<TurnRecord> buf = PENDING_TURNS.get(ownerId);
        if (buf == null) return 0;
        List<TurnRecord> batch;
        synchronized (buf) {
            if (buf.isEmpty()) return 0;
            batch = new ArrayList<>(buf);
            buf.clear();
        }
        submitSafe(() -> extractAndConsolidateTurns(ownerId, batch));
        return batch.size();
    }

    public static String statusSummary(UUID ownerId) {
        ElaraConfig.Rag rag = ConfigManager.get().rag;
        OwnerStore store = ownerId == null ? null : storeOf(ownerId);
        int total = 0, embedded = 0;
        String ns = EMBEDDER.namespaceKey();
        if (store != null) {
            synchronized (store) {
                total = store.facts.size();
                for (FactItem f : store.facts) {
                    if (f.vector != null && f.vector.length > 0 && ns.equals(f.namespace)) embedded++;
                }
            }
        }
        return String.format(
            "RAG=%s | provider=%s | model=%s | 向量就绪=%s | 已存记忆=%d (当前向量空间已嵌入=%d) | 决策提炼模型=%s",
            rag.enabled ? "开启" : "关闭",
            EMBEDDER.activeProvider(),
            EMBEDDER.activeModelLabel(),
            EMBEDDER.isConfigured() ? "是" : "否",
            total, embedded,
            ConfigManager.get().llm.effectiveFastModel()
        );
    }

    // ---- Mem0 Consolidation Pipeline ----

    private static void extractAndConsolidateTurns(UUID ownerId, List<TurnRecord> batch) {
        if (ElaraMod.BRAIN == null || !ElaraMod.BRAIN.llm().isConfigured()) return;

        StringBuilder dialogue = new StringBuilder();
        for (TurnRecord t : batch) {
            dialogue.append(t.playerName).append(": ").append(t.userText).append('\n');
            dialogue.append("Elara: ").append(t.assistantText).append('\n');
        }
        String dialogueText = dialogue.toString();

        // Pull top-6 potentially overlapping existing memories so fastModel can UPDATE/DELETE instead of duplicating
        List<ScoredFact> related = search(ownerId, dialogueText, 6, 0.20);
        StringBuilder existingBlock = new StringBuilder();
        if (related.isEmpty()) {
            existingBlock.append("（暂无相关旧记忆）");
        } else {
            for (ScoredFact sf : related) {
                existingBlock.append("- id=").append(sf.fact.id)
                    .append(" [").append(sf.fact.category).append("] ")
                    .append(sf.fact.content).append('\n');
            }
        }

        String sysPrompt = String.join("\n",
            "你是 Mem0 长期记忆提炼器，负责为 Minecraft 联机同伴 Elara 整理与玩家共同经历的持久记忆。",
            "请阅读【已有相关记忆】与【最新对话】，决定需要执行哪些原子记忆操作，只输出严格 JSON 数组（不要 Markdown 代码块、不要多余解释）。",
            "每项格式：{\"action\":\"ADD|UPDATE|DELETE\",\"target_id\":\"仅UPDATE/DELETE时填已有id\",\"category\":\"profile|preference|milestone|location|plan|relationship\",\"content\":\"一句简洁具体的中文事实(≤45字)\"}",
            "严格规则（memory_guard）：",
            "1. 只提炼真正值得长期记住的事实：玩家昵称/习惯/喜好、一起去过的地点/坐标/建筑、重要收获或翻车事件、约定好的计划、关系进展。",
            "2. 严禁把一次性指令（如“过来/别动/挖铁”）、纯粹寒暄、临时拒绝或小拌嘴、系统/网络报错当成长期记忆写入！",
            "3. 若新信息补充或纠正了某条已有记忆，必须用 UPDATE + 原 target_id，绝不重复 ADD。",
            "4. 若没有值得长期记住的新事实，直接输出空数组 []。"
        );

        String userPrompt = "【已有相关记忆】\n" + existingBlock + "\n\n【最新对话】\n" + dialogueText;

        JsonArray msgs = new JsonArray();
        JsonObject sMsg = new JsonObject();
        sMsg.addProperty("role", "system");
        sMsg.addProperty("content", sysPrompt);
        JsonObject uMsg = new JsonObject();
        uMsg.addProperty("role", "user");
        uMsg.addProperty("content", userPrompt);
        msgs.add(sMsg);
        msgs.add(uMsg);

        // Use the configured fast/decision model for Mem0 extraction!
        JsonObject resp = ElaraMod.BRAIN.llm().completeFast(msgs, 0.2);
        if (resp == null || !resp.has("content") || resp.get("content").isJsonNull()) return;
        String raw = resp.get("content").getAsString();
        JsonArray ops = parseJsonArrayLenient(raw);
        if (ops == null || ops.isEmpty()) {
            backfillPendingEmbeddings(ownerId);
            return;
        }

        OwnerStore store = storeOf(ownerId);
        List<FactItem> dirtyToEmbed = new ArrayList<>();
        long now = System.currentTimeMillis();
        boolean changed = false;

        synchronized (store) {
            for (JsonElement el : ops) {
                if (!el.isJsonObject()) continue;
                JsonObject op = el.getAsJsonObject();
                String action = optStr(op, "action").toUpperCase(Locale.ROOT);
                String targetId = optStr(op, "target_id");
                String category = normalizeCategory(optStr(op, "category"));
                String content = optStr(op, "content");

                if ("DELETE".equals(action) && !targetId.isBlank()) {
                    changed |= store.facts.removeIf(f -> targetId.equals(f.id));
                } else if ("UPDATE".equals(action) && !targetId.isBlank() && !content.isBlank()) {
                    FactItem existing = findById(store.facts, targetId);
                    if (existing != null) {
                        existing.category = category;
                        existing.content = content;
                        existing.updatedAt = now;
                        existing.vector = null;
                        existing.namespace = "";
                        dirtyToEmbed.add(existing);
                        changed = true;
                    } else if (!hasNearExact(store.facts, content)) {
                        FactItem created = newFact(category, content, now);
                        store.facts.add(created);
                        dirtyToEmbed.add(created);
                        changed = true;
                    }
                } else if ("ADD".equals(action) && !content.isBlank()) {
                    if (!hasNearExact(store.facts, content)) {
                        FactItem created = newFact(category, content, now);
                        store.facts.add(created);
                        dirtyToEmbed.add(created);
                        changed = true;
                    }
                }
            }
            trimCapLocked(store);
        }

        if (!dirtyToEmbed.isEmpty() && EMBEDDER.isConfigured()) {
            embedFactList(store, dirtyToEmbed);
        }
        backfillPendingEmbeddings(ownerId);
        if (changed) {
            save(ownerId, store);
            LOGGER.info("[elara] Mem0 updated {} memory ops for {}", dirtyToEmbed.size(), ownerId);
        }
    }

    private static void upsertDirectFact(UUID ownerId, String category, String content) {
        OwnerStore store = storeOf(ownerId);
        long now = System.currentTimeMillis();
        FactItem created = null;
        synchronized (store) {
            if (hasNearExact(store.facts, content)) return;
            created = newFact(normalizeCategory(category), content, now);
            store.facts.add(created);
            trimCapLocked(store);
        }
        if (EMBEDDER.isConfigured()) {
            embedFactList(store, List.of(created));
        }
        save(ownerId, store);
    }

    private static void backfillPendingEmbeddings(UUID ownerId) {
        if (!EMBEDDER.isConfigured()) return;
        OwnerStore store = storeOf(ownerId);
        String ns = EMBEDDER.namespaceKey();
        List<FactItem> stale = new ArrayList<>();
        synchronized (store) {
            for (FactItem f : store.facts) {
                if (f.vector == null || f.vector.length == 0 || !ns.equals(f.namespace)) {
                    stale.add(f);
                    if (stale.size() >= 8) break;
                }
            }
        }
        if (!stale.isEmpty()) {
            if (embedFactList(store, stale)) {
                save(ownerId, store);
            }
        }
    }

    private static boolean embedFactList(OwnerStore store, List<FactItem> targets) {
        if (targets.isEmpty()) return false;
        List<String> texts = new ArrayList<>(targets.size());
        for (FactItem f : targets) texts.add(f.content);
        List<float[]> vecs = EMBEDDER.embedDocuments(texts);
        if (vecs == null || vecs.size() != targets.size()) return false;
        String ns = EMBEDDER.namespaceKey();
        synchronized (store) {
            for (int i = 0; i < targets.size(); i++) {
                float[] v = vecs.get(i);
                if (v != null && v.length > 0) {
                    targets.get(i).vector = v;
                    targets.get(i).namespace = ns;
                }
            }
        }
        return true;
    }

    // ---- Lexical BM25 + Cosine Helpers ----

    private static double dot(float[] a, float[] b) {
        double sum = 0.0;
        for (int i = 0; i < a.length; i++) sum += (double) a[i] * (double) b[i];
        return sum;
    }

    private static double bm25(List<String> queryTerms, List<String> docTerms,
                               Map<String, Integer> df, int docCount, double avgDl) {
        if (queryTerms.isEmpty() || docTerms.isEmpty()) return 0.0;
        Map<String, Integer> tf = new HashMap<>();
        for (String t : docTerms) tf.merge(t, 1, Integer::sum);
        double dl = docTerms.size();
        double score = 0.0;
        Set<String> uniqueQuery = new HashSet<>(queryTerms);
        for (String q : uniqueQuery) {
            Integer freqObj = tf.get(q);
            if (freqObj == null || freqObj <= 0) continue;
            int f = freqObj;
            int n = df.getOrDefault(q, 0);
            double idf = Math.log(1.0 + (docCount - n + 0.5) / (n + 0.5));
            score += idf * ((f * (BM25_K1 + 1.0)) / (f + BM25_K1 * (1.0 - BM25_B + BM25_B * (dl / avgDl))));
        }
        return score;
    }

    /** Tokenizes English words + Chinese 2-gram &amp; 3-gram shingles (matching Eridanus {@code rag_retrieval.py}). */
    private static List<String> tokenize(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) return out;
        String lower = text.toLowerCase(Locale.ROOT);

        Matcher m = LATIN_WORD.matcher(lower);
        while (m.find()) {
            String w = m.group();
            if (w.length() >= 2) out.add(w);
        }

        StringBuilder cjkRun = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            if (isCjk(ch)) {
                cjkRun.append(ch);
            } else if (cjkRun.length() > 0) {
                emitCjkShingles(cjkRun.toString(), out);
                cjkRun.setLength(0);
            }
        }
        if (cjkRun.length() > 0) emitCjkShingles(cjkRun.toString(), out);
        return out;
    }

    private static void emitCjkShingles(String run, List<String> out) {
        int len = run.length();
        if (len == 1) { out.add(run); return; }
        for (int i = 0; i + 2 <= len; i++) out.add(run.substring(i, i + 2));
        for (int i = 0; i + 3 <= len; i++) out.add(run.substring(i, i + 3));
    }

    private static boolean isCjk(char ch) {
        return (ch >= 0x4E00 && ch <= 0x9FFF) || (ch >= 0x3400 && ch <= 0x4DBF);
    }

    // ---- JSON / Storage Helpers ----

    private static JsonArray parseJsonArrayLenient(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim();
        int l = s.indexOf('[');
        int r = s.lastIndexOf(']');
        if (l < 0 || r <= l) return null;
        try {
            return GSON.fromJson(s.substring(l, r + 1), JsonArray.class);
        } catch (Exception e) {
            LOGGER.debug("[elara] Mem0 JSON parse skipped: {}", e.toString());
            return null;
        }
    }

    private static FactItem newFact(String category, String content, long now) {
        FactItem f = new FactItem();
        f.id = "m_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        f.category = category;
        f.content = content;
        f.createdAt = now;
        f.updatedAt = now;
        return f;
    }

    private static FactItem findById(List<FactItem> facts, String id) {
        for (FactItem f : facts) if (id.equals(f.id)) return f;
        return null;
    }

    private static boolean hasNearExact(List<FactItem> facts, String content) {
        String norm = content.trim();
        for (FactItem f : facts) {
            if (f.content != null && f.content.trim().equalsIgnoreCase(norm)) return true;
        }
        return false;
    }

    private static void trimCapLocked(OwnerStore store) {
        int cap = Math.max(20, ConfigManager.get().rag.maxFactsPerOwner);
        if (store.facts.size() <= cap) return;
        store.facts.sort(Comparator.comparingLong(f -> Math.max(f.updatedAt, f.createdAt)));
        while (store.facts.size() > cap) store.facts.remove(0);
    }

    private static String normalizeCategory(String raw) {
        String c = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (c) {
            case "profile", "preference", "milestone", "location", "plan", "relationship" -> c;
            default -> "milestone";
        };
    }

    private static String categoryLabel(String cat) {
        return switch (cat == null ? "" : cat) {
            case "profile" -> "印象";
            case "preference" -> "喜好";
            case "location" -> "地点";
            case "plan" -> "约定";
            case "relationship" -> "羁绊";
            default -> "经历";
        };
    }

    private static String relativeAge(long nowMs, long tsMs) {
        if (tsMs <= 0) return "以前";
        long days = Math.max(0L, (nowMs - tsMs) / 86_400_000L);
        if (days == 0) return "今天";
        if (days == 1) return "昨天";
        return days + "天前";
    }

    private static String optStr(JsonObject obj, String key) {
        return (obj.has(key) && obj.get(key).isJsonPrimitive()) ? obj.get(key).getAsString().trim() : "";
    }

    private static void submitSafe(Runnable task) {
        try {
            worker().submit(() -> {
                try { task.run(); } catch (Exception e) {
                    LOGGER.warn("[elara] RAG worker error: {}", e.toString());
                }
            });
        } catch (Exception ignored) {}
    }

    private static OwnerStore storeOf(UUID ownerId) {
        return STORES.computeIfAbsent(ownerId, RagMemoryEngine::load);
    }

    private static Path fileOf(UUID ownerId) {
        Path d = dir;
        return d == null ? null : d.resolve("rag-" + ownerId + ".json");
    }

    private static OwnerStore load(UUID ownerId) {
        Path f = fileOf(ownerId);
        if (f == null || Files.notExists(f)) return new OwnerStore();
        try {
            OwnerStore s = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), OwnerStore.class);
            if (s == null) s = new OwnerStore();
            if (s.facts == null) s.facts = new ArrayList<>();
            return s;
        } catch (Exception e) {
            LOGGER.warn("[elara] failed to load RAG store for {}: {}", ownerId, e.toString());
            return new OwnerStore();
        }
    }

    private static void save(UUID ownerId, OwnerStore store) {
        Path f = fileOf(ownerId);
        if (f == null) return;
        String json;
        synchronized (store) {
            json = GSON.toJson(store);
        }
        try {
            Files.createDirectories(f.getParent());
            Files.writeString(f, json, StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("[elara] failed to save RAG store for {}: {}", ownerId, e.toString());
        }
    }
}
