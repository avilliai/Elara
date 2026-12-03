package xyz.apollodorus.elara.ai;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.BoatUtil;
import xyz.apollodorus.elara.entity.work.WorkUtil;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Autonomous "Play Together" Companion Planner powered by {@code llm.fastModel}!
 * Periodically observes what the player is doing (mining, chopping, hurt/hungry, boating, smelting,
 * exploring in the dark, nightfall, resting at home) and takes natural cooperative initiative
 * without needing micromanagement — making Elara feel like a real co-op partner.
 */
public final class CompanionPlanner {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/planner");
    private static final Gson GSON = new Gson();
    private static final Set<UUID> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Long> LAST_DECISION_TICK = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_SPEECH_TICK = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_AUTO_SMELT_TICK = new ConcurrentHashMap<>();
    private static final long AUTO_SMELT_COOLDOWN_TICKS = 6000L; // 5 minutes between autonomous ambient smelts

    private static final String PLANNER_SYSTEM = String.join("\n",
        "你是 Minecraft 联机同伴 Elara 的快速协同决策器。根据当前玩家和你的状态，决定此刻最自然、最有帮助的一个小行动。",
        "严格只输出一行合法 JSON，不要 markdown 代码块，不要解释：",
        "{\"action\":\"<动作>\",\"say\":\"<可选极短口语≤14字，不需要说话就留空字符串>\"}",
        "允许的 action（绝大多数平淡时刻请选 none，别瞎忙活打扰玩家）：",
        "- none: 保持现状（最常见）",
        "- share_food: 玩家饥饿≤12或血量偏低，且你背包有食物时主动递给他",
        "- share_torches: 处于较暗环境且你背包有火把时递给玩家",
        "- mine_nearby_ore: 玩家在地下拿着镐子且附近有矿石，你没在忙任务时顺手一起挖一点（4-6块）",
        "- chop_nearby_wood: 玩家拿着斧头且附近有原木，你没在忙任务时顺手一起砍几棵",
        "- smelt_nearby: 仅限在家附近（nearHome=true）、完全空闲且背包有大量生矿/生肉时顺手烧一次（下矿探险途中禁止选此项）",
        "- board_boat: 玩家在船上且你不在船上时赶紧上船同行",
        "- leave_boat: 玩家已经下船但你还坐在船上时跟着下船",
        "- hunt_food: 玩家很饿且你们背包都没食物、附近有猪牛羊鸡时帮忙打猎",
        "- harvest_nearby: 附近有成熟庄稼且空闲时顺手收割补种",
        "- sleep_now: 已经入夜、在家附近且附近有床、没有怪物时去床上眯一会儿",
        "- go_fishing: 玩家在岸边逗留、你有鱼竿且空闲时顺便钓会儿鱼",
        "say 风格：甜俏轻快少女口语，不要句号、不要动作描写、不要说“喵”。非必要留空 \"\"。"
    );

    private CompanionPlanner() {}

    public static void maybeThink(MinecraftServer server, ElaraEntity elara, ServerPlayerEntity owner, long tick) {
        ElaraConfig cfg = ConfigManager.get();
        if (!cfg.llm.fastDecisionEnabled || ElaraMod.BRAIN == null || !ElaraMod.BRAIN.llm().isConfigured()) return;
        if (elara.isRemoved() || !elara.isAlive() || elara.getTarget() != null || elara.isFormTwo() || elara.isSleeping()) return;
        if (elara.getTask() != null || elara.isIdleWorking() || elara.getActiveSmeltJob() != null
                || elara.getActiveBuildJob() != null || elara.getExpedition() != null || elara.getStationDuty() != null
                || elara.isGuiding() || elara.isGarrisoned()) return;
        if (ElaraMod.BRAIN.isPlayerBusy(owner.getUuid())) return;

        long interval = Math.max(8, cfg.llm.fastDecisionIntervalSeconds) * 20L;
        if (tick - LAST_DECISION_TICK.getOrDefault(elara.getUuid(), 0L) < interval) return;

        // Instant zero-latency reflexive co-op rule: player boarded/left a boat -> mirror immediately!
        if (owner.getVehicle() instanceof AbstractBoatEntity && !elara.hasVehicle() && elara.squaredDistanceTo(owner) <= 100.0) {
            if (BoatUtil.boardNearest(elara, 8.0)) {
                LAST_DECISION_TICK.put(elara.getUuid(), tick);
                return;
            }
        } else if (!(owner.getVehicle() instanceof AbstractBoatEntity) && elara.getVehicle() instanceof AbstractBoatEntity) {
            BoatUtil.disembark(elara);
            LAST_DECISION_TICK.put(elara.getUuid(), tick);
            return;
        }

        if (!IN_FLIGHT.add(elara.getUuid())) return;
        LAST_DECISION_TICK.put(elara.getUuid(), tick);

        String snapshot = buildCompactSnapshot(elara, owner);
        ElaraMod.BRAIN.getExecutor().submit(() -> {
            try {
                JsonArray msgs = new JsonArray();
                JsonObject sys = new JsonObject(); sys.addProperty("role", "system"); sys.addProperty("content", PLANNER_SYSTEM);
                JsonObject usr = new JsonObject(); usr.addProperty("role", "user"); usr.addProperty("content", snapshot);
                msgs.add(sys); msgs.add(usr);

                JsonObject resp = ElaraMod.BRAIN.llm().completeFast(msgs, 0.25);
                if (resp == null || !resp.has("content")) return;
                String raw = resp.get("content").getAsString();
                Decision d = parseDecision(raw);
                if (d == null || "none".equalsIgnoreCase(d.action)) return;

                server.execute(() -> executeDecision(server, elara, owner, d, tick));
            } catch (Exception e) {
                LOGGER.debug("[elara/planner] decision error: {}", e.toString());
            } finally {
                IN_FLIGHT.remove(elara.getUuid());
            }
        });
    }

    private static String buildCompactSnapshot(ElaraEntity elara, ServerPlayerEntity owner) {
        String envJson = Tools.inspectSurroundings(elara);
        ItemStack pMain = owner.getMainHandStack();
        boolean night = (elara.getEntityWorld().getTimeOfDay() % 24000L) >= 13000;
        boolean hasFood = hasEdibleFood(elara);
        boolean hasTorches = elara.countItem(Items.TORCH) > 0;
        boolean hasRod = elara.countItem(Items.FISHING_ROD) > 0;
        boolean hasRawSmeltable = elara.countItem(Items.RAW_IRON) > 0 || elara.countItem(Items.RAW_GOLD) > 0
            || elara.countItem(Items.RAW_COPPER) > 0 || elara.countItem(Items.BEEF) > 0 || elara.countItem(Items.PORKCHOP) > 0;

        JsonObject snap = new JsonObject();
        snap.addProperty("night", night);
        snap.addProperty("playerHp", (int) owner.getHealth());
        snap.addProperty("playerFood", owner.getHungerManager().getFoodLevel());
        snap.addProperty("playerHeld", pMain.isEmpty() ? "空手" : WorkUtil.displayName(pMain.getItem()));
        snap.addProperty("playerY", owner.getBlockY());
        snap.addProperty("playerInBoat", owner.getVehicle() instanceof AbstractBoatEntity);
        snap.addProperty("elaraInBoat", elara.getVehicle() instanceof AbstractBoatEntity);
        snap.addProperty("distance", Math.round(elara.distanceTo(owner)));
        snap.addProperty("elaraHasFood", hasFood);
        snap.addProperty("elaraHasTorches", hasTorches);
        snap.addProperty("elaraHasRod", hasRod);
        snap.addProperty("elaraHasRawSmeltable", hasRawSmeltable);
        snap.addProperty("nearHome", elara.getHomePos() != null && elara.getHomePos().getSquaredDistance(elara.getBlockPos()) < 400);
        snap.addProperty("surroundings", envJson);
        return snap.toString();
    }

    private static void executeDecision(MinecraftServer server, ElaraEntity elara, ServerPlayerEntity owner, Decision d, long tick) {
        if (elara.isRemoved() || !elara.isAlive() || elara.getTarget() != null
                || elara.getActiveSmeltJob() != null || elara.isIdleWorking() || elara.getTask() != null) return;
        boolean acted = false;
        JsonObject args = new JsonObject();

        switch (d.action) {
            case "share_food" -> {
                args.addProperty("category", "food");
                acted = Tools.execute(server, elara, owner, "share_supplies", args).contains("\"ok\":true");
            }
            case "share_torches" -> {
                args.addProperty("category", "torch");
                acted = Tools.execute(server, elara, owner, "share_supplies", args).contains("\"ok\":true");
            }
            case "mine_nearby_ore" -> {
                if (elara.isGatherEnabled()) {
                    args.addProperty("count", 5);
                    acted = Tools.execute(server, elara, owner, "mine_ore", args).contains("\"nearby\":true");
                    if (!acted) elara.clearTask();
                }
            }
            case "chop_nearby_wood" -> {
                if (elara.isGatherEnabled()) {
                    args.addProperty("count", 6);
                    acted = Tools.execute(server, elara, owner, "chop_logs", args).contains("\"nearby\":true");
                    if (!acted) elara.clearTask();
                }
            }
            case "smelt_nearby" -> {
                boolean nearHome = elara.getHomePos() != null
                    && elara.getHomePos().getSquaredDistance(elara.getBlockPos()) < 400;
                long lastSmelt = LAST_AUTO_SMELT_TICK.getOrDefault(elara.getUuid(), Long.MIN_VALUE / 2);
                if (nearHome && tick - lastSmelt >= AUTO_SMELT_COOLDOWN_TICKS) {
                    acted = Tools.execute(server, elara, owner, "smelt_item", args).contains("\"ok\":true");
                    if (acted) LAST_AUTO_SMELT_TICK.put(elara.getUuid(), tick);
                }
            }
            case "board_boat"   -> acted = BoatUtil.boardNearest(elara, 8.0);
            case "leave_boat"   -> acted = BoatUtil.disembark(elara);
            case "hunt_food"    -> acted = Tools.execute(server, elara, owner, "hunt_food", args).contains("\"ok\":true");
            case "harvest_nearby" -> {
                if (elara.isGatherEnabled()) {
                    acted = Tools.execute(server, elara, owner, "harvest_crops", args).contains("\"nearby\":true");
                    if (!acted) elara.clearTask();
                }
            }
            case "sleep_now"    -> acted = Tools.execute(server, elara, owner, "sleep_now", args).contains("\"ok\":true");
            case "go_fishing"   -> acted = Tools.execute(server, elara, owner, "go_fishing", args).contains("\"waterNearby\":true");
            default -> {}
        }

        if (acted) {
            LOGGER.info("[elara/planner] autonomous co-op action={}", d.action);
            if (d.say != null && !d.say.isBlank() && tick - LAST_SPEECH_TICK.getOrDefault(elara.getUuid(), 0L) >= 900L) {
                LAST_SPEECH_TICK.put(elara.getUuid(), tick);
                String line = d.say.trim();
                if (line.length() <= 24) {
                    ElaraMod.BRAIN.recordSpoken(elara.getUuid(), line);
                    SpeechBus.speak(elara, line);
                }
            }
        }
    }

    private static boolean hasEdibleFood(ElaraEntity elara) {
        var inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && s.contains(net.minecraft.component.DataComponentTypes.FOOD)
                && !s.isOf(Items.ROTTEN_FLESH) && !s.isOf(Items.SPIDER_EYE)) return true;
        }
        return false;
    }

    private static Decision parseDecision(String raw) {
        if (raw == null || raw.isBlank()) return null;
        int s = raw.indexOf('{'), e = raw.lastIndexOf('}');
        if (s < 0 || e <= s) return null;
        try {
            JsonObject o = GSON.fromJson(raw.substring(s, e + 1), JsonObject.class);
            if (o == null || !o.has("action")) return null;
            String act = o.get("action").getAsString().trim();
            String say = o.has("say") && o.get("say").isJsonPrimitive() ? o.get("say").getAsString().trim() : "";
            return new Decision(act, say);
        } catch (Exception ex) {
            return null;
        }
    }

    private record Decision(String action, String say) {}
}
