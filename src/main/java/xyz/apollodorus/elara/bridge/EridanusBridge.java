package xyz.apollodorus.elara.bridge;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.ai.MemoryStore;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.ai.Tools;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.item.ModItems;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

/**
 * Eridanus QQ Bot Bridge Layer — designed to seamlessly link a Minecraft server running Elara
 * with {@code Eridanus} ({@code web/multi_platform_hub.py}):
 * <ol>
 *   <li><b>OneBot v11 WebSocket Client</b>: connects to Eridanus MultiPlatformHub, emits standard
 *       OneBot v11 {@code GroupMessageEvent} payloads with {@code adapter_source="minecraft"} and
 *       bound QQ {@code user_id}, and relays inbound {@code send_group_msg} replies into Minecraft!</li>
 *   <li><b>Embedded Local HTTP JSON Bridge API</b> (opt-in): exposes {@code /api/v1/health},
 *       {@code /api/v1/status}, {@code /api/v1/chat}, {@code /api/v1/command},
 *       {@code /api/v1/memory}, {@code /api/v1/bindings} with Bearer token auth.</li>
 *   <li><b>Outbound Webhook Event Dispatcher</b>: pushes structured game events asynchronously.</li>
 * </ol>
 */
public final class EridanusBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/bridge");
    private static final Gson GSON = new Gson();
    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(6))
        .build();

    private static volatile MinecraftServer serverRef;
    private static volatile HttpServer httpServer;
    private static volatile WebSocket oneBotWs;
    private static ExecutorService ioExec;
    private static ScheduledExecutorService reconnectExec;

    private EridanusBridge() {}

    public static synchronized void start(MinecraftServer server) {
        stop();
        serverRef = server;
        PlayerBindingStore.init(server);

        ElaraConfig.Bridge cfg = ConfigManager.get().bridge;
        if (!cfg.enabled) {
            LOGGER.info("[elara/bridge] Eridanus bridge is disabled in config/elara.json (ready when enabled).");
            return;
        }

        ioExec = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "elara-bridge-io");
            t.setDaemon(true);
            return t;
        });

        if (cfg.httpEnabled) startHttpServer(cfg);
        if (cfg.oneBotWsUrl != null && !cfg.oneBotWsUrl.isBlank()) startOneBotClient(cfg);
    }

    public static synchronized void stop() {
        if (reconnectExec != null) { reconnectExec.shutdownNow(); reconnectExec = null; }
        if (oneBotWs != null) {
            try { oneBotWs.sendClose(WebSocket.NORMAL_CLOSURE, "server stopping"); } catch (Exception ignored) {}
            oneBotWs = null;
        }
        if (httpServer != null) {
            try { httpServer.stop(0); } catch (Exception ignored) {}
            httpServer = null;
        }
        if (ioExec != null) { ioExec.shutdownNow(); ioExec = null; }
        PlayerBindingStore.flush();
        serverRef = null;
    }

    public static String statusSummary() {
        ElaraConfig.Bridge cfg = ConfigManager.get().bridge;
        return "enabled=" + cfg.enabled
            + ", wsConnected=" + (oneBotWs != null)
            + ", httpRunning=" + (httpServer != null)
            + ", virtualGroup=" + cfg.virtualGroupId
            + ", bindings=" + PlayerBindingStore.snapshot().size();
    }

    /**
     * Called when a player chats near Elara.
     * @return true if Eridanus OneBot Hub owns the chat reply ({@code useEridanusBrainForChat} &amp; connected),
     *         false if Elara's local LLM brain should reply as usual.
     */
    public static boolean onPlayerChat(ServerPlayerEntity player, ElaraEntity companion, String message) {
        ElaraConfig.Bridge cfg = ConfigManager.get().bridge;
        if (!cfg.enabled) return false;

        long qqId = PlayerBindingStore.getQqId(player.getUuid(), cfg.defaultQqId);
        if (cfg.syncChatToEridanus && oneBotWs != null) {
            sendOneBotGroupMessage(cfg, qqId, player.getName().getString(), message);
        }
        if (cfg.syncEventsToEridanus) {
            postWebhook("player_chat", player, message);
        }
        return cfg.useEridanusBrainForChat && oneBotWs != null;
    }

    public static void onCompanionReply(ServerPlayerEntity player, ElaraEntity companion, String reply) {
        ElaraConfig.Bridge cfg = ConfigManager.get().bridge;
        if (!cfg.enabled || !cfg.syncEventsToEridanus) return;
        postWebhook("companion_reply", player, reply);
    }

    public static void notifyEvent(String eventType, PlayerEntity player, String detail) {
        ElaraConfig.Bridge cfg = ConfigManager.get().bridge;
        if (!cfg.enabled || !cfg.syncEventsToEridanus) return;
        postWebhook(eventType, player, detail);
    }

    // ---- OneBot v11 WebSocket Client (matches Eridanus MultiPlatformHub) ----

    private static void startOneBotClient(ElaraConfig.Bridge cfg) {
        connectOneBot(cfg);
        reconnectExec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "elara-bridge-ws-reconnect");
            t.setDaemon(true);
            return t;
        });
        reconnectExec.scheduleAtFixedRate(() -> {
            if (oneBotWs == null && ConfigManager.get().bridge.enabled) {
                connectOneBot(ConfigManager.get().bridge);
            }
        }, 15, 15, TimeUnit.SECONDS);
    }

    private static void connectOneBot(ElaraConfig.Bridge cfg) {
        if (cfg.oneBotWsUrl == null || cfg.oneBotWsUrl.isBlank()) return;
        try {
            WebSocket.Builder wb = HTTP.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(6));
            if (cfg.sharedSecret != null && !cfg.sharedSecret.isBlank()) {
                wb.header("Authorization", "Bearer " + cfg.sharedSecret.trim());
            }
            wb.buildAsync(URI.create(cfg.oneBotWsUrl.trim()), new OneBotListener())
                .whenComplete((ws, err) -> {
                    if (err != null) {
                        LOGGER.warn("[elara/bridge] OneBot WS connect failed: {}", err.toString());
                        oneBotWs = null;
                    } else {
                        oneBotWs = ws;
                        LOGGER.info("[elara/bridge] Connected to Eridanus OneBot Hub: {}", cfg.oneBotWsUrl);
                    }
                });
        } catch (Exception e) {
            LOGGER.warn("[elara/bridge] OneBot WS init error: {}", e.toString());
        }
    }

    private static void sendOneBotGroupMessage(ElaraConfig.Bridge cfg, long qqId, String nickname, String text) {
        WebSocket ws = oneBotWs;
        if (ws == null) return;
        long nowMs = System.currentTimeMillis();
        JsonObject seg = new JsonObject();
        seg.addProperty("type", "text");
        JsonObject data = new JsonObject();
        data.addProperty("text", text);
        seg.add("data", data);
        JsonArray msgArr = new JsonArray();
        msgArr.add(seg);

        JsonObject sender = new JsonObject();
        sender.addProperty("user_id", qqId);
        sender.addProperty("nickname", nickname);
        sender.addProperty("card", nickname);
        sender.addProperty("role", "member");

        JsonObject evt = new JsonObject();
        evt.addProperty("self_id", 1000000L);
        evt.addProperty("user_id", qqId);
        evt.addProperty("time", nowMs / 1000L);
        evt.addProperty("message_id", nowMs);
        evt.addProperty("real_id", (int) (nowMs % Integer.MAX_VALUE));
        evt.addProperty("message_seq", (int) (nowMs % Integer.MAX_VALUE));
        evt.addProperty("message_type", "group");
        evt.add("sender", sender);
        evt.addProperty("raw_message", text);
        evt.addProperty("sub_type", "normal");
        evt.add("message", msgArr);
        evt.addProperty("message_format", "array");
        evt.addProperty("post_type", "message");
        evt.addProperty("group_id", cfg.virtualGroupId);
        evt.addProperty("adapter_source", cfg.adapterSource);

        ws.sendText(GSON.toJson(evt), true);
    }

    private static final class OneBotListener implements WebSocket.Listener {
        private final StringBuilder buf = new StringBuilder();

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buf.append(data);
            if (last) {
                String msg = buf.toString();
                buf.setLength(0);
                handleInboundOneBot(msg);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            oneBotWs = null;
            LOGGER.info("[elara/bridge] OneBot WS closed ({}): {}", statusCode, reason);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            oneBotWs = null;
            LOGGER.warn("[elara/bridge] OneBot WS error: {}", error.toString());
        }
    }

    private static void handleInboundOneBot(String rawJson) {
        ElaraConfig.Bridge cfg = ConfigManager.get().bridge;
        MinecraftServer srv = serverRef;
        if (srv == null || !cfg.syncEridanusToMc) return;
        try {
            JsonObject obj = GSON.fromJson(rawJson, JsonObject.class);
            if (obj == null) return;
            String action = obj.has("action") ? obj.get("action").getAsString() : "";
            if (!"send_group_msg".equals(action) && !"send_msg".equals(action)) return;
            JsonObject params = obj.has("params") && obj.get("params").isJsonObject() ? obj.getAsJsonObject("params") : null;
            if (params == null) return;
            long gid = params.has("group_id") ? params.get("group_id").getAsLong() : -1L;
            if (gid != cfg.virtualGroupId) return;

            String text = extractOneBotText(params.get("message"));
            if (text.isBlank()) return;

            srv.execute(() -> {
                ElaraEntity companion = findPrimaryCompanion();
                if (companion != null) {
                    SpeechBus.speakImportant(companion, text);
                } else {
                    String name = ConfigManager.get().persona.displayName;
                    srv.getPlayerManager().broadcast(
                        Text.literal("[QQ·" + name + "] ").formatted(Formatting.AQUA)
                            .append(Text.literal(text).formatted(Formatting.WHITE)), false);
                }
            });
        } catch (Exception e) {
            LOGGER.debug("[elara/bridge] inbound parse error: {}", e.toString());
        }
    }

    private static String extractOneBotText(JsonElement el) {
        if (el == null || el.isJsonNull()) return "";
        if (el.isJsonPrimitive()) return el.getAsString();
        if (el.isJsonArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonElement item : el.getAsJsonArray()) {
                if (item.isJsonObject()) {
                    JsonObject o = item.getAsJsonObject();
                    if ("text".equals(o.has("type") ? o.get("type").getAsString() : "")
                        && o.has("data") && o.get("data").isJsonObject()) {
                        JsonObject d = o.getAsJsonObject("data");
                        if (d.has("text")) sb.append(d.get("text").getAsString());
                    }
                }
            }
            return sb.toString().trim();
        }
        return "";
    }

    // ---- Embedded HTTP JSON Bridge Server (for Eridanus Server-Side Plugin Integration) ----

    private static void startHttpServer(ElaraConfig.Bridge cfg) {
        try {
            HttpServer srv = HttpServer.create(new InetSocketAddress(cfg.httpHost, cfg.httpPort), 0);
            srv.createContext("/api/v1/health", ex -> handleHttp(ex, false, EridanusBridge::apiHealth));
            srv.createContext("/api/v1/status", ex -> handleHttp(ex, true, EridanusBridge::apiStatus));
            srv.createContext("/api/v1/chat", ex -> handleHttp(ex, true, EridanusBridge::apiChat));
            srv.createContext("/api/v1/command", ex -> handleHttp(ex, true, EridanusBridge::apiCommand));
            srv.createContext("/api/v1/memory", ex -> handleHttp(ex, true, EridanusBridge::apiMemory));
            srv.createContext("/api/v1/bindings", ex -> handleHttp(ex, true, EridanusBridge::apiBindings));
            srv.setExecutor(ioExec);
            srv.start();
            httpServer = srv;
            LOGGER.info("[elara/bridge] HTTP Bridge API listening on http://{}:{}", cfg.httpHost, cfg.httpPort);
        } catch (Exception e) {
            LOGGER.warn("[elara/bridge] failed to start HTTP bridge: {}", e.toString());
        }
    }

    @FunctionalInterface
    private interface ApiHandler {
        JsonObject handle(HttpExchange ex, String body) throws Exception;
    }

    private static void handleHttp(HttpExchange ex, boolean requireAuth, ApiHandler handler) throws IOException {
        try {
            if (requireAuth && !checkBearer(ex)) {
                sendJson(ex, 401, errorJson("unauthorized"));
                return;
            }
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            JsonObject res = handler.handle(ex, body);
            sendJson(ex, 200, res);
        } catch (Exception e) {
            sendJson(ex, 500, errorJson(e.toString()));
        }
    }

    private static boolean checkBearer(HttpExchange ex) {
        String secret = ConfigManager.get().bridge.sharedSecret;
        if (secret == null || secret.isBlank()) return true;
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        String xKey = ex.getRequestHeaders().getFirst("X-Bridge-Token");
        return ("Bearer " + secret).equals(auth) || secret.equals(xKey);
    }

    private static JsonObject apiHealth(HttpExchange ex, String body) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("mod", ElaraMod.MOD_ID);
        o.addProperty("companionName", ConfigManager.get().persona.displayName);
        o.addProperty("oneBotConnected", oneBotWs != null);
        return o;
    }

    private static JsonObject apiStatus(HttpExchange ex, String body) throws Exception {
        MinecraftServer srv = serverRef;
        if (srv == null) return errorJson("server_unavailable");
        return srv.submit(() -> {
            JsonObject o = new JsonObject();
            o.addProperty("ok", true);
            JsonArray players = new JsonArray();
            for (ServerPlayerEntity p : srv.getPlayerManager().getPlayerList()) {
                JsonObject po = new JsonObject();
                po.addProperty("name", p.getName().getString());
                po.addProperty("uuid", p.getUuidAsString());
                po.addProperty("qqId", PlayerBindingStore.getQqId(p.getUuid(), 0L));
                po.addProperty("hp", (int) p.getHealth());
                players.add(po);
            }
            o.add("players", players);

            JsonArray comps = new JsonArray();
            for (ElaraEntity c : ElaraEntity.ACTIVE) {
                if (c.isRemoved() || !c.isAlive()) continue;
                JsonObject co = new JsonObject();
                co.addProperty("uuid", c.getUuidAsString());
                co.addProperty("hp", (int) c.getHealth());
                co.addProperty("maxHp", (int) c.getMaxHealth());
                co.addProperty("formTwo", c.isFormTwo());
                co.addProperty("energy", c.getEnergy());
                co.addProperty("starSigils", c.getStarSigils());
                co.addProperty("animId", c.getAnimId());
                co.addProperty("inCombat", c.getTarget() != null && c.getTarget().isAlive());
                co.addProperty("affection", c.getAffection());
                co.addProperty("activity", c.getActivity());
                co.addProperty("x", c.getBlockX());
                co.addProperty("y", c.getBlockY());
                co.addProperty("z", c.getBlockZ());
                comps.add(co);
            }
            o.add("companions", comps);
            return o;
        }).get(5, TimeUnit.SECONDS);
    }

    private static JsonObject apiChat(HttpExchange ex, String body) throws Exception {
        MinecraftServer srv = serverRef;
        if (srv == null || ElaraMod.BRAIN == null) return errorJson("brain_unavailable");
        JsonObject req = GSON.fromJson(body, JsonObject.class);
        if (req == null || !req.has("message")) return errorJson("missing_message");
        String sender = req.has("sender") ? req.get("sender").getAsString() : "QQ用户";
        String message = req.get("message").getAsString();

        ElaraEntity comp = srv.submit(EridanusBridge::findPrimaryCompanion).get(3, TimeUnit.SECONDS);
        if (comp == null) return errorJson("no_active_companion");

        CompletableFuture<String> fut = new CompletableFuture<>();
        ElaraMod.BRAIN.handleExternalChat(srv, comp, sender, message, fut::complete);
        String reply = fut.get(30, TimeUnit.SECONDS);
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("reply", reply);
        return o;
    }

    private static JsonObject apiCommand(HttpExchange ex, String body) throws Exception {
        MinecraftServer srv = serverRef;
        if (srv == null) return errorJson("server_unavailable");
        JsonObject req = GSON.fromJson(body, JsonObject.class);
        if (req == null || !req.has("tool")) return errorJson("missing_tool");
        String tool = req.get("tool").getAsString();
        JsonObject args = req.has("args") && req.get("args").isJsonObject() ? req.getAsJsonObject("args") : new JsonObject();

        if ("summon".equals(tool)) {
            String targetPlayer = args.has("player") ? args.get("player").getAsString() : "";
            return srv.submit(() -> {
                ServerPlayerEntity p = targetPlayer.isBlank()
                    ? srv.getPlayerManager().getPlayerList().stream().findFirst().orElse(null)
                    : srv.getPlayerManager().getPlayer(targetPlayer);
                if (p == null) return errorJson("no_online_player");
                ElaraEntity existing = findPrimaryCompanion();
                if (existing != null) {
                    JsonObject o = new JsonObject();
                    o.addProperty("ok", true);
                    o.addProperty("result", "already_active");
                    o.addProperty("uuid", existing.getUuidAsString());
                    return o;
                }
                ElaraEntity comp = ElaraEntities.COMPANION.spawn((ServerWorld) p.getEntityWorld(), p.getBlockPos(), SpawnReason.COMMAND);
                if (comp == null) return errorJson("spawn_failed");
                comp.setOwnerUuid(p.getUuid());
                comp.setFollowing(true);
                comp.getInventory().addStack(new ItemStack(ModItems.STARBELL_STAFF));
                comp.equipSignatureWeapon();
                JsonObject o = new JsonObject();
                o.addProperty("ok", true);
                o.addProperty("result", "summoned");
                o.addProperty("uuid", comp.getUuidAsString());
                return o;
            }).get(5, TimeUnit.SECONDS);
        }

        ElaraEntity comp = srv.submit(EridanusBridge::findPrimaryCompanion).get(3, TimeUnit.SECONDS);
        if (comp == null) return errorJson("no_active_companion");
        if ("say".equals(tool)) {
            String text = args.has("text") ? args.get("text").getAsString() : "";
            if (text.isBlank()) return errorJson("missing_text");
            srv.execute(() -> SpeechBus.speakImportant(comp, text));
            JsonObject o = new JsonObject();
            o.addProperty("ok", true);
            o.addProperty("result", "spoken");
            return o;
        }
        ServerPlayerEntity owner = comp.getOwner() instanceof ServerPlayerEntity sp ? sp : null;
        String res = Tools.execute(srv, comp, owner, tool, args);
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("result", res);
        return o;
    }

    private static JsonObject apiMemory(HttpExchange ex, String body) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        if ("POST".equalsIgnoreCase(ex.getRequestMethod()) && body != null && !body.isBlank()) {
            JsonObject req = GSON.fromJson(body, JsonObject.class);
            if (req != null && req.has("episode")) {
                ElaraEntity c = findPrimaryCompanion();
                if (c != null) MemoryStore.record(c, "[QQ记忆同步] " + req.get("episode").getAsString());
            }
            return o;
        }
        ElaraEntity c = findPrimaryCompanion();
        UUID ownerId = (c != null && c.getOwnerUuid() != null) ? c.getOwnerUuid() : null;
        o.addProperty("summary", ownerId != null ? String.valueOf(MemoryStore.loadSummary(ownerId)) : "");
        JsonArray eps = new JsonArray();
        if (ownerId != null) {
            for (String ep : MemoryStore.recentEpisodes(ownerId)) eps.add(ep);
        }
        o.add("episodes", eps);
        return o;
    }

    private static JsonObject apiBindings(HttpExchange ex, String body) throws Exception {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod()) && body != null && !body.isBlank()) {
            JsonObject req = GSON.fromJson(body, JsonObject.class);
            if (req != null && req.has("qqId")) {
                long qqId = req.get("qqId").getAsLong();
                UUID playerUuid = null;
                if (req.has("uuid")) {
                    playerUuid = UUID.fromString(req.get("uuid").getAsString());
                } else if (req.has("player") && serverRef != null) {
                    String name = req.get("player").getAsString();
                    playerUuid = serverRef.submit(() -> {
                        ServerPlayerEntity p = serverRef.getPlayerManager().getPlayer(name);
                        return p != null ? p.getUuid() : null;
                    }).get(3, TimeUnit.SECONDS);
                }
                if (playerUuid == null) return errorJson("player_not_found");
                if (qqId <= 0) PlayerBindingStore.unbind(playerUuid);
                else PlayerBindingStore.bind(playerUuid, qqId);
            }
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        JsonObject map = new JsonObject();
        for (Map.Entry<UUID, Long> e : PlayerBindingStore.snapshot().entrySet()) {
            map.addProperty(e.getKey().toString(), e.getValue());
        }
        o.add("bindings", map);
        return o;
    }

    private static void postWebhook(String eventType, PlayerEntity player, String detail) {
        ElaraConfig.Bridge cfg = ConfigManager.get().bridge;
        if (cfg.webhookUrl == null || cfg.webhookUrl.isBlank() || ioExec == null) return;
        JsonObject payload = new JsonObject();
        payload.addProperty("event", eventType);
        payload.addProperty("adapter_source", cfg.adapterSource);
        payload.addProperty("virtual_group_id", cfg.virtualGroupId);
        payload.addProperty("timestamp", System.currentTimeMillis());
        if (player != null) {
            payload.addProperty("player_name", player.getName().getString());
            payload.addProperty("player_uuid", player.getUuidAsString());
            payload.addProperty("qq_user_id", PlayerBindingStore.getQqId(player.getUuid(), cfg.defaultQqId));
        }
        payload.addProperty("detail", detail == null ? "" : detail);

        ioExec.submit(() -> {
            try {
                HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(cfg.webhookUrl.trim()))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json; charset=utf-8");
                if (cfg.sharedSecret != null && !cfg.sharedSecret.isBlank()) {
                    rb.header("Authorization", "Bearer " + cfg.sharedSecret.trim());
                }
                HTTP.send(rb.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8)).build(),
                    HttpResponse.BodyHandlers.discarding());
            } catch (Exception e) {
                LOGGER.debug("[elara/bridge] webhook {} failed: {}", eventType, e.toString());
            }
        });
    }

    private static ElaraEntity findPrimaryCompanion() {
        for (ElaraEntity c : ElaraEntity.ACTIVE) {
            if (!c.isRemoved() && c.isAlive()) return c;
        }
        return null;
    }

    private static void sendJson(HttpExchange ex, int status, JsonObject obj) throws IOException {
        byte[] bytes = GSON.toJson(obj).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    private static JsonObject errorJson(String msg) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", msg);
        return o;
    }
}
