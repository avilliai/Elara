package xyz.apollodorus.elara.ai;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.bridge.EridanusBridge;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.ItemAppraiser;
import xyz.apollodorus.elara.entity.work.WorkUtil;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Elara's dual-model conversational &amp; tool-orchestrating LLM brain:
 * <ul>
 *   <li>Multi-round tool calling (up to 3 sequential rounds per turn)</li>
 *   <li>Uses primary {@code llm.model} for rich chat and {@code llm.fastModel} for memory compaction</li>
 *   <li>Coalesces rapid-fire player messages into one coherent reply</li>
 *   <li>Exposes {@link #handleExternalChat} for Eridanus QQ Bot Bridge integration</li>
 * </ul>
 */
public final class ChatBrain {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/brain");
    private static final Gson GSON = new Gson();
    private static final int MAX_TOOL_ROUNDS = 3;
    private static final int MERGE_CAP = 6;
    private static final int RECENT_MAX = 8;

    private final LlmClient llm = new LlmClient();
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, Inbox> inboxes = new ConcurrentHashMap<>();
    private final Set<UUID> proactivePending = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Deque<String>> recentLines = new ConcurrentHashMap<>();
    private ExecutorService executor;

    public ChatBrain() {
        initExecutor();
    }

    public LlmClient llm() {
        return llm;
    }

    private synchronized void initExecutor() {
        if (this.executor == null || this.executor.isShutdown() || this.executor.isTerminated()) {
            AtomicInteger n = new AtomicInteger();
            this.executor = Executors.newFixedThreadPool(3, r -> {
                Thread t = new Thread(r, "elara-brain-" + n.incrementAndGet());
                t.setDaemon(true);
                return t;
            });
        }
    }

    public synchronized ExecutorService getExecutor() {
        initExecutor();
        return this.executor;
    }

    public boolean isPlayerBusy(UUID playerId) {
        return isHandlingChat(playerId);
    }

    /** Called on the server thread when a nearby player sends normal Minecraft chat. */
    public void handleChat(ServerPlayerEntity player, ElaraEntity elara, String message) {
        UUID id = player.getUuid();
        MoodManager.notePlayerChatted(elara);
        MinecraftServer server = elara.getEntityWorld().getServer();
        if (server == null) return;

        // Forward to Eridanus QQ Bridge if enabled; if useEridanusBrainForChat is on & WS connected, Eridanus replies directly!
        if (EridanusBridge.onPlayerChat(player, elara, message)) {
            return;
        }

        Inbox inbox = inboxes.computeIfAbsent(id, k -> new Inbox());
        boolean startWorker;
        synchronized (inbox) {
            inbox.messages.add(message);
            while (inbox.messages.size() > MERGE_CAP) inbox.messages.remove(0);
            inbox.epoch++;
            startWorker = !inbox.running;
            if (startWorker) inbox.running = true;
        }
        LOGGER.info("[elara] <- {}: {}", player.getName().getString(), message);
        if (startWorker) {
            try {
                getExecutor().submit(() -> runInbox(server, elara, player, id, inbox));
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                synchronized (inbox) { inbox.running = false; }
            }
        }
    }

    /** External bridge entry point (e.g. from Eridanus QQ Bot HTTP/WS bridge). */
    public void handleExternalChat(MinecraftServer server, ElaraEntity elara, String senderName,
                                   String message, Consumer<String> onReply) {
        getExecutor().submit(() -> {
            try {
                ServerPlayerEntity owner = elara.getOwner() instanceof ServerPlayerEntity sp ? sp : null;
                String ctx = server.submit(() -> buildContext(elara, owner)).get();
                UUID sessionKey = owner != null ? owner.getUuid() : elara.getUuid();
                Reply r = orchestrate(server, elara, owner, sessionKey, "[来自QQ跨端消息 · " + senderName + "] " + message, ctx);
                String text = r.finalReply() != null ? r.finalReply() : "唔，我这边接口还没配好呢";
                recordSpoken(elara.getUuid(), text);
                RagMemoryEngine.recordTurn(sessionKey, senderName, message, text);
                server.execute(() -> SpeechBus.speak(elara, text));
                if (onReply != null) onReply.accept(text);
            } catch (Exception e) {
                LOGGER.warn("[elara] external chat error: {}", e.toString());
                if (onReply != null) onReply.accept("刚才走神了，待会儿再说呀~");
            }
        });
    }

    private void runInbox(MinecraftServer server, ElaraEntity elara, ServerPlayerEntity player, UUID id, Inbox inbox) {
        try {
            while (true) {
                int startEpoch;
                String merged;
                synchronized (inbox) {
                    if (inbox.messages.isEmpty()) { inbox.running = false; return; }
                    startEpoch = inbox.epoch;
                    merged = String.join("\n", inbox.messages);
                }

                String context;
                try {
                    context = server.submit(() -> buildContext(elara, player)).get();
                } catch (Exception e) {
                    synchronized (inbox) { inbox.messages.clear(); inbox.running = false; }
                    return;
                }

                Reply reply;
                try {
                    reply = orchestrate(server, elara, player, id, merged, context);
                } catch (Exception e) {
                    LOGGER.warn("[elara] brain error: {}", e.toString());
                    synchronized (inbox) { inbox.messages.clear(); inbox.running = false; }
                    server.execute(() -> SpeechBus.speak(elara, "刚才稍微走神啦，你再说一遍嘛~"));
                    return;
                }

                boolean deliverNow;
                synchronized (inbox) {
                    if (inbox.epoch == startEpoch) {
                        inbox.messages.clear();
                        deliverNow = true;
                    } else {
                        deliverNow = false;
                    }
                }
                if (deliverNow) deliver(server, elara, player, reply);
            }
        } catch (Exception e) {
            synchronized (inbox) { inbox.running = false; }
        }
    }

    private Reply orchestrate(MinecraftServer server, ElaraEntity elara, ServerPlayerEntity player,
                              UUID sessionId, String message, String context) {
        ElaraConfig cfg = ConfigManager.get();
        if (!llm.isConfigured()) {
            return new Reply(msg("user", message), "先在面板或 config/elara.json 里把 LLM 接口和模型填上嘛~");
        }
        boolean useTools = cfg.llm.toolsEnabled;
        Session session = session(sessionId);

        String system = cfg.fillName(elara.isFormTwo() ? cfg.llm.systemPromptForm2 : cfg.llm.systemPrompt)
            + "\n\n[环境]\n" + context;
        if (!session.memory.isBlank()) system += "\n\n[关于你和他的记忆]\n" + session.memory;
        system += episodicBlock(sessionId);
        system += RagMemoryEngine.recallBlock(sessionId, message);
        system += recentBlock(elara.getUuid());

        JsonArray messages = new JsonArray();
        messages.add(msg("system", system));
        for (JsonObject h : session.window) messages.add(h);
        JsonObject userMsg = msg("user", message);
        messages.add(userMsg);

        boolean attachTools = useTools && shouldAttachTools(message);
        JsonArray toolDefs = attachTools ? Tools.definitions() : null;
        String reply = null;

        // If the primary model gateway degrades OpenAI tool requests (e.g. falls back to ministral-3-3b),
        // route tool execution cleanly through fastModel (when configured) and let the primary model
        // speak Elara's natural reply with zero `tools` payload!
        if (attachTools && llm.isToolsDegradedForPrimary() && llm.hasDistinctFastModel()) {
            String toolNote = runFastToolRouter(server, elara, player, context, message, toolDefs);
            if (toolNote != null && !toolNote.isBlank()) {
                JsonObject updatedSys = msg("system", system + "\n\n[你刚刚执行的游戏动作结果，请自然地回应玩家]\n" + toolNote);
                messages.set(0, updatedSys);
            }
            JsonObject assistant = llm.complete(messages, null);
            if (assistant == null) return new Reply(userMsg, null);
            reply = sanitizeReply(getString(assistant, "content"));
            if (reply == null || reply.isBlank()) reply = "嗯？刚才没听清，再说一次嘛~";
            return new Reply(userMsg, reply);
        }

        for (int round = 0; round <= MAX_TOOL_ROUNDS; round++) {
            boolean allowToolsThisRound = attachTools && round < MAX_TOOL_ROUNDS;
            JsonObject assistant = llm.complete(messages, allowToolsThisRound ? toolDefs : null);
            if (assistant == null) {
                if (reply != null && !reply.isBlank()) break;
                return new Reply(userMsg, null);
            }

            String content = getString(assistant, "content");
            if (content != null && !content.isBlank()) reply = content;

            JsonArray toolCalls = assistant.has("tool_calls") && assistant.get("tool_calls").isJsonArray()
                ? assistant.getAsJsonArray("tool_calls") : null;

            if (!allowToolsThisRound || toolCalls == null || toolCalls.isEmpty()) break;

            messages.add(assistant);
            for (JsonElement el : toolCalls) {
                JsonObject call = el.getAsJsonObject();
                JsonObject fn = call.getAsJsonObject("function");
                String name = getString(fn, "name");
                JsonObject args = parseArgs(getString(fn, "arguments"));
                LOGGER.info("[elara] tool(r{}) {} {}", round + 1, name, args);
                String result = Tools.execute(server, elara, player, name, args);
                JsonObject toolMsg = new JsonObject();
                toolMsg.addProperty("role", "tool");
                toolMsg.addProperty("tool_call_id", getString(call, "id"));
                toolMsg.addProperty("content", result);
                messages.add(toolMsg);
            }
        }

        reply = sanitizeReply(reply);
        if (reply == null || reply.isBlank()) {
            reply = "嗯？刚才没听清，再说一次嘛~";
        }
        return new Reply(userMsg, reply);
    }

    /** Skips attaching the heavy 37-tool schema for pure short greetings / identity chitchat ("hi", "你是谁", "在吗"). */
    private static boolean shouldAttachTools(String message) {
        if (message == null) return false;
        String s = message.trim().toLowerCase(Locale.ROOT);
        if (s.length() > 14) return true;
        if (s.matches("^(hi+|hey+|hello+|yo+|你好|哈喽|嗨|在吗|在不在|你是谁|你叫什么|早安|晚安|早上好|晚上好|下午好|测试|test|1+|\\?+|？+)$")) {
            return false;
        }
        return true;
    }

    /** Lightweight tool-routing helper using {@code fastModel} when primary chat model rejects native tool schemas. */
    private String runFastToolRouter(MinecraftServer server, ElaraEntity elara, ServerPlayerEntity player,
                                     String context, String userMessage, JsonArray toolDefs) {
        try {
            JsonArray routerMsgs = new JsonArray();
            routerMsgs.add(msg("system",
                "你是 Minecraft 同伴 Elara 的动作工具路由器。根据玩家的话和当前环境，如果玩家明确要求执行游戏内动作（如跟随/停下/挖矿/收集/建造/给物品/探险/设家/查配方等），请调用对应工具；如果只是普通闲聊/问答，不要调用任何工具，直接回复 OK。\n\n[环境]\n" + context));
            routerMsgs.add(msg("user", userMessage));
            JsonObject fastResp = llm.completeFast(routerMsgs, toolDefs, 0.2);
            if (fastResp == null || !fastResp.has("tool_calls") || !fastResp.get("tool_calls").isJsonArray()) {
                return null;
            }
            JsonArray calls = fastResp.getAsJsonArray("tool_calls");
            if (calls.isEmpty()) return null;
            StringBuilder sb = new StringBuilder();
            for (JsonElement el : calls) {
                JsonObject call = el.getAsJsonObject();
                JsonObject fn = call.getAsJsonObject("function");
                String name = getString(fn, "name");
                JsonObject args = parseArgs(getString(fn, "arguments"));
                LOGGER.info("[elara] fast-routed tool {} {}", name, args);
                String result = Tools.execute(server, elara, player, name, args);
                sb.append("- ").append(name).append(": ").append(result).append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            LOGGER.debug("[elara] fast tool router skipped: {}", e.toString());
            return null;
        }
    }

    private void deliver(MinecraftServer server, ElaraEntity elara, ServerPlayerEntity player, Reply reply) {
        if (reply.finalReply() == null) {
            server.execute(() -> SpeechBus.speak(elara, "网络好像卡了一下，等会儿再聊嘛~"));
            return;
        }
        ElaraConfig cfg = ConfigManager.get();
        Session session = session(player.getUuid());
        recordRound(session, reply.userMsg(), reply.finalReply(), cfg);
        recordSpoken(elara.getUuid(), reply.finalReply());

        LOGGER.info("[elara] -> {}: {}", player.getName().getString(), reply.finalReply());
        EridanusBridge.onCompanionReply(player, elara, reply.finalReply());
        RagMemoryEngine.recordTurn(player.getUuid(), player.getName().getString(),
            getString(reply.userMsg(), "content"), reply.finalReply());
        server.execute(() -> {
            elara.addAffection(1);
            SpeechBus.speak(elara, reply.finalReply());
        });
        maybeCompact(player.getUuid(), session, cfg);
    }

    public boolean proactive(ElaraEntity elara, String situation) {
        if (!llm.isConfigured()) return false;
        PlayerEntity owner = elara.getOwner();
        if (!(owner instanceof ServerPlayerEntity sp)) return false;
        UUID key = elara.getUuid();
        if (isHandlingChat(sp.getUuid()) || !proactivePending.add(key)) return false;
        MinecraftServer server = elara.getEntityWorld().getServer();
        if (server == null) { proactivePending.remove(key); return false; }

        String context = buildContext(elara, sp);
        final String memory = session(sp.getUuid()).memory;
        final UUID elaraId = elara.getUuid();
        final UUID ownerId = sp.getUuid();
        ElaraConfig cfg = ConfigManager.get();
        final boolean formTwo = elara.isFormTwo();

        try {
            getExecutor().submit(() -> {
                try {
                    String system = cfg.fillName(formTwo ? cfg.llm.ephemeralSystemForm2 : cfg.llm.ephemeralSystem)
                        + "\n\n[环境]\n" + context;
                    if (!memory.isBlank()) system += "\n\n[记忆]\n" + memory;
                    system += episodicBlock(ownerId);
                    system += recentBlock(elaraId);
                    system += "\n\n[此刻]\n" + situation;

                    JsonArray messages = new JsonArray();
                    messages.add(msg("system", system));
                    messages.add(msg("user", cfg.llm.proactiveUserPrompt));
                    JsonObject a = cfg.llm.useFastModelForProactive
                        ? llm.completeFast(messages, Math.min(cfg.llm.temperature, 0.55))
                        : llm.complete(messages, null);
                    String line = normalizeProactiveLine(a == null ? null : getString(a, "content"));
                    if (line != null && !line.isBlank()) {
                        recordSpoken(elaraId, line);
                        server.execute(() -> SpeechBus.speak(elara, line));
                    }
                } catch (Exception e) {
                    LOGGER.debug("[elara] proactive error: {}", e.toString());
                } finally {
                    proactivePending.remove(key);
                }
            });
            return true;
        } catch (java.util.concurrent.RejectedExecutionException rej) {
            proactivePending.remove(key);
            return false;
        }
    }

    public String buildContext(ElaraEntity elara, ServerPlayerEntity player) {
        BlockPos pos = elara.getBlockPos();
        long tod = elara.getEntityWorld().getTimeOfDay() % 24000L;
        String daypart = tod < 12000 ? "白天" : (tod < 13000 ? "黄昏" : "夜晚");
        String weather = elara.getEntityWorld().isThundering() ? "雷雨"
            : (elara.getEntityWorld().isRaining() ? "下雨" : "晴天");
        String biome = elara.getEntityWorld().getBiome(pos).getKey().map(k -> k.getValue().getPath()).orElse("unknown");
        int hostiles = countHostiles(elara);

        StringBuilder sb = new StringBuilder();
        sb.append("你的生命：").append((int) elara.getHealth()).append('/').append((int) elara.getMaxHealth())
          .append("，模式：").append(elara.isFormTwo() ? "认真作战状态" : "日常状态")
          .append("，蓄力层数：").append(elara.getStarSigils()).append("/3\n");
        sb.append("你的坐标：(").append(pos.getX()).append(", ").append(pos.getY()).append(", ").append(pos.getZ())
          .append(")，群系：").append(biome).append("，").append(daypart).append("，天气：").append(weather).append('\n');
        if (player != null) {
            sb.append("玩家「").append(player.getName().getString()).append("」距你约 ")
              .append(String.format("%.1f", elara.distanceTo(player))).append(" 格，生命 ")
              .append((int) player.getHealth()).append('/').append((int) player.getMaxHealth())
              .append("，饥饿 ").append(player.getHungerManager().getFoodLevel()).append("/20，手持 ")
              .append(heldItemName(player)).append("，所在 ").append(dimensionName(player)).append('\n');
        }
        sb.append("你的状态：").append(elara.isFollowing() ? "跟随玩家" : (elara.isGarrisoned() ? "驻守中" : "原地待命"))
          .append("，正在「").append(elara.getActivity()).append("」，护卫").append(elara.isCombatEnabled() ? "开" : "关")
          .append("，采集").append(elara.isGatherEnabled() ? "开" : "关")
          .append(elara.getHomePos() != null ? "，已设家" : "，未设家").append('\n');
        sb.append("附近敌对生物：").append(hostiles > 0 ? hostiles + " 只" : "无").append('\n');
        sb.append("你手持：").append(heldItemName(elara)).append("，背包：").append(inventorySummary(elara)).append('\n');
        sb.append("好感度：").append(elara.getAffection()).append("/100（").append(elara.affectionTier()).append("）");
        return sb.toString();
    }

    private void maybeCompact(UUID playerId, Session session, ElaraConfig cfg) {
        if (session.roundsSinceCompact < Math.max(5, cfg.llm.compressAfterRounds)) return;
        session.roundsSinceCompact = 0;
        StringBuilder transcript = new StringBuilder();
        if (!session.memory.isBlank()) transcript.append("旧记忆：").append(session.memory).append('\n');
        for (JsonObject m : session.window) {
            transcript.append(getString(m, "role")).append(": ").append(getString(m, "content")).append('\n');
        }
        JsonArray msgs = new JsonArray();
        msgs.add(msg("system", "请把以下对话压缩成不超过 " + cfg.llm.memoryMaxChars + " 字的中文要点记忆，保留约定、偏好、事件和情感变化，不加多余客套。"));
        msgs.add(msg("user", transcript.toString()));
        // Always use fastModel for background memory compaction!
        JsonObject res = llm.completeFast(msgs, 0.3);
        String summary = res == null ? null : getString(res, "content");
        if (summary != null && !summary.isBlank()) {
            session.memory = summary.trim();
            MemoryStore.saveSummary(playerId, session.memory);
        }
    }

    private void recordRound(Session s, JsonObject userMsg, String reply, ElaraConfig cfg) {
        s.window.add(userMsg);
        s.window.add(msg("assistant", reply));
        s.roundsSinceCompact++;
        int maxMsgs = Math.max(4, cfg.llm.maxHistory * 2);
        while (s.window.size() > maxMsgs) s.window.remove(0);
    }

    public void recordSpoken(UUID elaraId, String line) {
        if (line == null || line.isBlank()) return;
        Deque<String> q = recentLines.computeIfAbsent(elaraId, k -> new ArrayDeque<>());
        synchronized (q) {
            q.remove(line);
            q.addLast(line);
            while (q.size() > RECENT_MAX) q.removeFirst();
        }
    }

    private String recentBlock(UUID elaraId) {
        Deque<String> q = recentLines.get(elaraId);
        if (q == null || q.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("\n\n[你最近已经说过，别重复相似句式]\n");
        synchronized (q) {
            for (String s : q) sb.append("- ").append(s).append('\n');
        }
        return sb.toString();
    }

    private String episodicBlock(UUID ownerId) {
        List<String> eps = MemoryStore.recentEpisodes(ownerId);
        if (eps == null || eps.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("\n\n[你们最近一起经历的事]\n");
        for (String e : eps) sb.append("- ").append(e).append('\n');
        return sb.toString();
    }

    private Session session(UUID playerId) {
        return sessions.computeIfAbsent(playerId, id -> {
            Session s = new Session();
            String saved = MemoryStore.loadSummary(id);
            if (saved != null) s.memory = saved;
            return s;
        });
    }

    private boolean isHandlingChat(UUID playerId) {
        Inbox inbox = inboxes.get(playerId);
        if (inbox == null) return false;
        synchronized (inbox) { return inbox.running; }
    }

    public void clearHistory(UUID id) { sessions.remove(id); }

    public void shutdown() {
        if (executor != null) executor.shutdownNow();
    }

    private static String sanitizeReply(String reply) {
        if (reply == null) return null;
        reply = reply.replaceAll("(?i)\\[助手此前请求函数调用\\][^\\n\\r]*", "")
            .replaceAll("(?i)arguments=\\{[^\\}]*\\}", "")
            .replaceAll("(?i)<tool_call>[^<]*</tool_call>", "")
            .trim();
        if (reply.matches("^[\\?\\？\\s\\.]{2,}$")) return null;
        return reply;
    }

    private static String normalizeProactiveLine(String reply) {
        reply = sanitizeReply(reply);
        if (reply == null) return null;
        int bar = reply.indexOf("||");
        if (bar >= 0) reply = reply.substring(0, bar).trim();
        if (reply.length() >= 2 && ((reply.startsWith("\"") && reply.endsWith("\"")) || (reply.startsWith("「") && reply.endsWith("」")))) {
            reply = reply.substring(1, reply.length() - 1).trim();
        }
        return reply;
    }

    private static int countHostiles(ElaraEntity elara) {
        return elara.getEntityWorld().getOtherEntities(elara, elara.getBoundingBox().expand(16.0), e -> e instanceof HostileEntity && e.isAlive()).size();
    }
    private static String heldItemName(ElaraEntity elara) {
        ItemStack m = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        return m.isEmpty() ? "空手" : WorkUtil.displayName(m.getItem());
    }
    private static String heldItemName(ServerPlayerEntity p) {
        ItemStack m = p.getMainHandStack();
        return m.isEmpty() ? "空手" : WorkUtil.displayName(m.getItem());
    }
    private static String dimensionName(ServerPlayerEntity p) {
        var k = p.getEntityWorld().getRegistryKey();
        return k == net.minecraft.world.World.NETHER ? "下界" : (k == net.minecraft.world.World.END ? "末地" : "主世界");
    }
    private static String inventorySummary(ElaraEntity elara) {
        Map<Item, Integer> agg = new LinkedHashMap<>();
        var inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty()) agg.merge(s.getItem(), s.getCount(), Integer::sum);
        }
        if (agg.isEmpty()) return "空空的";
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Map.Entry<Item, Integer> e : agg.entrySet()) {
            if (n++ >= 8) { sb.append("…"); break; }
            if (sb.length() > 0) sb.append("、");
            sb.append(WorkUtil.displayName(e.getKey())).append('x').append(e.getValue());
        }
        return sb.toString();
    }

    private static JsonObject msg(String role, String content) {
        JsonObject o = new JsonObject(); o.addProperty("role", role); o.addProperty("content", content); return o;
    }
    private static String getString(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }
    private static JsonObject parseArgs(String json) {
        if (json == null || json.isBlank()) return new JsonObject();
        try {
            JsonObject o = GSON.fromJson(json, JsonObject.class);
            return o != null ? o : new JsonObject();
        } catch (Exception e) { return new JsonObject(); }
    }

    private record Reply(JsonObject userMsg, String finalReply) {}
    private static final class Inbox { final List<String> messages = new ArrayList<>(); int epoch; boolean running; }
    private static final class Session { final List<JsonObject> window = new ArrayList<>(); String memory = ""; int roundsSinceCompact; }
}
