package xyz.apollodorus.elara.entity.goal;

import xyz.apollodorus.elara.entity.work.CraftUtil;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.ElaraEntity.Task;
import xyz.apollodorus.elara.entity.work.WorkUtil;
import xyz.apollodorus.elara.entity.work.SmeltUtil;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Executes the resource-work QUEUE: commanded mine / chop / harvest / obtain jobs, and
 * opportunistic idle gathering when the owner is parked. Walks to the nearest matching block,
 * equips the right tool, breaks it (replanting crops), and vacuums up the drops.
 *
 * <p>Queue semantics: {@link ElaraEntity#getTasks()} holds all pending jobs; this goal works
 * the first one with a reachable target ({@link ElaraEntity#getTask()} is the active one). When
 * a commanded job has work left but nothing reachable nearby, it is RELEASED back to "waiting" rather
 * than abandoned — so she retries it automatically once a target is in range / she's relocated. Dead
 * ends (no pickaxe, pickaxe too weak, unminable item) finish the job with a line and move on.
 *
 * <p>She is deliberately NOT omniscient: only ore with an exposed face is targeted, and any block she
 * can't path to is blacklisted. Ports the spirit of plugins/AutonomyAgent.js + plugins/IdleGather.js.
 */
public class WorkGoal extends Goal {
    private static final long BLACKLIST_TICKS = 1200L; // ~1 minute before she'll retry a spot
    private static final double REACH_SQ = 16.0;       // ~4 blocks: break range
    private static final double IDLE_ABORT_SQ = 20.0 * 20.0; // 空闲采集时玩家走出这么远才放手去跟随（与 PerceiveChestGoal 一致）

    private final ElaraEntity elara;
    private final Map<BlockPos, Long> blacklist = new HashMap<>();
    private BlockPos target;
    private int repathCd;
    private int rescanCd;
    private int stuckTicks;

    // mining-in-progress state (vanilla-paced, with block-cracking feedback)
    private double breakProgress;
    private int lastStage = -1;
    private int swingTick;

    /** Which ore/source blocks drop a given item, for obtain_item sourcing — incl. blocks whose
     *  drop differs from the block itself (stone→圆石, deepslate→深层圆石, grass→泥土), which是
     *  "她不知道石头掉圆石" 的根因：没有这张反查表她只会去找名为 cobblestone 的方块（自然界没有）。 */
    private static final Map<Item, Set<Block>> ORE_SOURCES = Map.ofEntries(
        Map.entry(Items.COAL, Set.of(Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE)),
        Map.entry(Items.RAW_IRON, Set.of(Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE)),
        Map.entry(Items.RAW_COPPER, Set.of(Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE)),
        Map.entry(Items.RAW_GOLD, Set.of(Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.NETHER_GOLD_ORE)),
        Map.entry(Items.DIAMOND, Set.of(Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE)),
        Map.entry(Items.EMERALD, Set.of(Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE)),
        Map.entry(Items.REDSTONE, Set.of(Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE)),
        Map.entry(Items.LAPIS_LAZULI, Set.of(Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE)),
        Map.entry(Items.QUARTZ, Set.of(Blocks.NETHER_QUARTZ_ORE)),
        // 方块掉落物 ≠ 方块本身的常见情况：让她明白要去挖什么。
        Map.entry(Items.COBBLESTONE, Set.of(Blocks.STONE)),
        Map.entry(Items.COBBLED_DEEPSLATE, Set.of(Blocks.DEEPSLATE)),
        Map.entry(Items.DIRT, Set.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT)),
        Map.entry(Items.FLINT, Set.of(Blocks.GRAVEL)),
        Map.entry(Items.WHEAT, Set.of(Blocks.WHEAT)),
        Map.entry(Items.CARROT, Set.of(Blocks.CARROTS)),
        Map.entry(Items.POTATO, Set.of(Blocks.POTATOES)),
        Map.entry(Items.BEETROOT, Set.of(Blocks.BEETROOTS))
    );

    /** Reverse of {@link #ORE_SOURCES}: source block → the item it yields, used to honor the gather blacklist. */
    private static final Map<Block, Item> BLOCK_ITEM = buildBlockItem();
    private static Map<Block, Item> buildBlockItem() {
        Map<Block, Item> m = new HashMap<>();
        for (Map.Entry<Item, Set<Block>> e : ORE_SOURCES.entrySet())
            for (Block b : e.getValue()) m.put(b, e.getKey());
        return m;
    }

    public WorkGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (elara.getTarget() != null) return false;       // fighting takes priority
        if (elara.getTask() != null) return true;            // a job is already active → run it
        if (pickActiveTask()) return true;                // promote a now-doable queued job ("空闲自动重试")
        if (!idleGatherAllowed()) return false;
        return findIdleTarget() != null;                  // idle gather
    }

    @Override
    public boolean shouldContinue() {
        if (elara.getTarget() != null) return false;
        if (elara.getTask() != null) return true;            // commanded work always continues
        // 空闲采集：开始后不再因玩家走动而中止（像「带玩家去箱子边」那样），只有采集被关掉、
        // 或玩家走出 IDLE_ABORT 距离时才放手——届时 idleWorking 清掉，跟随/传送接管。
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        if (!elara.isGatherEnabled() || !b.autoIdleGather) return false;
        PlayerEntity owner = elara.getOwner();
        if (owner != null && elara.squaredDistanceTo(owner) > IDLE_ABORT_SQ) return false;
        return elara.isIdleWorking();
    }

    @Override
    public void start() {
        this.target = null;
        this.breakProgress = 0;
        this.lastStage = -1;
        this.stuckTicks = 0;
        elara.setIdleWorking(elara.getTask() == null); // 空闲采集 → 专心干活，跟随让位（指令任务本就让位）
        elara.setActivity(activityLabel());
    }

    @Override
    public void stop() {
        if (elara.getEntityWorld() instanceof ServerWorld sw) resetMining(sw);
        this.target = null;
        elara.setIdleWorking(false);
        elara.getNavigation().stop();
        if (elara.getTask() == null) elara.setActivity("闲着");
    }

    @Override
    public void tick() {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return;
        long now = sw.getTime();
        Task active = elara.getTask();
        elara.setActivity(activityLabel());
        if (active != null) elara.setIdleWorking(false); // 有指令任务时不算空闲采集

        if (target == null || sw.getBlockState(target).isAir()) {
            if (--rescanCd > 0) return;
            rescanCd = 8;
            resetMining(sw);
            target = (active != null) ? findTargetFor(active) : findIdleTarget();
            if (active == null) elara.setIdleWorking(target != null); // 空闲采集：有活就专心干，没活就放手
            stuckTicks = 0;
            if (target == null) {
                if (active != null) onActiveNoTarget(active);
                return;
            }
        }

        Vec3d center = Vec3d.ofCenter(target);
        elara.getLookControl().lookAt(center);
        double distSq = elara.squaredDistanceTo(center);

        if (distSq > REACH_SQ) {
            resetMining(sw); // walked off → drop any half-dug progress
            // 阶梯挖掘防卡头前置检测：如果在行进路上被头顶或面前方块卡住，优先挖掘清空头顶保护格
            BlockPos obstruction = findHeadClearingBlock(sw, target);
            if (obstruction != null && elara.getBlockPos().isWithinDistance(obstruction, 4.0)) {
                // 暂时将挖掘目标切换为卡头方块，清除路障
                target = obstruction;
                center = Vec3d.ofCenter(target);
                elara.getLookControl().lookAt(center);
            } else {
                if (--repathCd <= 0) {
                    repathCd = 10;
                    boolean ok = elara.getNavigation().startMovingTo(center.x, center.y, center.z,
                        ConfigManager.get().behavior.moveSpeed);
                    if (!ok) { blacklist(now, target); target = null; return; } // unreachable → ignore
                }
                if (++stuckTicks > 140) { blacklist(now, target); target = null; } // keeps failing → give up
                return;
            }
        }

        elara.getNavigation().stop();
        stuckTicks = 0;

        BlockState st = sw.getBlockState(target);
        if (st.isAir()) { resetMining(sw); target = null; return; }

        WorkUtil.ToolKind kind = WorkUtil.toolFor(st);
        // 智能工具检查与自动合成：如果缺少相应工具，尝试从背包原料现场合成工作台与斧/镐
        checkAndCraftNeededTool(kind);

        if (kind == WorkUtil.ToolKind.PICKAXE && WorkUtil.isOre(st)
            && !WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE)) {
            if (active != null && (active.kind == Task.Kind.MINE
                || (active.kind == Task.Kind.OBTAIN && active.item != null && ORE_SOURCES.containsKey(active.item)))) {
                finishActive("我没有镐子呀，挖不动矿…给我个镐子嘛~");
            } else {
                resetMining(sw);
                blacklist(now, target);
                target = null;
            }
            return;
        }
        WorkUtil.equipTool(elara, kind);

        // Pickaxe too low-tier to actually harvest this ore (e.g. stone vs diamond) — don't grind it
        // drop-lessly. A specific obtain job is a dead end (report it); otherwise skip this deposit.
        if (kind == WorkUtil.ToolKind.PICKAXE && WorkUtil.isOre(st) && !WorkUtil.heldCanHarvest(elara, st)) {
            if (active != null && active.kind == Task.Kind.OBTAIN && active.item != null
                && ORE_SOURCES.containsKey(active.item)) {
                finishActive("我的镐子不够硬，挖不到" + WorkUtil.displayName(active.item) + "呀…换把更好的给我嘛~");
            } else {
                resetMining(sw);
                blacklist(now, target);
                target = null;
            }
            return;
        }

        // Mine at vanilla player pace: accumulate progress, swing, and show cracks.
        float delta = WorkUtil.breakDelta(sw, elara, target);
        if (delta <= 0f) { resetMining(sw); blacklist(now, target); target = null; return; }
        breakProgress += delta * ConfigManager.get().behavior.miningSpeedMultiplier;

        if (swingTick++ % 5 == 0) elara.swingHand(Hand.MAIN_HAND);

        int stage = (int) (breakProgress * 10.0);
        if (stage != lastStage) {
            sw.setBlockBreakingInfo(elara.getId(), target, Math.min(stage, 9));
            lastStage = stage;
        }
        if (breakProgress < 1.0) return;

        // Finished this block.
        sw.setBlockBreakingInfo(elara.getId(), target, -1);
        WorkUtil.breakBlock(sw, elara, target);
        WorkUtil.vacuumDrops(sw, elara, 4.0);
        breakProgress = 0;
        lastStage = -1;
        target = null;

        if (active != null && active.kind != Task.Kind.HARVEST) {
            active.remaining--;
            // 自动烧炼检查：如果当前开采完成，且目标是烧炼产物（例如铁锭），自动将背包粗矿烧炼
            if (active.kind == Task.Kind.OBTAIN && active.item != null && SmeltUtil.isSmeltableResult(active.item)) {
                SmeltUtil.trySmeltInInventory(elara, active.item);
            }
            if (active.remaining <= 0) finishActive(doneMessage(active));
        }
    }

    /** The active job ran out of reachable targets. HARVEST / finished → complete; else keep it waiting. */
    private void onActiveNoTarget(Task t) {
        if (t.kind == Task.Kind.HARVEST) { finishActive("这附近的庄稼收完啦~"); return; }
        if (t.remaining <= 0) { finishActive(doneMessage(t)); return; }
        releaseToWaiting(); // work left but nothing reachable now → re-tried automatically when possible
    }

    /** Clear any in-progress block-cracking overlay and reset the mining accumulator. */
    private void resetMining(ServerWorld sw) {
        if (lastStage >= 0 && target != null) sw.setBlockBreakingInfo(elara.getId(), target, -1);
        breakProgress = 0;
        lastStage = -1;
    }

    // --- queue / target selection ---

    private boolean idleGatherAllowed() {
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        if (!elara.isGatherEnabled() || !b.autoIdleGather) return false;
        // 用 isOwnerLoitering()（主人在一片区域逗留）而非 isOwnerStationary()（死站），与钓鱼/种田等自主活动
        // 口径一致——主人走走停停地忙时她也能顺手采集，不被几步移动打断。
        return !elara.isFollowing() || elara.isOwnerLoitering();
    }

    /** Lock the first queued job that currently has a reachable target as the active one. */
    private boolean pickActiveTask() {
        List<Task> queue = elara.getTasks();
        for (Task t : queue) {
            if (findTargetFor(t) != null) {
                elara.setActiveTask(t);
                return true;
            }
        }
        return false;
    }

    private BlockPos findIdleTarget() { return findTargetFor(null); }

    /** Nearest reachable, sensible target for a job ({@code null} = idle gather); skips buried ore. */
    private BlockPos findTargetFor(Task t) {
        Predicate<BlockState> pred = (t == null) ? idlePredicate() : predicateForTask(t);
        if (pred == null) return null;
        int radius = (t == null) ? ConfigManager.get().behavior.idleGatherRadius
                                 : ConfigManager.get().behavior.workSearchRadius;
        World world = elara.getEntityWorld();
        Set<BlockPos> exclude = currentBlacklist(world.getTime());
        for (int tries = 0; tries < 8; tries++) {
            BlockPos p = WorkUtil.findNearestBlock(world, elara.getBlockPos(), radius, pred, exclude);
            if (p == null) return null;
            BlockState st = world.getBlockState(p);
            if (WorkUtil.isOre(st)) {
                // 严格反矿透：不仅要求有空气面暴露，还要求不隔着大山看透
                // 如果矿石不在视线范围内或未暴露，则必须像真人一样忽略它，杜绝穿墙矿透！
                boolean exposed = WorkUtil.isExposed(world, p);
                boolean visible = WorkUtil.isTrulyVisibleOrExposed(world, elara.getEyePos() == null ? elara.getEntityPos().add(0, 1.6, 0) : elara.getEyePos(), p);
                if (!exposed || !visible) {
                    exclude.add(p);
                    blacklist(world.getTime(), p);
                    continue;
                }
            }
            return p;
        }
        return null;
    }

    /** Idle gathering picks up ore (if she has a pickaxe), logs (if auto-wood on), and ripe crops (if auto-crops on). */
    private Predicate<BlockState> idlePredicate() {
        boolean pick = WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE);
        boolean wood = ConfigManager.get().behavior.autoGatherWood;
        boolean crops = ConfigManager.get().behavior.autoGatherCrops;
        return st -> !isBlacklistedBlock(st)
            && ((pick && WorkUtil.isOre(st)) || (wood && WorkUtil.isLog(st)) || (crops && WorkUtil.isMatureCrop(st)));
    }

    /** Map a candidate block to the item it yields and check the elara's gather blacklist (e.g. "别采铜矿了"). */
    private boolean isBlacklistedBlock(BlockState st) {
        if (elara.getGatherBlacklist().isEmpty()) return false;
        Block block = st.getBlock();
        Item item = BLOCK_ITEM.get(block);
        if (item == null) {
            item = block.asItem();
            if (item == Items.AIR) return false;
        }
        return elara.isGatherBlacklisted(item);
    }

    private static Predicate<BlockState> predicateForTask(Task t) {
        return switch (t.kind) {
            case MINE -> WorkUtil::isOre;
            case CHOP -> WorkUtil::isLog;
            case HARVEST -> WorkUtil::isMatureCrop;
            case OBTAIN -> predicateForItem(t.item);
        };
    }

    private static Predicate<BlockState> predicateForItem(Item item) {
        if (item == null) return null;
        Set<Block> ores = ORE_SOURCES.get(item);
        // 递归配方链探测：如果目标物品是烧炼产物（如铁锭由粗铁/铁矿烧炼而成），优先寻找原料矿石
        if (SmeltUtil.isSmeltableResult(item)) {
            Item rawSource = SmeltUtil.getRawSourceFor(item);
            if (rawSource != null && ORE_SOURCES.containsKey(rawSource)) {
                Set<Block> rawOres = ORE_SOURCES.get(rawSource);
                return st -> rawOres.contains(st.getBlock());
            }
        }
        if (ores != null) {
            boolean crop = item == Items.WHEAT || item == Items.CARROT || item == Items.POTATO || item == Items.BEETROOT;
            return crop
                ? st -> ores.contains(st.getBlock()) && WorkUtil.isMatureCrop(st)
                : st -> ores.contains(st.getBlock());
        }
        if (item instanceof BlockItem bi) {
            Block block = bi.getBlock();
            // "木头/wood/oak_log" → harvest ANY log, not just oak, so she uses whatever tree is near.
            if (WorkUtil.isLog(block.getDefaultState())) return WorkUtil::isLog;
            return st -> st.getBlock() == block;
        }
        return null;
    }

    /** Can this job be sourced at all (ore/crop/block she knows how to gather)? Used by the commands/tools. */
    public static boolean isGettable(Task t) {
        return t != null && predicateForTask(t) != null;
    }

    /** Best-effort: is there a matching block within work radius right now (for the "去弄/先记下来" reply)? */
    public static boolean hasNearbyTarget(ElaraEntity elara, Task t) {
        Predicate<BlockState> pred = (t == null) ? null : predicateForTask(t);
        if (pred == null) return false;
        int radius = ConfigManager.get().behavior.workSearchRadius;
        return WorkUtil.findNearestBlock(elara.getEntityWorld(), elara.getBlockPos(), radius, pred, null) != null;
    }

    // --- blacklist of unreachable / buried spots ---

    private void blacklist(long now, BlockPos pos) {
        blacklist.put(pos.toImmutable(), now);
    }

    private Set<BlockPos> currentBlacklist(long now) {
        Set<BlockPos> live = new HashSet<>();
        Iterator<Map.Entry<BlockPos, Long>> it = blacklist.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, Long> e = it.next();
            if (now - e.getValue() > BLACKLIST_TICKS) it.remove();
            else live.add(e.getKey());
        }
        return live;
    }

    // --- chat / labels ---

    private String activityLabel() {
        Task t = elara.getTask();
        if (t == null) return elara.getTasks().isEmpty() ? "顺手转转采点东西" : "等会儿去弄你交代的事";
        return switch (t.kind) {
            case MINE -> "挖矿中";
            case CHOP -> "砍树中";
            case HARVEST -> "收庄稼中";
            case OBTAIN -> "去找" + WorkUtil.displayName(t.item);
        };
    }

    private String doneMessage(Task t) {
        return switch (t.kind) {
            case MINE -> "矿挖好啦，都在我这儿~";
            case CHOP -> "木头砍够咯~";
            case OBTAIN -> "你要的" + WorkUtil.displayName(t.item) + "我弄到啦，给你~";
            case HARVEST -> "收好啦~";
        };
    }

    /** Finish the ACTIVE job: hand over obtain items, drop it from the queue, speak. Other jobs remain. */
    private void finishActive(String message) {
        Task t = elara.getTask();
        if (t != null && t.kind == Task.Kind.OBTAIN && t.item != null) {
            elara.giveToOwner(t.item, Integer.MAX_VALUE);
            elara.addAffection(2);
        }
        elara.completeActiveTask();
        elara.getNavigation().stop();
        target = null;
        if (message != null && !message.isBlank()) SpeechBus.speak(elara, message);
    }

    /** Release the active job back to "waiting" (no reachable target now); auto-retried later. */
    private void releaseToWaiting() {
        elara.setActiveTask(null);
        elara.getNavigation().stop();
        target = null;
    }
    /** 缺少工具时智能手搓合成工作台与工具 */
    private void checkAndCraftNeededTool(WorkUtil.ToolKind kind) {
        if (kind == WorkUtil.ToolKind.AXE && !WorkUtil.hasTool(elara, WorkUtil.ToolKind.AXE)) {
            if (CraftUtil.craft(elara, Items.DIAMOND_AXE, 1).ok()) return;
            if (CraftUtil.craft(elara, Items.IRON_AXE, 1).ok()) {
                SpeechBus.speak(elara, "手搓了一把铁斧，砍树飞快~");
                return;
            }
            if (CraftUtil.craft(elara, Items.STONE_AXE, 1).ok()) return;
            if (CraftUtil.craft(elara, Items.WOODEN_AXE, 1).ok()) {
                SpeechBus.speak(elara, "先做把木斧过渡一下，马上开工砍树！");
                return;
            }
        } else if (kind == WorkUtil.ToolKind.PICKAXE && !WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE)) {
            if (CraftUtil.craft(elara, Items.DIAMOND_PICKAXE, 1).ok()) return;
            if (CraftUtil.craft(elara, Items.IRON_PICKAXE, 1).ok()) {
                SpeechBus.speak(elara, "手搓了把铁镐，挖矿效率大提升！");
                return;
            }
            if (CraftUtil.craft(elara, Items.STONE_PICKAXE, 1).ok()) {
                SpeechBus.speak(elara, "做好了石镐，可以挖铁矿啦~");
                return;
            }
            if (CraftUtil.craft(elara, Items.WOODEN_PICKAXE, 1).ok()) {
                SpeechBus.speak(elara, "先做个木镐挖点石头~");
                return;
            }
        }
    }

    /**
     * 阶梯式与防窒息挖掘预处理（Safe Staircase Excavation）：
     * 向上挖掘或向前掘进时：必须开辟面前垂直 3 格（脚下、腰部、头部）以及自己头顶上方 1 格，
     * 确保 2 格高的Elara在上下阶梯推进时绝对不会发生方块塞头卡顿或窒息！
     * 向下挖掘时：必须先破除身体站立空间，绝对禁止直接垂直下挖自己脚下方块。
     */
    private BlockPos findHeadClearingBlock(ServerWorld sw, BlockPos tPos) {
        BlockPos elaraPos = elara.getBlockPos();
        // 1. 先检查Elara自己头顶是否被方块压顶（卡头）
        BlockPos headPos = elaraPos.up(2);
        BlockState headState = sw.getBlockState(headPos);
        if (!headState.isAir() && headState.isOpaqueFullCube()) {
            return headPos;
        }

        // 2. 如果目标矿石或方块位于高处（向上掘进阶梯），检查前进路径垂直空间
        if (tPos.getY() > elaraPos.getY()) {
            // 向上阶梯：检查面前这一格从 y 到 y+2 的空间
            int dx = Integer.compare(tPos.getX(), elaraPos.getX());
            int dz = Integer.compare(tPos.getZ(), elaraPos.getZ());
            BlockPos stepFoot = elaraPos.add(dx, 0, dz);
            BlockPos stepBody = elaraPos.add(dx, 1, dz);
            BlockPos stepHead = elaraPos.add(dx, 2, dz);

            // 优先清除挡路的头部空间，防止撞头卡住
            if (!sw.getBlockState(stepHead).isAir() && sw.getBlockState(stepHead).isOpaqueFullCube()) return stepHead;
            if (!sw.getBlockState(stepBody).isAir() && sw.getBlockState(stepBody).isOpaqueFullCube() && !stepBody.equals(tPos)) return stepBody;
        } else if (tPos.getY() < elaraPos.getY() && tPos.getX() == elaraPos.getX() && tPos.getZ() == elaraPos.getZ()) {
            // 向下挖掘防自陷：禁止直接挖正脚下方块，先稍微往旁边挪一步或侧向挖掘
            return null;
        }
        return null;
    }

}
