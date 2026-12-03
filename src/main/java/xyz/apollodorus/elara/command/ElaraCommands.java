package xyz.apollodorus.elara.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import xyz.apollodorus.elara.ai.SpeechBus;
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

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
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
                .then(CommandManager.literal("say")
                    .then(CommandManager.argument("text", StringArgumentType.greedyString())
                        .executes(ElaraCommands::say))));
        });
    }

    private static int defCount() { return ConfigManager.get().behavior.defaultGatherCount; }

    private static int summon(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity player = ctx.getSource().getPlayer();
        if (player == null) return 0;
        ElaraEntity comp = ElaraEntities.COMPANION.spawn((ServerWorld) player.getEntityWorld(), player.getBlockPos(), SpawnReason.COMMAND);
        if (comp == null) { ctx.getSource().sendError(Text.literal("召唤失败。")); return 0; }
        comp.setOwnerUuid(player.getUuid());
        comp.setFollowing(true);
        comp.getInventory().addStack(new ItemStack(ModItems.STARBELL_STAFF));
        comp.equipSignatureWeapon();
        String name = ConfigManager.get().persona.displayName;
        ctx.getSource().sendFeedback(() -> Text.translatable("commands.elara.summoned", name), false);
        return 1;
    }

    private static int claimAndFollow(CommandContext<ServerCommandSource> ctx, String key) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p != null) comp.setOwnerUuid(p.getUuid());
        comp.setFollowing(true);
        comp.clearGarrison();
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
        ElaraEntity comp = CompanionFinder.nearest(p, 64.0);
        if (comp == null || !comp.isOwner(p)) { ctx.getSource().sendError(Text.literal("附近没有你的同伴。")); return 0; }
        ReviveService.capture(p, comp);
        ctx.getSource().sendFeedback(() -> Text.literal("已收进星契棱晶。"), false);
        return 1;
    }

    private static int release(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return 0;
        if (!DownedManager.isStored(p.getUuid())) { ctx.getSource().sendError(Text.literal("星契棱晶里现在是空的。")); return 0; }
        ElaraEntity comp = ReviveService.release((ServerWorld) p.getEntityWorld(), p);
        if (comp == null) { ctx.getSource().sendError(Text.literal("放出失败。")); return 0; }
        ctx.getSource().sendFeedback(() -> Text.literal("星契棱晶展开，她回来了~"), false);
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
        ctx.getSource().sendFeedback(() -> Text.literal(ok ? "星穹圣域已展开（二形态觉醒）！" : "星穹圣域已经在运行中。"), false);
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
        String msg = String.format("%s | HP %.0f/%.0f | 形态:%s | 星辉能量:%d | 星辉印记:%d/3 | 好感:%d(%s) | 状态:%s",
            ConfigManager.get().persona.displayName, comp.getHealth(), comp.getMaxHealth(),
            comp.isFormTwo() ? "星穹觉醒" : "晨星", comp.getEnergy(), comp.getStarSigils(),
            comp.getAffection(), comp.affectionTier(), comp.getActivity());
        ctx.getSource().sendFeedback(() -> Text.literal(msg), false);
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

    private static int say(CommandContext<ServerCommandSource> ctx) {
        ElaraEntity comp = require(ctx);
        if (comp == null) return 0;
        SpeechBus.speak(comp, StringArgumentType.getString(ctx, "text"));
        return 1;
    }

    private static ElaraEntity require(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = ctx.getSource().getPlayer();
        if (p == null) return null;
        ElaraEntity comp = CompanionFinder.nearest(p, 64.0);
        if (comp == null) ctx.getSource().sendError(Text.translatable("commands.elara.none"));
        return comp;
    }
}
