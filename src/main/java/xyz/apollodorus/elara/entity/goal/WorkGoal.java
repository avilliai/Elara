package xyz.apollodorus.elara.entity.goal;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.pathing.Path;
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
import xyz.apollodorus.elara.entity.work.CraftUtil;
import xyz.apollodorus.elara.entity.work.PathAssist;
import xyz.apollodorus.elara.entity.work.SmeltUtil;
import xyz.apollodorus.elara.entity.work.WorkUtil;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Intelligent Survival Mining &amp; Gathering Engine:
 * <ul>
 *   <li><b>Tier-Aware Ore Selection</b>: Never freezes staring at unharvestable diamond ore when iron/coal ore sits next to it; mines what her current tool can harvest while noting higher-tier deposits!</li>
 *   <li><b>Automatic Tool Progression</b>: Auto-crafts and auto-upgrades Wood -&gt; Stone -&gt; Iron -&gt; Diamond pickaxes/axes from inventory materials (including auto-smelting raw iron when available), and bootstraps wood-&gt;pickaxe if empty-handed near trees.</li>
 *   <li><b>Connected Vein Continuation</b>: Finishes entire connected ore veins before moving on.</li>
 *   <li><b>Eye-Distance Reach + PathAssist</b>: Uses 4.8-block eye reach and clears/steps toward wall/ceiling ores instead of standing idle.</li>
 * </ul>
 */
public class WorkGoal extends Goal {
    private static final long BLACKLIST_TICKS = 600L;       // ~30s retry window (fast recovery once tool upgrades!)
    private static final double EYE_REACH_SQ  = 4.8 * 4.8;  // 4.8 blocks from eye position
    private static final double BODY_REACH_SQ = 4.5 * 4.5;
    private static final double IDLE_ABORT_SQ = 22.0 * 22.0;

    private final ElaraEntity elara;
    private final PathAssist assist = new PathAssist();
    private final Map<BlockPos, Long> blacklist = new HashMap<>();
    private final Deque<BlockPos> veinQueue = new ArrayDeque<>();
    private BlockPos target;
    private int repathCd;
    private int rescanCd;
    private int stuckTicks;
    private long lastTierHintTick = Long.MIN_VALUE / 2;
    private long lastNoPickHintTick = Long.MIN_VALUE / 2;

    private double breakProgress;
    private int lastStage = -1;
    private int swingTick;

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
        Map.entry(Items.COBBLESTONE, Set.of(Blocks.STONE, Blocks.COBBLESTONE)),
        Map.entry(Items.COBBLED_DEEPSLATE, Set.of(Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE)),
        Map.entry(Items.DIRT, Set.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT)),
        Map.entry(Items.FLINT, Set.of(Blocks.GRAVEL)),
        Map.entry(Items.WHEAT, Set.of(Blocks.WHEAT)),
        Map.entry(Items.CARROT, Set.of(Blocks.CARROTS)),
        Map.entry(Items.POTATO, Set.of(Blocks.POTATOES)),
        Map.entry(Items.BEETROOT, Set.of(Blocks.BEETROOTS))
    );

    private static final Map<Block, Item> BLOCK_ITEM = buildBlockItem();
    private static Map<Block, Item> buildBlockItem() {
        Map<Block, Item> m = new HashMap<>();
        for (Map.Entry<Item, Set<Block>> e : ORE_SOURCES.entrySet()) {
            for (Block b : e.getValue()) m.put(b, e.getKey());
        }
        return m;
    }

    public WorkGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (elara.getTarget() != null) return false;
        if (elara.getTask() != null) return true;
        if (pickActiveTask()) return true;
        if (!idleGatherAllowed()) return false;
        tryUpgradeToolsQuietly();
        return findIdleTarget() != null;
    }

    @Override
    public boolean shouldContinue() {
        if (elara.getTarget() != null) return false;
        if (elara.getTask() != null) return true;
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        if (!elara.isGatherEnabled() || !b.autoIdleGather) return false;
        PlayerEntity owner = elara.getOwner();
        if (owner != null && elara.squaredDistanceTo(owner) > IDLE_ABORT_SQ) return false;
        return elara.isIdleWorking() || !veinQueue.isEmpty();
    }

    @Override
    public void start() {
        this.target = null;
        this.breakProgress = 0;
        this.lastStage = -1;
        this.stuckTicks = 0;
        this.assist.reset();
        elara.setIdleWorking(elara.getTask() == null);
        elara.setActivity(activityLabel());
    }

    @Override
    public void stop() {
        if (elara.getEntityWorld() instanceof ServerWorld sw) resetMining(sw);
        this.target = null;
        this.veinQueue.clear();
        this.assist.reset();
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
        if (active != null) elara.setIdleWorking(false);

        if (target == null || sw.getBlockState(target).isAir()) {
            if (--rescanCd > 0 && veinQueue.isEmpty()) return;
            rescanCd = 6;
            resetMining(sw);
            tryUpgradeToolsQuietly();
            target = popValidVeinBlock(sw);
            if (target == null) {
                target = (active != null) ? findTargetFor(active) : findIdleTarget();
            }
            if (active == null) elara.setIdleWorking(target != null);
            stuckTicks = 0;
            assist.reset();
            if (target == null) {
                if (active != null) onActiveNoTarget(active);
                return;
            }
        }

        Vec3d center = Vec3d.ofCenter(target);
        elara.getLookControl().lookAt(center);
        Vec3d eyes = elara.getEyePos();
        boolean inReach = eyes.squaredDistanceTo(center) <= EYE_REACH_SQ
            || elara.squaredDistanceTo(center) <= BODY_REACH_SQ;

        if (!inReach) {
            resetMining(sw);
            BlockPos stepClear = findStepClearingBlock(sw, target);
            if (stepClear != null && eyes.squaredDistanceTo(Vec3d.ofCenter(stepClear)) <= EYE_REACH_SQ) {
                target = stepClear;
                center = Vec3d.ofCenter(target);
                elara.getLookControl().lookAt(center);
            } else {
                ElaraConfig.Behavior b = ConfigManager.get().behavior;
                if (--repathCd <= 0) {
                    repathCd = 10;
                    elara.getNavigation().startMovingTo(center.x, center.y, center.z, b.moveSpeed);
                }
                Path path = elara.getNavigation().getCurrentPath();
                boolean reaches = path != null && path.reachesTarget();
                if (elara.getNavigation().isIdle() && !reaches) {
                    boolean assisted = elara.squaredDistanceTo(center) < b.bridgeMaxDistance * b.bridgeMaxDistance
                        && assist.tickToward(sw, elara, b, target);
                    if (assisted) {
                        stuckTicks = 0;
                        return;
                    }
                }
                if (++stuckTicks > 55) {
                    blacklist(now, target);
                    target = null;
                    assist.reset();
                }
                return;
            }
        }

        elara.getNavigation().stop();
        stuckTicks = 0;

        BlockState st = sw.getBlockState(target);
        if (st.isAir()) { resetMining(sw); target = null; return; }

        WorkUtil.ToolKind kind = WorkUtil.toolFor(st);
        checkAndCraftOrUpgradeTool(kind, st);
        WorkUtil.equipBestForBlock(elara, st);

        if (kind == WorkUtil.ToolKind.PICKAXE && st.isToolRequired() && !WorkUtil.heldCanHarvest(elara, st)) {
            // Cannot harvest this block right now — blacklist it and try bootstrapping or mining lower-tier ore!
            blacklist(now, target);
            BlockPos skipped = target;
            resetMining(sw);
            target = null;

            if (!WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE)) {
                if (tryBootstrapFromTrees(sw, now)) return;
                if (active != null) {
                    finishActive("我身上还没镐子也没木头呢，借我把镐子或几块木头我就帮你挖~");
                } else if (now - lastNoPickHintTick > 2400L) {
                    lastNoPickHintTick = now;
                    SpeechBus.speak(elara, "看到矿啦，不过我包里还没镐子，给我一把我就帮你全挖下来~");
                }
            } else if (active != null && active.kind == Task.Kind.OBTAIN && active.item != null
                    && ORE_SOURCES.containsKey(active.item)) {
                // Player specifically asked for e.g. diamond with only a stone pickaxe -> try mining iron nearby first!
                if (tryAutoQueueIronForDiamond(sw, now)) return;
                finishActive("我的镐子等级还不够挖" + WorkUtil.displayName(active.item) + "，换把铁镐给我嘛~");
            } else if (now - lastTierHintTick > 1800L) {
                lastTierHintTick = now;
                SpeechBus.speak(elara, "发现" + sw.getBlockState(skipped).getBlock().getName().getString() + "啦，我先把周围能挖的矿收了升级镐子~");
            }
            return;
        }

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

        // Block broken! Enqueue connected vein blocks before clearing target!
        BlockPos minedPos = target.toImmutable();
        boolean wasOre = WorkUtil.isOre(st);
        sw.setBlockBreakingInfo(elara.getId(), target, -1);
        WorkUtil.breakBlock(sw, elara, target);
        WorkUtil.vacuumDrops(sw, elara, 4.5);
        breakProgress = 0;
        lastStage = -1;
        target = null;

        if (wasOre) {
            enqueueConnectedVein(sw, minedPos);
            // Auto-smelt raw iron if she doesn't have an iron/diamond pickaxe yet so she upgrades automatically!
            if (!hasIronOrBetterPickaxe()) {
                SmeltUtil.trySmeltInInventory(elara, Items.IRON_INGOT);
                tryUpgradeToolsQuietly();
            }
        }

        if (active != null && active.kind != Task.Kind.HARVEST) {
            active.remaining--;
            if (active.kind == Task.Kind.OBTAIN && active.item != null && SmeltUtil.isSmeltableResult(active.item)) {
                SmeltUtil.trySmeltInInventory(elara, active.item);
            }
            if (active.remaining <= 0) finishActive(doneMessage(active));
        }
    }

    private void enqueueConnectedVein(ServerWorld sw, BlockPos origin) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    BlockPos np = origin.add(dx, dy, dz);
                    if (veinQueue.contains(np)) continue;
                    BlockState nst = sw.getBlockState(np);
                    if (WorkUtil.isOre(nst) && !isBlacklistedBlock(nst) && WorkUtil.canAnyOwnedToolHarvest(elara, nst)) {
                        veinQueue.addLast(np);
                    }
                }
            }
        }
    }

    private BlockPos popValidVeinBlock(ServerWorld sw) {
        long now = sw.getTime();
        Set<BlockPos> bl = currentBlacklist(now);
        while (!veinQueue.isEmpty()) {
            BlockPos p = veinQueue.pollFirst();
            if (bl.contains(p)) continue;
            BlockState st = sw.getBlockState(p);
            if (!st.isAir() && WorkUtil.isOre(st) && WorkUtil.canAnyOwnedToolHarvest(elara, st)) {
                return p;
            }
        }
        return null;
    }

    private void onActiveNoTarget(Task t) {
        if (t.kind == Task.Kind.HARVEST) { finishActive("这附近的庄稼收完啦~"); return; }
        if (t.remaining <= 0) { finishActive(doneMessage(t)); return; }
        releaseToWaiting();
    }

    private void resetMining(ServerWorld sw) {
        if (lastStage >= 0 && target != null) sw.setBlockBreakingInfo(elara.getId(), target, -1);
        breakProgress = 0;
        lastStage = -1;
    }

    private boolean idleGatherAllowed() {
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        if (!elara.isGatherEnabled() || !b.autoIdleGather) return false;
        return !elara.isFollowing() || elara.isOwnerLoitering();
    }

    private boolean pickActiveTask() {
        tryUpgradeToolsQuietly();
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

    /**
     * Scans for the nearest valid, harvestable target first!
     * If high-tier ores (e.g. diamond) are close by while harvestable ores (e.g. iron/coal) sit right next to them,
     * she immediately picks the harvestable iron/coal ore instead of staring at the diamond ore!
     */
    private BlockPos findTargetFor(Task t) {
        Predicate<BlockState> basePred = (t == null) ? idlePredicate() : predicateForTask(t);
        if (basePred == null) return null;
        int radius = (t == null) ? ConfigManager.get().behavior.idleGatherRadius
                                 : ConfigManager.get().behavior.workSearchRadius;
        World world = elara.getEntityWorld();
        long now = world.getTime();
        Set<BlockPos> exclude = currentBlacklist(now);
        Vec3d eyes = elara.getEyePos();

        // Pass 1: strictly prefer blocks that her owned tools can ACTUALLY harvest right now!
        Predicate<BlockState> harvestablePred = st -> basePred.test(st) && WorkUtil.canAnyOwnedToolHarvest(elara, st);
        BlockPos found = scanVisibleTarget(world, eyes, radius, harvestablePred, exclude, now);
        if (found != null) return found;

        // Pass 2: if she has no pickaxe yet or needs a higher tier for a commanded task, inspect any matching block
        // so tick() can trigger tool-crafting / tree-bootstrapping / helpful feedback once and blacklist it.
        if (t != null || !WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE)) {
            return scanVisibleTarget(world, eyes, radius, basePred, exclude, now);
        }
        return null;
    }

    private BlockPos scanVisibleTarget(World world, Vec3d eyes, int radius,
                                       Predicate<BlockState> pred, Set<BlockPos> exclude, long now) {
        for (int tries = 0; tries < 14; tries++) {
            BlockPos p = WorkUtil.findNearestBlock(world, elara.getBlockPos(), radius, pred, exclude);
            if (p == null) return null;
            BlockState st = world.getBlockState(p);
            if (WorkUtil.isOre(st)) {
                if (!WorkUtil.isExposed(world, p) || !WorkUtil.isTrulyVisibleOrExposed(world, eyes, p)) {
                    exclude.add(p);
                    blacklist(now, p);
                    continue;
                }
            }
            return p;
        }
        return null;
    }

    private Predicate<BlockState> idlePredicate() {
        boolean canGetPick = WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE) || canCraftAnyPickaxe();
        boolean wood = ConfigManager.get().behavior.autoGatherWood;
        boolean crops = ConfigManager.get().behavior.autoGatherCrops;
        // Notice ores even without a pickaxe if trees are around to bootstrap, or to give a 1-time heads-up!
        return st -> !isBlacklistedBlock(st)
            && (((canGetPick || ConfigManager.get().behavior.autoIdleGather) && WorkUtil.isOre(st))
                || (wood && WorkUtil.isLog(st))
                || (crops && WorkUtil.isMatureCrop(st)));
    }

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
            if (WorkUtil.isLog(block.getDefaultState())) return WorkUtil::isLog;
            return st -> st.getBlock() == block;
        }
        return null;
    }

    public static boolean isGettable(Task t) {
        return t != null && predicateForTask(t) != null;
    }

    public static boolean hasNearbyTarget(ElaraEntity elara, Task t) {
        Predicate<BlockState> pred = (t == null) ? null : predicateForTask(t);
        if (pred == null) return false;
        int radius = ConfigManager.get().behavior.workSearchRadius;
        return WorkUtil.findNearestBlock(elara.getEntityWorld(), elara.getBlockPos(), radius, pred, null) != null;
    }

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

    private String activityLabel() {
        Task t = elara.getTask();
        if (t == null) return elara.getTasks().isEmpty() ? "顺手采矿收东西" : "准备干你交代的活";
        return switch (t.kind) {
            case MINE -> "挖矿中";
            case CHOP -> "砍树中";
            case HARVEST -> "收庄稼中";
            case OBTAIN -> "收集" + WorkUtil.displayName(t.item);
        };
    }

    private String doneMessage(Task t) {
        return switch (t.kind) {
            case MINE -> "这片矿挖好啦，都在我包里~";
            case CHOP -> "木头砍够咯~";
            case OBTAIN -> "你要的" + WorkUtil.displayName(t.item) + "弄好啦，给你~";
            case HARVEST -> "庄稼收好补种完啦~";
        };
    }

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

    private void releaseToWaiting() {
        elara.setActiveTask(null);
        elara.getNavigation().stop();
        target = null;
    }

    private boolean hasIronOrBetterPickaxe() {
        return WorkUtil.canAnyOwnedToolHarvest(elara, Blocks.DIAMOND_ORE.getDefaultState());
    }

    private boolean hasStoneOrBetterPickaxe() {
        return WorkUtil.canAnyOwnedToolHarvest(elara, Blocks.IRON_ORE.getDefaultState());
    }

    private boolean canCraftAnyPickaxe() {
        return elara.countItem(Items.DIAMOND) >= 3 || elara.countItem(Items.IRON_INGOT) >= 3
            || elara.countItem(Items.COBBLESTONE) >= 3 || elara.countItem(Items.COBBLED_DEEPSLATE) >= 3
            || elara.countItem(Items.OAK_PLANKS) >= 3 || elara.countItem(Items.OAK_LOG) >= 1;
    }

    /** Quietly upgrades Wooden -> Stone -> Iron -> Diamond pickaxes whenever materials accumulate! */
    private void tryUpgradeToolsQuietly() {
        if (!WorkUtil.canAnyOwnedToolHarvest(elara, Blocks.OBSIDIAN.getDefaultState())
                && elara.countItem(Items.DIAMOND) >= 3) {
            if (CraftUtil.craft(elara, Items.DIAMOND_PICKAXE, 1).ok()) {
                blacklist.clear();
                return;
            }
        }
        if (!hasIronOrBetterPickaxe()) {
            if (elara.countItem(Items.IRON_INGOT) < 3 && elara.countItem(Items.RAW_IRON) >= 3) {
                SmeltUtil.trySmeltInInventory(elara, Items.IRON_INGOT);
            }
            if (elara.countItem(Items.IRON_INGOT) >= 3 && CraftUtil.craft(elara, Items.IRON_PICKAXE, 1).ok()) {
                blacklist.clear(); // Clear skipped diamond/gold ores so she mines them immediately!
                SpeechBus.speak(elara, "做出铁镐啦，刚才挖不动的矿现在都能挖咯~");
                return;
            }
        }
        if (!hasStoneOrBetterPickaxe()
                && (elara.countItem(Items.COBBLESTONE) >= 3 || elara.countItem(Items.COBBLED_DEEPSLATE) >= 3)) {
            if (CraftUtil.craft(elara, Items.STONE_PICKAXE, 1).ok()) {
                blacklist.clear();
                return;
            }
        }
        if (!WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE)) {
            if (CraftUtil.craft(elara, Items.WOODEN_PICKAXE, 1).ok()) {
                blacklist.clear();
            }
        }
    }

    private void checkAndCraftOrUpgradeTool(WorkUtil.ToolKind kind, BlockState st) {
        tryUpgradeToolsQuietly();
        if (kind == WorkUtil.ToolKind.AXE && !WorkUtil.hasTool(elara, WorkUtil.ToolKind.AXE)) {
            if (CraftUtil.craft(elara, Items.DIAMOND_AXE, 1).ok()) return;
            if (CraftUtil.craft(elara, Items.IRON_AXE, 1).ok()) return;
            if (CraftUtil.craft(elara, Items.STONE_AXE, 1).ok()) return;
            CraftUtil.craft(elara, Items.WOODEN_AXE, 1);
        }
    }

    /** If she has zero pickaxes and trees + stone are nearby, bootstrap Wood -> Stone Pickaxe automatically! */
    private boolean tryBootstrapFromTrees(ServerWorld sw, long now) {
        if (elara.getTasks().size() >= 3) return false;
        BlockPos tree = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 16, WorkUtil::isLog, null);
        if (tree == null) return false;
        elara.enqueueTask(Task.chop(2));
        elara.enqueueTask(Task.obtain(Items.COBBLESTONE, 3));
        if (now - lastNoPickHintTick > 1200L) {
            lastNoPickHintTick = now;
            SpeechBus.speak(elara, "还没镐子呢，我先去旁边砍两块木头搓把石镐再来挖~");
        }
        return true;
    }

    /** If asked for diamonds while holding a stone pickaxe and iron ore is nearby, mine the iron first! */
    private boolean tryAutoQueueIronForDiamond(ServerWorld sw, long now) {
        if (!hasStoneOrBetterPickaxe()) return false;
        BlockPos iron = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 16,
            s -> s.isOf(Blocks.IRON_ORE) || s.isOf(Blocks.DEEPSLATE_IRON_ORE), null);
        if (iron == null) return false;
        elara.setActiveTask(null);
        elara.getTasks().add(0, Task.obtain(Items.RAW_IRON, 3));
        SpeechBus.speak(elara, "镐子还挖不动钻石，旁边正好有铁矿，我先把铁挖了升级铁镐~");
        return true;
    }

    /** Only clears obstructing step-up head blocks when climbing; NEVER digs the ceiling of a flat 2-high tunnel! */
    private BlockPos findStepClearingBlock(ServerWorld sw, BlockPos tPos) {
        BlockPos elaraPos = elara.getBlockPos();
        if (tPos.getY() > elaraPos.getY()) {
            int dx = Integer.compare(tPos.getX(), elaraPos.getX());
            int dz = Integer.compare(tPos.getZ(), elaraPos.getZ());
            if (dx == 0 && dz == 0) return null;
            BlockPos stepHead = elaraPos.add(dx, 2, dz);
            BlockPos stepBody = elaraPos.add(dx, 1, dz);
            if (!sw.getBlockState(stepHead).isAir() && sw.getBlockState(stepHead).isOpaqueFullCube()) return stepHead;
            if (!sw.getBlockState(stepBody).isAir() && sw.getBlockState(stepBody).isOpaqueFullCube() && !stepBody.equals(tPos)) return stepBody;
        }
        return null;
    }
}
