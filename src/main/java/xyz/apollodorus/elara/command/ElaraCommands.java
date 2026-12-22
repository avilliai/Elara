package xyz.apollodorus.elara.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import com.google.gson.JsonObject;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.ai.Tools;
import xyz.apollodorus.elara.bridge.EridanusBridge;
import xyz.apollodorus.elara.bridge.PlayerBindingStore;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.DownedManager;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.ElaraEntity.Task;
import xyz.apollodorus.elara.entity.ReviveService;
import xyz.apollodorus.elara.entity.goal.WorkGoal;
import xyz.apollodorus.elara.entity.work.BoatUtil;
import xyz.apollodorus.elara.entity.work.WorkUtil;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.util.CompanionFinder;

/** /elara commands: summon, follow, stop, mine, chop, harvest, obtain, give, home, garrison, ult, bind, bridge, etc. */
public final class ElaraCommands {
    private ElaraCommands() {}

    public static void registerDispatcher(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(CommandManager.literal("elara")
                .then(CommandManager.literal("summon").executes(ElaraCommands::summon))
                .then(CommandManager.literal("come").executes(ctx -> claimAndFollow(ctx, "commands.elara.come")))
                .then(CommandManager.literal("follow").executes(ctx -> claimAndFollow(ctx, "commands.elara.follow")))
                .then(CommandManager.literal("stop").executes(ElaraCommands::stop))
                .then(CommandManager.literal("reload").executes(ElaraCommands::reload))
                .then(CommandManager.literal("harvest").executes(ctx -> setTask(ctx, Task.harvest(), "去收庄稼啦~")))
                .then(CommandManager.literal("home").executes(ElaraCommands::home))
                .then(CommandManager.literal("garrison").executes(ElaraCommands::garrison))
                .then(CommandManager.literal("revive").executes(ElaraCommands::revive))
                .then(CommandManager.literal("status").executes(ElaraCommands::status))
                .then(CommandManager.literal("accessories").executes(ElaraCommands::accessoriesStatus))
                .then(CommandManager.literal("queue")
                    .executes(ElaraCommands::queueList)
                    .then(CommandManager.literal("list").executes(ElaraCommands::queueList))
                    .then(CommandManager.literal("clear").executes(ElaraCommands::queueClear)))
                .then(CommandManager.literal("bridge").executes(ElaraCommands::bridgeStatus))
                .then(CommandManager.literal("bind")
                    .then(CommandManager.argument("qq", LongArgumentType.longArg(10000L))
                        .executes(ElaraCommands::bindQq)))
                .then(CommandManager.literal("unbind").executes(ElaraCommands::unbindQq))
                .then(CommandManager.literal("boat").executes(ElaraCommands::boat))
                .then(CommandManager.literal("dismount").executes(ElaraCommands::dismount))
                .then(CommandManager.literal("store").executes(ElaraCommands::store))
                .then(CommandManager.literal("release").executes(ElaraCommands::release))
                .then(CommandManager.literal("ult").executes(ElaraCommands::ult))
                .then(CommandManager.literal("beacon").executes(ElaraCommands::beacon))
                .then(CommandManager.literal("mine")
                    .executes(ctx -> setTask(ctx, Task.mine(defCount()), "去挖矿啦~"))
                    .then(CommandManager.argument("count", IntegerArgumentType.integer(1, 256))
                        .executes(ctx -> setTask(ctx, Task.mine(IntegerArgumentType.getInteger(ctx, "count")), "去挖矿啦~"))))
                .then(CommandManager.literal("chop")
                    .executes(ctx -> setTask(ctx, Task.chop(defCount()), "去砍树啦~"))
                    .then(CommandManager.argument("count", IntegerArgumentType.integer(1, 256))
                        .executes(ctx -> setTask(ctx, Task.chop(IntegerArgumentType.getInteger(ctx, "count")), "去砍树啦~"))))
                .then(CommandManager.literal("guard")
                    .then(CommandManager.literal("on").executes(ctx -> toggleGuard(ctx, true)))
                    .then(CommandManager.literal("off").executes(ctx -> toggleGuard(ctx, false))))
                .then(CommandManager.literal("gather")
                    .then(CommandManager.literal("on").executes(ctx -> toggleGather(ctx, true)))
                    .then(CommandManager.literal("off").executes(ctx -> toggleGather(ctx, false))))
                .then(CommandManager.literal("obtain")
                    .then(CommandManager.argument("item", StringArgumentType.string())
                        .executes(ctx -> obtain(ctx, 1))
                        .then(CommandManager.argument("count", IntegerArgumentType.integer(1, 256))
                            .executes(ctx -> obtain(ctx, IntegerArgumentType.getInteger(ctx, "count"))))))
                .then(CommandManager.literal("give")
                    .then(CommandManager.argument("item", StringArgumentType.string())
                        .executes(ctx -> give(ctx, Integer.MAX_VALUE))
                        .then(CommandManager.argument("count", IntegerArgumentType.integer(1, 256))
                            .executes(ctx -> give(ctx, IntegerArgumentType.getInteger(ctx, "count"))))))
                .then(CommandManager.literal("build")
                    .then(CommandManager.argument("blueprint", StringArgumentType.string())
                        .executes(ctx -> buildCmd(ctx, 0))
                        .then(CommandManager.argument("size", IntegerArgumentType.integer(2, 24))
                            .executes(ctx -> buildCmd(ctx, IntegerArgumentType.getInteger(ctx, "size"))))))
                .then(CommandManager.literal("learnbuild")
                    .then(CommandManager.argument("name", StringArgumentType.string())
                        .executes(ctx -> learnBuildCmd(ctx, 4))
                        .then(CommandManager.argument("radius", IntegerArgumentType.integer(2, 10))
                            .executes(ctx -> learnBuildCmd(ctx, IntegerArgumentType.getInteger(ctx, "radius"))))))
                .then(CommandManager.literal("operate")
                    .executes(ctx -> operateCmd(ctx, ""))
                    .then(CommandManager.argument("block", StringArgumentType.greedyString())
                        .executes(ctx -> operateCmd(ctx, StringArgumentType.getString(ctx, "block")))))
                .then(CommandManager.literal("explore")
                    .executes(ctx -> exploreCmd(ctx, "scout", 72))
                    .then(CommandManager.literal("roam")
                        .executes(ctx -> exploreCmd(ctx, "roam", 56)))
                    .then(CommandManager.literal("scout")
                        .executes(ctx -> exploreCmd(ctx, "scout", 72))
                        .then(CommandManager.argument("distance", IntegerArgumentType.integer(24, 140))
                            .executes(ctx -> exploreCmd(ctx, "scout", IntegerArgumentType.getInteger(ctx, "distance")))))
                    .then(CommandManager.literal("raid")
                        .executes(ctx -> exploreCmd(ctx, "raid", 80))
                        .then(CommandManager.argument("distance", IntegerArgumentType.integer(24, 140))
                            .executes(ctx -> exploreCmd(ctx, "raid", IntegerArgumentType.getInteger(ctx, "distance"))))))
                .then(CommandManager.literal("recipe")
                    .then(CommandManager.argument("item", StringArgumentType.greedyString())
                        .executes(ElaraCommands::recipeCmd)))
                .then(CommandManager.literal("avoid")
                    .then(CommandManager.argument("item", StringArgumentType.greedyString())
                        .executes(ctx -> blacklistCmd(ctx, true))))
                .then(CommandManager.literal("allow")
                    .then(CommandManager.argument("item", StringArgumentType.greedyString())
                        .executes(ctx -> blacklistCmd(ctx, false))))
                .then(CommandManager.literal("rag")
                    .executes(ElaraCommands::ragStatus)
                    .then(CommandManager.literal("status").executes(ElaraCommands::ragStatus))
                    .then(CommandManager.literal("extract").executes(ElaraCommands::ragExtract))
                    .then(CommandManager.literal("search")
                        .then(CommandManager.argument("query", StringArgumentType.greedyString())
                            .executes(ElaraCommands::ragSearch))))
                .then(CommandManager.literal("say")
                    .then(CommandManager.argument("text", StringArgumentType.greedyString())
                        .executes(ElaraCommands::say)))
                .then(CommandManager.literal("chat")
                    .then(CommandManager.argument("text", StringArgumentType.greedyString())
                        .executes(ElaraCommands::chatCmd)))
                .then(CommandManager.literal("bench_boss")
                    .then(CommandManager.literal("stop").executes(ElaraCommands::benchStop))
                    .then(CommandManager.argument("boss", StringArgumentType.string())
                        .executes(ctx -> benchBoss(ctx, 60, "relics"))
                        .then(CommandManager.argument("seconds", IntegerArgumentType.integer(15, 240))
                            .executes(ctx -> benchBoss(ctx, IntegerArgumentType.getInteger(ctx, "seconds"), "relics"))
                            .then(CommandManager.argument("tier", StringArgumentType.string())
                                .executes(ctx -> benchBoss(ctx,
                                    IntegerArgumentType.getInteger(ctx, "seconds"),
                                    StringArgumentType.getString(ctx, "tier"))))))));
    }

    private static int defCount() { return ConfigManager.get().behavior.defaultGatherCount; }

    private static int summon(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        if (!xyz.apollodorus.elara.ElaraMod.canEditServerConfig(player)) {
            if (CompanionFinder.forOwnerOrNearest(player, 0.0) != null
                    || DownedManager.isStored(player.getUuid())
                    || DownedManager.isDowned(player.getUuid())) {
                ctx.getSource().sendError(Text.literal("你已经拥有同伴啦，请使用「同行怀表」召唤/收回或复活（多人服仅 OP 可重复 /elara summon）。"));
                return 0;
            }
        }
        ElaraEntity comp = ElaraEntities.COMPANION.spawn((ServerWorld) player.getEntityWorld(), player.getBlockPos(), SpawnReason.COMMAND);
        if (comp == null) { ctx.getSource().sendError(Text.literal("召唤失败。")); return 0; }
        comp.setOwnerUuid(player.getUuid());
        comp.setFollowing(true);
        String name = comp.getEffectiveDisplayName();
        ctx.getSource().sendFeedback(() -> Text.translatable("commands.elara.summoned", name), false);
        return 1;
    }

    private static int claimAndFollow(CommandContext<ServerCommandSource> ctx, String key) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        ElaraEntity comp = p != null ? CompanionFinder.forOwnerOrNearest(p, 128.0) : require(ctx);
        if (comp == null) { ctx.getSource().sendError(Text.literal("没有找到你的同伴。")); return 0; }
        Tools.recallToOwner(comp, p);
        ctx.getSource().sendFeedback(() -> Text.translatable(key), false);
        return 1;
    }

    private static int stop(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        comp.setFollowing(false);
        comp.clearTask();
        comp.getNavigation().stop();
        ctx.getSource().sendFeedback(() -> Text.translatable("commands.elara.stop"), false);
        return 1;
    }

    private static int reload(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity player = ctx.getSource().getPlayer();
        if (player != null && !xyz.apollodorus.elara.ElaraMod.canEditServerConfig(player)) {
            ctx.getSource().sendError(Text.literal("仅服主/OP 可重载服务端配置。"));
            return 0;
        }
        ConfigManager.load();
        EridanusBridge.start(ctx.getSource().getServer());
        ctx.getSource().sendFeedback(() -> Text.translatable("commands.elara.reloaded"), false);
        return 1;
    }

    private static int setTask(CommandContext<ServerCommandSource> ctx, Task task, String line) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        boolean busy = comp.getTask() != null;
        comp.enqueueTask(task);
        SpeechBus.speak(comp, busy ? "好呀先记着，忙完手头就去~" : line);
        return 1;
    }

    private static int obtain(CommandContext<ServerCommandSource> ctx, int count) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        Item item = WorkUtil.resolveItem(StringArgumentType.getString(ctx, "item"));
        if (item == null) { ctx.getSource().sendError(Text.literal("不认识这个物品。")); return 0; }
        int given = comp.countItem(item) > 0 ? comp.giveToOwner(item, Math.min(comp.countItem(item), count)) : 0;
        int rem = count - given;
        if (rem <= 0) { SpeechBus.speak(comp, "给你~"); return 1; }
        Task t = Task.obtain(item, rem);
        if (!WorkGoal.isGettable(t)) { SpeechBus.speak(comp, "这个我还不会直接采呢"); return 1; }
        comp.enqueueTask(t);
        SpeechBus.speak(comp, "我去给你弄" + WorkUtil.displayName(item) + "~");
        return 1;
    }

    private static int give(CommandContext<ServerCommandSource> ctx, int count) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        Item item = WorkUtil.resolveItem(StringArgumentType.getString(ctx, "item"));
        if (item == null) { ctx.getSource().sendError(Text.literal("不认识这个物品。")); return 0; }
        int given = comp.giveToOwner(item, count);
        SpeechBus.speak(comp, given > 0 ? "拿好咯~" : "我包里暂时没有这个诶");
        return 1;
    }

    private static int home(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        comp.setHomePos(comp.getBlockPos());
        ctx.getSource().sendFeedback(() -> Text.literal("已把这里设为家。"), false);
        return 1;
    }

    private static int garrison(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        comp.setGarrison(comp.getBlockPos());
        comp.setFollowing(false);
        comp.getNavigation().stop();
        ctx.getSource().sendFeedback(() -> Text.literal("开始驻守这一带。"), false);
        return 1;
    }

    private static int boat(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        boolean ok = BoatUtil.boardNearest(comp, 8.0);
        SpeechBus.speak(comp, ok ? "上船咯~" : "附近没看到船诶");
        return ok ? 1 : 0;
    }

    private static int dismount(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        boolean ok = BoatUtil.disembark(comp);
        SpeechBus.speak(comp, ok ? "下船啦~" : "我没在船上呀");
        return ok ? 1 : 0;
    }

    private static int store(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        ElaraEntity comp = CompanionFinder.nearestOwned(p, 64.0);
        if (comp == null || !comp.isOwner(p)) { ctx.getSource().sendError(Text.literal("附近没有你的同伴。")); return 0; }
        ReviveService.capture(p, comp);
        ctx.getSource().sendFeedback(() -> Text.literal("已先收进同行怀表休息。"), false);
        return 1;
    }

    private static int release(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        if (!DownedManager.isStored(p.getUuid())) { ctx.getSource().sendError(Text.literal("同行怀表里现在没有待命的同伴。")); return 0; }
        ElaraEntity comp = ReviveService.release((ServerWorld) p.getEntityWorld(), p);
        if (comp == null) { ctx.getSource().sendError(Text.literal("放出失败。")); return 0; }
        ctx.getSource().sendFeedback(() -> Text.literal("咔哒——她回来啦~"), false);
        return 1;
    }

    private static int revive(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        if (!DownedManager.isDowned(p.getUuid())) { ctx.getSource().sendError(Text.literal("她并没有倒下哦。")); return 0; }
        ElaraEntity comp = ReviveService.revive((ServerWorld) p.getEntityWorld(), p);
        return comp != null ? 1 : 0;
    }

    private static int ult(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        boolean ok = comp.tryDeployDomain();
        ctx.getSource().sendFeedback(() -> Text.literal(ok ? "已进入认真作战状态！" : "已经在认真作战状态中啦。"), false);
        return ok ? 1 : 0;
    }

    private static int beacon(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        p.giveItemStack(new ItemStack(ModItems.STAR_BEACON));
        return 1;
    }

    private static int bindQq(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        long qq = LongArgumentType.getLong(ctx, "qq");
        PlayerBindingStore.bind(p.getUuid(), qq);
        ctx.getSource().sendFeedback(() -> Text.literal("已将你的 Minecraft 账号绑定到 QQ " + qq + "（Eridanus 跨端记忆同步就绪）"), false);
        return 1;
    }

    private static int unbindQq(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        boolean ok = PlayerBindingStore.unbind(p.getUuid());
        ctx.getSource().sendFeedback(() -> Text.literal(ok ? "已解除 QQ 账号绑定。" : "你还没有绑定 QQ 账号。"), false);
        return 1;
    }

    private static int bridgeStatus(CommandContext<ServerCommandSource> ctx) {
        ctx.getSource().sendFeedback(() -> Text.literal("[Eridanus Bridge] " + EridanusBridge.statusSummary()), false);
        return 1;
    }

    private static int status(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        var cfg = ConfigManager.get();
        String acc = xyz.apollodorus.elara.modpack.AccessoryBridge.activeSummary(comp);
        String msg = String.format("%s | HP %.0f/%.0f | 状态:%s | 终结:%d/%d | 技能:%d/%d | 印记:%d/3 | 队列:%d | 好感:%d(%s) | 语音%.0f%%/音效%.0f%% | 正在:%s%s",
            comp.getEffectiveDisplayName(), comp.getHealth(), comp.getMaxHealth(),
            comp.isFormTwo() ? "认真模式" : "日常",
            comp.getEnergy(), cfg.behavior.domainEnergyCost,
            comp.getSkillEnergy(), cfg.behavior.skillEnergyCost,
            comp.getStarSigils(), comp.getTasks().size(), comp.getAffection(), comp.affectionTier(),
            cfg.tts.volume * 100.0, cfg.behavior.sfxVolume * 100.0,
            comp.getActivity(),
            acc.isBlank() ? "" : (" | " + acc));
        ctx.getSource().sendFeedback(() -> Text.literal(msg), false);
        return 1;
    }

    private static int accessoriesStatus(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        xyz.apollodorus.elara.modpack.AccessoryBridge.syncAndTick(comp);
        String summary = xyz.apollodorus.elara.modpack.AccessoryBridge.activeSummary(comp);
        ctx.getSource().sendFeedback(() -> Text.literal(summary.isBlank()
            ? "[饰品系统] 背包和副手目前没有检测到可生效的饰品/强化饰品（放入背包或副手最多同时生效 6 件）"
            : "[饰品系统] " + summary), false);
        return 1;
    }

    private static int queueList(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        var labels = comp.taskLabels();
        if (labels.isEmpty()) {
            ctx.getSource().sendFeedback(() -> Text.literal("[任务队列] 当前队列为空，正在：" + comp.getActivity()), false);
            return 1;
        }
        StringBuilder sb = new StringBuilder("[任务队列] 共 ").append(labels.size()).append(" 项：");
        for (int i = 0; i < labels.size(); i++) {
            sb.append("\n  #").append(i + 1).append(" ").append(labels.get(i));
        }
        String out = sb.toString();
        ctx.getSource().sendFeedback(() -> Text.literal(out), false);
        return 1;
    }

    private static int queueClear(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        comp.clearTask();
        ctx.getSource().sendFeedback(() -> Text.literal("[任务队列] 已清空全部排队任务。"), false);
        return 1;
    }

    private static int ragStatus(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        String summary = xyz.apollodorus.elara.ai.RagMemoryEngine.statusSummary(p.getUuid());
        ctx.getSource().sendFeedback(() -> Text.literal("[RAG 记忆] " + summary), false);
        return 1;
    }

    private static int ragExtract(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        int n = xyz.apollodorus.elara.ai.RagMemoryEngine.forceExtractNow(p.getUuid());
        ctx.getSource().sendFeedback(() -> Text.literal(n > 0
            ? "[RAG 记忆] 已触发决策模型提炼 " + n + " 轮对话记忆~"
            : "[RAG 记忆] 当前没有待提炼的新对话缓冲。"), false);
        return 1;
    }

    private static int ragSearch(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        String query = StringArgumentType.getString(ctx, "query");
        var hits = xyz.apollodorus.elara.ai.RagMemoryEngine.search(p.getUuid(), query, 5, 0.15);
        if (hits.isEmpty()) {
            ctx.getSource().sendFeedback(() -> Text.literal("[RAG 检索] 没有找到与「" + query + "」相关的长期记忆。"), false);
            return 1;
        }
        StringBuilder sb = new StringBuilder("[RAG 检索] 「").append(query).append("」命中 ").append(hits.size()).append(" 条：");
        for (var sf : hits) {
            sb.append("\n- (").append(String.format("%.2f", sf.score())).append(") [")
              .append(sf.fact().category).append("] ").append(sf.fact().content);
        }
        String out = sb.toString();
        ctx.getSource().sendFeedback(() -> Text.literal(out), false);
        return 1;
    }

    private static int toggleGuard(CommandContext<ServerCommandSource> ctx, boolean on) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        comp.setCombatEnabled(on);
        ctx.getSource().sendFeedback(() -> Text.literal("战斗护卫已" + (on ? "开启" : "关闭") + "。"), false);
        return 1;
    }

    private static int toggleGather(CommandContext<ServerCommandSource> ctx, boolean on) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        comp.setGatherEnabled(on);
        ctx.getSource().sendFeedback(() -> Text.literal("顺手采集已" + (on ? "开启" : "关闭") + "。"), false);
        return 1;
    }

    private static int buildCmd(CommandContext<ServerCommandSource> ctx, int size) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        JsonObject args = new JsonObject();
        args.addProperty("blueprint", StringArgumentType.getString(ctx, "blueprint"));
        if (size > 0) args.addProperty("size", size);
        String res = Tools.startBuildStructure(comp, ctx.getSource().getPlayer(), args);
        ctx.getSource().sendFeedback(() -> Text.literal("[建造] " + res), false);
        return res.contains("\"ok\":true") ? 1 : 0;
    }

    private static int learnBuildCmd(CommandContext<ServerCommandSource> ctx, int radius) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        JsonObject args = new JsonObject();
        args.addProperty("name", StringArgumentType.getString(ctx, "name"));
        args.addProperty("radius", radius);
        String res = Tools.learnStructure(comp, ctx.getSource().getPlayer(), args);
        ctx.getSource().sendFeedback(() -> Text.literal("[学习蓝图] " + res), false);
        return res.contains("\"ok\":true") ? 1 : 0;
    }

    private static int operateCmd(CommandContext<ServerCommandSource> ctx, String blockQuery) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        JsonObject args = new JsonObject();
        if (blockQuery != null && !blockQuery.isBlank()) args.addProperty("block", blockQuery);
        String res = Tools.startOperateStation(comp, ctx.getSource().getPlayer(), args);
        ctx.getSource().sendFeedback(() -> Text.literal("[看守操作] " + res), false);
        return res.contains("\"ok\":true") ? 1 : 0;
    }

    private static int exploreCmd(CommandContext<ServerCommandSource> ctx, String mode, int distance) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        JsonObject args = new JsonObject();
        args.addProperty("mode", mode);
        args.addProperty("distance", distance);
        String res = Tools.startExpedition(comp, ctx.getSource().getPlayer(), args);
        SpeechBus.speak(comp, "raid".equals(mode) ? "包在我身上，我去前边把怪清了搜一波回来向你汇报~" : "好呀，我往前面探探路，有发现马上喊你~");
        ctx.getSource().sendFeedback(() -> Text.literal("[自主远征] " + res), false);
        return 1;
    }

    private static int say(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        SpeechBus.speakImportant(comp, StringArgumentType.getString(ctx, "text"));
        return 1;
    }

    private static int chatCmd(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        String text = StringArgumentType.getString(ctx, "text");
        if (!xyz.apollodorus.elara.ElaraMod.handleDirectChat(p, text)) {
            ctx.getSource().sendError(Text.translatable("commands.elara.none"));
            return 0;
        }
        return 1;
    }

    private static int recipeCmd(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null || !(comp.getEntityWorld() instanceof ServerWorld sw)) return 0;
        String query = StringArgumentType.getString(ctx, "item");
        Item target = WorkUtil.resolveItem(query);
        if (target == null) {
            ctx.getSource().sendError(Text.literal("未找到物品：" + query));
            return 0;
        }
        String summary = xyz.apollodorus.elara.modpack.ModpackRecipeInspector.summarizeHumanReadable(sw, comp, target);
        ctx.getSource().sendFeedback(() -> Text.literal("[配方规划] " + summary), false);
        return 1;
    }

    private static int blacklistCmd(CommandContext<ServerCommandSource> ctx, boolean avoid) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        String query = StringArgumentType.getString(ctx, "item");
        Item target = WorkUtil.resolveItem(query);
        if (target == null) {
            ctx.getSource().sendError(Text.literal("未找到物品：" + query));
            return 0;
        }
        if (avoid) {
            comp.addGatherBlacklist(target);
            ctx.getSource().sendFeedback(() -> Text.literal("已加入采集黑名单：" + WorkUtil.displayName(target)), false);
        } else {
            comp.removeGatherBlacklist(target);
            ctx.getSource().sendFeedback(() -> Text.literal("已移出采集黑名单：" + WorkUtil.displayName(target)), false);
        }
        return 1;
    }

    private static int benchBoss(CommandContext<ServerCommandSource> ctx, int seconds, String tier) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p != null && !xyz.apollodorus.elara.ElaraMod.canEditServerConfig(p)) {
            ctx.getSource().sendError(Text.literal("仅服主/OP 可运行 Boss 战斗压测。"));
            return 0;
        }
        String bossId = StringArgumentType.getString(ctx, "boss");
        String res = xyz.apollodorus.elara.combat.BossBenchmarkRunner.enqueue(
            ctx.getSource().getServer(), bossId, seconds, tier,
            msg -> ctx.getSource().sendFeedback(() -> Text.literal(msg), false));
        ctx.getSource().sendFeedback(() -> Text.literal(res), false);
        return 1;
    }

    private static int benchStop(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p != null && !xyz.apollodorus.elara.ElaraMod.canEditServerConfig(p)) return 0;
        xyz.apollodorus.elara.combat.BossBenchmarkRunner.stopAll();
        ctx.getSource().sendFeedback(() -> Text.literal("[ELARA-BENCH] 已停止所有压测任务。"), false);
        return 1;
    }

    private static ElaraEntity require(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return null;
        ElaraEntity comp = CompanionFinder.forOwnerOrNearest(p, 64.0);
        if (comp == null) ctx.getSource().sendError(Text.translatable("commands.elara.none"));
        return comp;
    }
}
