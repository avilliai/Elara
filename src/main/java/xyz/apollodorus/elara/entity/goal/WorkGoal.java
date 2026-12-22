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
import xyz.apollodorus.elara.entity.work.OreFilterRegistry;
import xyz.apollodorus.elara.entity.work.PathAssist;
import xyz.apollodorus.elara.entity.work.SmeltUtil;
import xyz.apollodorus.elara.entity.work.SurvivalTechPlanner;
import xyz.apollodorus.elara.entity.work.SurvivalTechPlanner.PlanOutcome;
import xyz.apollodorus.elara.entity.work.SurvivalTechPlanner.Status;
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
 * Survival-Aware Mining, Gathering &amp; Tech-Tree Execution Goal:
 * <ul>
 *   <li>Uses {@link SurvivalTechPlanner} when encountering high-tier ores (e.g. {@code diamond_ore}):
 *       automatically chains {@code iron_ore -> 8 stone -> Furnace -> coal fuel -> physical SmeltInFurnaceGoal -> iron_pickaxe -> diamond_ore}!</li>
 *   <li>Caps opportunistic idle gathering to polite short bursts ({@code idleGatherMaxPerBurst} blocks + cooldown)
 *       so she never compulsively strip-mines the world forever.</li>
 * </ul>
 */
public class WorkGoal extends Goal {
    private static final long BLACKLIST_TICKS = 600L;
    private static final double EYE_REACH_SQ  = 4.8 * 4.8;
    private static final double BODY_REACH_SQ = 4.5 * 4.5;
    private static final double IDLE_ABORT_SQ = 24.0 * 24.0;
    private static final double RARE_ABORT_SQ = 34.0 * 34.0;

    private final ElaraEntity elara;
    private final PathAssist assist = new PathAssist();
    private final Map<BlockPos, Long> blacklist = new HashMap<>();
    private final Deque<BlockPos> veinQueue = new ArrayDeque<>();
    private BlockPos target;
    private int repathCd;
    private int rescanCd;
    private int stuckTicks;
    private Vec3d lastWalkCheckPos;
    private int lastSeenToolUpgradeEpoch = -1;

    // Polite idle-gather burst limiter (prevents endless compulsive strip-mining)
    private int idleBlocksThisBurst = 0;
    private long idleCooldownUntilTick = Long.MIN_VALUE / 2;
    private long lastBlockedSpeechTick = Long.MIN_VALUE / 2;

    // Remembering a spotted high-tier ore (e.g. diamond_ore) so she auto-returns after smelting/crafting iron_pickaxe!
    private BlockPos pendingHighTierOrePos = null;
    private final Map<BlockPos, Long> unupgradeableUntil = new HashMap<>();
    private long lastRareSpotSpeechTick = Long.MIN_VALUE / 2;

    private double breakProgress;
    private int lastStage = -1;
    private int swingTick;

    private static final Map<Item, Set<Block>> ORE_SOURCES = Map.ofEntries(
        Map.entry(Items.COAL, Set.of(Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE)),
        Map.entry(Items.RAW_IRON, Set.of(Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE)),
        Map.entry(Items.RAW_COPPER, Set.of(Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE)),
        Map.entry(Items.RAW_GOLD, Set.of(Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.NETHER_GOLD_ORE)),
        Map.entry(Items.DIAMOND, Set.of(Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE)),
        Map.entry(Items.ANCIENT_DEBRIS, Set.of(Blocks.ANCIENT_DEBRIS)),
        Map.entry(Items.EMERALD, Set.of(Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE)),
        Map.entry(Items.REDSTONE, Set.of(Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE)),
        Map.entry(Items.LAPIS_LAZULI, Set.of(Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE)),
        Map.entry(Items.QUARTZ, Set.of(Blocks.NETHER_QUARTZ_ORE)),
        Map.entry(Items.COBBLESTONE, Set.of(Blocks.STONE, Blocks.COBBLESTONE)),
        Map.entry(Items.COBBLED_DEEPSLATE, Set.of(Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE)),
        Map.entry(Items.DIRT, Set.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT)),
        Map.entry(Items.FLINT, Set.of(Blocks.GRAVEL)),
        Map.entry(Items.SAND, Set.of(Blocks.SAND, Blocks.RED_SAND)),
        Map.entry(Items.OBSIDIAN, Set.of(Blocks.OBSIDIAN)),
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
        if (elara.getTarget() != null || elara.getActiveSmeltJob() != null
                || elara.getActiveBuildJob() != null || elara.getStationDuty() != null
                || elara.getExpedition() != null) {
            return false;
        }
        if (elara.getTask() == null && xyz.apollodorus.elara.entity.CompanionImmersionManager.isImmersionBusy(elara)) {
            return false;
        }
        syncToolUpgradeEpoch();
        if (elara.getTask() != null) return true;
        if (pickActiveTask()) return true;

        // If we previously spotted a high-tier ore (e.g. diamond) and just upgraded our pickaxe, go mine it right now!
        if (pendingHighTierOrePos != null && elara.getEntityWorld() instanceof ServerWorld sw) {
            BlockState pst = sw.getBlockState(pendingHighTierOrePos);
            if (!pst.isAir() && WorkUtil.canAnyOwnedToolHarvest(elara, pst)) {
                return true;
            }
            if (pst.isAir()) pendingHighTierOrePos = null;
        }

        // Always notice nearby visible Rare Ores (Diamond / Ancient Debris / Emerald) even while walking caves or on idle cooldown!
        if (elara.isGatherEnabled() && ConfigManager.get().behavior.autoIdleGather) {
            PlayerEntity owner = elara.getOwner();
            if (owner == null || elara.squaredDistanceTo(owner) <= RARE_ABORT_SQ) {
                if (findVisibleRareOre() != null) return true;
            }
        }

        if (!idleGatherAllowed()) return false;
        return findIdleTarget() != null;
    }

    @Override
    public boolean shouldContinue() {
        if (elara.getTarget() != null || elara.getActiveSmeltJob() != null
                || elara.getActiveBuildJob() != null || elara.getStationDuty() != null
                || elara.getExpedition() != null) {
            return false;
        }
        if (elara.getTask() == null && xyz.apollodorus.elara.entity.CompanionImmersionManager.isImmersionBusy(elara)) {
            return false;
        }
        if (elara.getTask() != null) return true;
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        if (!elara.isGatherEnabled() || !b.autoIdleGather) return false;
        PlayerEntity owner = elara.getOwner();
        boolean miningRare = isTargetingOrQueuedRare();
        double maxDistSq = miningRare ? RARE_ABORT_SQ : IDLE_ABORT_SQ;
        if (owner != null && elara.squaredDistanceTo(owner) > maxDistSq) return false;
        return elara.isIdleWorking();
    }

    private boolean isTargetingOrQueuedRare() {
        if (pendingHighTierOrePos != null) return true;
        World w = elara.getEntityWorld();
        if (target != null && OreFilterRegistry.isRarePriorityOre(w.getBlockState(target))) return true;
        for (BlockPos p : veinQueue) {
            if (OreFilterRegistry.isRarePriorityOre(w.getBlockState(p))) return true;
        }
        return false;
    }

    @Override
    public void start() {
        this.target = null;
        this.breakProgress = 0;
        this.lastStage = -1;
        this.stuckTicks = 0;
        this.idleBlocksThisBurst = 0;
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
        if (elara.getTask() == null && elara.getActiveSmeltJob() == null) elara.setActivity("闲着");
    }

    private void syncToolUpgradeEpoch() {
        int ep = elara.getToolUpgradeEpoch();
        if (ep != lastSeenToolUpgradeEpoch) {
            lastSeenToolUpgradeEpoch = ep;
            blacklist.clear();
            unupgradeableUntil.clear();
        } else if (!unupgradeableUntil.isEmpty()
                && elara.countItem(Items.IRON_INGOT) >= 3
                && (elara.countItem(Items.STICK) >= 2 || CraftUtil.countPlanks(elara) >= 2 || CraftUtil.countLogs(elara) >= 1)) {
            unupgradeableUntil.clear();
        }
    }

    @Override
    public void tick() {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return;
        syncToolUpgradeEpoch();
        long now = sw.getTime();
        Task active = elara.getTask();
        elara.setActivity(activityLabel());
        if (active != null) elara.setIdleWorking(false);

        if (target == null || sw.getBlockState(target).isAir()) {
            // Always finish connected vein blocks & nearby rare ores (Diamond/Ancient Debris/Emerald) without cooldown interruption!
            int maxBurst = Math.max(1, ConfigManager.get().behavior.idleGatherMaxPerBurst);
            boolean hasRarePending = pendingHighTierOrePos != null || isTargetingOrQueuedRare() || findVisibleRareOre() != null;
            if (active == null && !hasRarePending && veinQueue.isEmpty() && idleBlocksThisBurst >= maxBurst) {
                idleCooldownUntilTick = now + Math.max(20, ConfigManager.get().behavior.idleGatherCooldownSeconds) * 20L;
                elara.setIdleWorking(false);
                return;
            }

            if (--rescanCd > 0 && veinQueue.isEmpty()) return;
            rescanCd = 4;
            resetMining(sw);

            // If we remembered a high-tier ore (e.g. diamond_ore) and now have the tool to harvest it, go mine it!
            if (pendingHighTierOrePos != null) {
                BlockState pst = sw.getBlockState(pendingHighTierOrePos);
                if (pst.isAir()) {
                    pendingHighTierOrePos = null;
                } else if (WorkUtil.canAnyOwnedToolHarvest(elara, pst)) {
                    target = pendingHighTierOrePos;
                    pendingHighTierOrePos = null;
                }
            }
            if (target == null) target = popValidVeinBlock(sw);
            if (target == null) target = (active != null) ? findTargetFor(active) : findIdleTarget();

            if (active == null) elara.setIdleWorking(target != null);
            stuckTicks = 0;
            lastWalkCheckPos = elara.getEntityPos();
            assist.reset();
            if (target == null) {
                if (active != null) onActiveNoTarget(sw, active, now);
                return;
            }
        }

        // IMMEDIATELY check tool tier BEFORE walking all the way over to a spotted high-tier ore!
        // Example: she spots Diamond Ore 12 blocks away while holding raw_iron + coal + cobblestone ->
        // immediately craft Furnace + smelt iron_ingot + craft iron_pickaxe right where she stands, then walk to the Diamond!
        BlockState preState = sw.getBlockState(target);
        if (preState.isAir()) { resetMining(sw); target = null; return; }
        if (preState.isToolRequired() && !WorkUtil.canAnyOwnedToolHarvest(elara, preState)) {
            BlockPos highPos = target.toImmutable();
            resetMining(sw);
            target = null;

            if (WorkUtil.isOre(preState)) {
                pendingHighTierOrePos = highPos;
                if (OreFilterRegistry.isRarePriorityOre(preState) && now - lastRareSpotSpeechTick > 600L) {
                    lastRareSpotSpeechTick = now;
                    SpeechBus.speak(elara, "发现「" + preState.getBlock().getName().getString() + "」啦！等我先升级一下镐子就去挖~");
                }
            }
            PlanOutcome plan = SurvivalTechPlanner.planForHarvestingBlock(sw, elara, preState);
            if (plan.status() == Status.READY_NOW) {
                blacklist.remove(highPos);
                unupgradeableUntil.remove(highPos);
                target = highPos;
            } else if (plan.status() == Status.BLOCKED) {
                unupgradeableUntil.put(highPos, now + 800L);
                if (now - lastBlockedSpeechTick > 1600L) {
                    lastBlockedSpeechTick = now;
                    if (active != null && active.kind == Task.Kind.OBTAIN) {
                        finishActive(plan.detail());
                    } else {
                        SpeechBus.speak(elara, plan.detail());
                    }
                }
                return;
            } else {
                // STEP_QUEUED (e.g. SmeltInFurnaceGoal started or mining iron/stone/coal queued!)
                // Put a short cooldown on re-evaluating this same unharvestable ore while executing the queued step
                // (cleared immediately once toolUpgradeEpoch advances after crafting the upgraded pickaxe!).
                unupgradeableUntil.put(highPos, now + 360L);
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
                        lastWalkCheckPos = elara.getEntityPos();
                        return;
                    }
                }
                // Only count as "stuck" when Elara is genuinely NOT making movement progress (NOT while walking normally!)
                Vec3d curPos = elara.getEntityPos();
                if (lastWalkCheckPos == null || curPos.squaredDistanceTo(lastWalkCheckPos) > 0.04) {
                    lastWalkCheckPos = curPos;
                    stuckTicks = Math.max(0, stuckTicks - 2);
                } else {
                    stuckTicks++;
                }
                int maxStuck = OreFilterRegistry.isRarePriorityOre(preState) ? 140 : 90;
                if (stuckTicks > maxStuck) {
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

        WorkUtil.equipBestForBlock(elara, st);

        // If her current best tool cannot harvest this block (e.g. diamond_ore with stone_pickaxe or empty hands):
        // Run SurvivalTechPlanner to automatically mine iron -> build furnace -> mine coal -> smelt -> craft iron_pickaxe!
        if (st.isToolRequired() && !WorkUtil.heldCanHarvest(elara, st)) {
            BlockPos highPos = target.toImmutable();
            blacklist(now, highPos);
            resetMining(sw);
            target = null;

            if (WorkUtil.isOre(st)) {
                pendingHighTierOrePos = highPos;
            }
            PlanOutcome plan = SurvivalTechPlanner.planForHarvestingBlock(sw, elara, st);
            if (plan.status() == Status.READY_NOW) {
                blacklist.remove(highPos);
                target = highPos;
            } else if (plan.status() == Status.BLOCKED && now - lastBlockedSpeechTick > 1600L) {
                lastBlockedSpeechTick = now;
                if (active != null && active.kind == Task.Kind.OBTAIN) {
                    finishActive(plan.detail());
                } else {
                    SpeechBus.speak(elara, plan.detail());
                }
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

        BlockPos minedPos = target.toImmutable();
        boolean wasOre = WorkUtil.isOre(st);
        boolean wasRareOre = OreFilterRegistry.isRarePriorityOre(st);
        OreFilterRegistry.OreFamily minedFamily = wasOre ? OreFilterRegistry.familyOf(st.getBlock()) : null;
        sw.setBlockBreakingInfo(elara.getId(), target, -1);
        WorkUtil.breakBlock(sw, elara, target);
        WorkUtil.vacuumDrops(sw, elara, 4.5);
        breakProgress = 0;
        lastStage = -1;
        target = null;

        // Rare ores (Diamond / Ancient Debris / Emerald) NEVER consume idle burst quota or trigger mining cooldown!
        if (active == null && !wasRareOre) {
            idleBlocksThisBurst++;
        }
        if (wasOre) {
            enqueueConnectedVein(sw, minedPos, minedFamily, wasRareOre);
        }

        if (active != null && active.kind != Task.Kind.HARVEST) {
            active.remaining--;
            if (active.remaining <= 0) {
                Task completed = active;
                finishActive(null);
                // Advance any multi-step tech chain (e.g. just finished mining 3 raw_iron or 8 stone or 2 coal -> next step toward iron_pickaxe & diamond_ore!)
                if (!advancePendingTechChain(sw)) {
                    String msg = doneMessage(completed);
                    if (msg != null && !msg.isBlank()) SpeechBus.speak(elara, msg);
                }
            }
        } else if (pendingHighTierOrePos != null && veinQueue.isEmpty()) {
            advancePendingTechChain(sw);
        }
    }

    /** After finishing a sub-task (like gathering 3 raw_iron, 8 stone, or 2 coal), automatically trigger the next step in the tech chain! */
    private boolean advancePendingTechChain(ServerWorld sw) {
        if (pendingHighTierOrePos != null) {
            BlockState pst = sw.getBlockState(pendingHighTierOrePos);
            if (!pst.isAir() && !WorkUtil.canAnyOwnedToolHarvest(elara, pst)) {
                PlanOutcome out = SurvivalTechPlanner.planForHarvestingBlock(sw, elara, pst);
                return out.status() == Status.STEP_QUEUED || out.status() == Status.READY_NOW;
            }
        }
        // Also check if the next queued task in elara.getTasks() needs smelting/tech-up (e.g. OBTAIN diamond or iron_ingot)
        if (!elara.getTasks().isEmpty()) {
            Task next = elara.getTasks().get(0);
            if (next.kind == Task.Kind.OBTAIN && next.item != null) {
                PlanOutcome out = SurvivalTechPlanner.planForItem(sw, elara, next.item, next.remaining);
                if (out.status() == Status.READY_NOW && elara.countItem(next.item) >= next.remaining) {
                    elara.setActiveTask(next);
                    finishActive(doneMessage(next));
                    return true;
                }
                return out.status() == Status.STEP_QUEUED;
            }
        }
        return false;
    }

    /**
     * Chains connected ore veins without leaving half a cluster behind:
     * <ul>
     *   <li>Direct {@code [-1..1]} neighbors: enqueues any allowed ore (even if previously concealed behind the mined block!).</li>
     *   <li>For Rare Ores (Diamond / Ancient Debris / Emerald): expands to {@code [-2..2]} ({@code 5x5x5} cluster) for
     *       same-family ores — matching how MC diamond/debris veins spawn diagonally or across 1 stone gap — and pushes
     *       them to the FRONT of {@code veinQueue} so she cleans out the entire diamond cluster completely!</li>
     * </ul>
     */
    private void enqueueConnectedVein(ServerWorld sw, BlockPos origin, OreFilterRegistry.OreFamily minedFamily, boolean wasRareOre) {
        int r = wasRareOre ? 2 : 1;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    boolean immediate = Math.abs(dx) <= 1 && Math.abs(dy) <= 1 && Math.abs(dz) <= 1;
                    BlockPos np = origin.add(dx, dy, dz);
                    if (veinQueue.contains(np)) continue;
                    BlockState nst = sw.getBlockState(np);
                    if (!WorkUtil.isOre(nst) || isBlacklistedBlock(nst) || !WorkUtil.canAnyOwnedToolHarvest(elara, nst)) continue;

                    OreFilterRegistry.OreFamily nf = OreFilterRegistry.familyOf(nst.getBlock());
                    boolean sameFamily = minedFamily != null && nf != null && minedFamily.id().equals(nf.id());
                    if (!immediate && !sameFamily) continue;

                    if (OreFilterRegistry.isRarePriorityOre(nst)) {
                        veinQueue.addFirst(np);
                    } else {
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

    private void onActiveNoTarget(ServerWorld sw, Task t, long now) {
        if (t.kind == Task.Kind.HARVEST) { finishActive("这附近的庄稼收完啦~"); return; }
        if (t.remaining <= 0) { finishActive(doneMessage(t)); return; }
        // Before giving up on OBTAIN/MINE, check if there is a high-tier deposit nearby that triggered SurvivalTechPlanner!
        if (t.kind == Task.Kind.OBTAIN && t.item != null) {
            PlanOutcome plan = SurvivalTechPlanner.planForItem(sw, elara, t.item, t.remaining);
            if (plan.status() == Status.READY_NOW && elara.countItem(t.item) >= t.remaining) {
                finishActive(doneMessage(t));
                return;
            }
            if (plan.status() == Status.STEP_QUEUED) return;
        }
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
        if (elara.getEntityWorld().getTime() < idleCooldownUntilTick) return false;
        return !elara.isFollowing() || elara.isOwnerLoitering();
    }

    private boolean pickActiveTask() {
        List<Task> queue = elara.getTasks();
        if (queue.isEmpty()) return false;
        // Respect strict FIFO order: if the queue head is a non-WorkGoal task (BUILD/EXPLORE/SMELT/etc.),
        // let ElaraEntity.tickTaskQueueCoordinator dispatch it first!
        if (!queue.get(0).isWorkGoalKind()) return false;
        for (Task t : queue) {
            if (!t.isWorkGoalKind()) break;
            if (findTargetFor(t) != null) {
                elara.setActiveTask(t);
                return true;
            }
        }
        return false;
    }

    private BlockPos findIdleTarget() { return findTargetFor(null); }

    /** Scans up to 18 blocks for any exposed, visible, allowed Rare Ore (Diamond / Ancient Debris / Emerald). */
    private BlockPos findVisibleRareOre() {
        World world = elara.getEntityWorld();
        long now = world.getTime();
        Set<BlockPos> exclude = currentBlacklist(now);
        Vec3d eyes = elara.getEyePos();
        int radius = Math.max(18, ConfigManager.get().behavior.idleGatherRadius);
        Predicate<BlockState> rarePred = st -> WorkUtil.isOre(st)
            && OreFilterRegistry.isRarePriorityOre(st)
            && OreFilterRegistry.isOreAllowed(st, elara);
        return scanPrioritizedVisibleOre(world, eyes, radius, rarePred, exclude, now, true);
    }

    private BlockPos findTargetFor(Task t) {
        Predicate<BlockState> basePred = (t == null) ? idlePredicate() : predicateForTask(t);
        if (basePred == null) return null;
        int radius = (t == null) ? ConfigManager.get().behavior.idleGatherRadius
                                 : ConfigManager.get().behavior.workSearchRadius;
        World world = elara.getEntityWorld();
        long now = world.getTime();
        Set<BlockPos> exclude = currentBlacklist(now);
        Vec3d eyes = elara.getEyePos();

        // For idle cave exploration and generic MINE tasks: ALWAYS prioritize visible Rare Ores
        // (Ancient Debris > Diamond > Emerald) over closer common ores (Iron / Coal / Redstone),
        // even when Diamond is farther away or needs auto-smelting an Iron Pickaxe first!
        if (t == null || t.kind == Task.Kind.MINE) {
            int oreRadius = Math.max(radius, 18);
            Predicate<BlockState> orePred = st -> WorkUtil.isOre(st) && OreFilterRegistry.isOreAllowed(st, elara);
            BlockPos bestOre = scanPrioritizedVisibleOre(world, eyes, oreRadius, orePred, exclude, now, false);
            if (bestOre != null) return bestOre;
            if (t != null) return null; // MINE task only mines ores
        }

        // Pass 1: blocks harvestable right now with owned tools
        Predicate<BlockState> harvestablePred = st -> basePred.test(st) && WorkUtil.canAnyOwnedToolHarvest(elara, st);
        BlockPos found = scanVisibleTarget(world, eyes, radius, harvestablePred, exclude, now);
        if (found != null) return found;

        // Pass 2: high-tier blocks so tick() invokes SurvivalTechPlanner to tech up!
        return scanVisibleTarget(world, eyes, radius, basePred, exclude, now);
    }

    /**
     * Value-Prioritized Anti-X-Ray Visible Ore Scanner:
     * <ul>
     *   <li>Higher-rarity visible ores (Ancient Debris=100, Diamond=95, Emerald=85) STRICTLY outrank closer
     *       common ores (Iron=55, Coal=35), even if farther away!</li>
     *   <li>Within the same priority tier, selects the closest visible block (preferring harvestable if non-rare).</li>
     *   <li>Skips unharvestable ores that recently failed tech-up planning ({@link #unupgradeableUntil}).</li>
     * </ul>
     */
    private BlockPos scanPrioritizedVisibleOre(World world, Vec3d eyes, int radius,
                                               Predicate<BlockState> pred, Set<BlockPos> exclude,
                                               long now, boolean rareOnly) {
        BlockPos center = elara.getBlockPos();
        int ry = Math.min(radius, 10);
        BlockPos.Mutable cursor = new BlockPos.Mutable();

        BlockPos bestPos = null;
        int bestTier = Integer.MIN_VALUE;
        double bestDistSq = Double.MAX_VALUE;

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -ry; dy <= ry; dy++) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (exclude.contains(cursor)) continue;
                    BlockState st = world.getBlockState(cursor);
                    if (st.isAir() || !pred.test(st)) continue;

                    int prio = OreFilterRegistry.orePriority(st);
                    boolean isRare = prio >= OreFilterRegistry.RARE_PRIORITY_THRESHOLD;
                    if (rareOnly && !isRare) continue;

                    // Compute effective tier before raycasting so we skip lower-tier candidates quickly!
                    boolean harvestable = WorkUtil.canAnyOwnedToolHarvest(elara, st);
                    if (!harvestable) {
                        Long blockedUntil = unupgradeableUntil.get(cursor);
                        if (blockedUntil != null && now < blockedUntil) continue;
                    }
                    // Rare ores (>=80) always keep their full priority even if they require auto-upgrading pickaxe;
                    // Common unharvestable ores rank below harvestable common ores.
                    int effectiveTier = isRare ? (prio + 100) : (harvestable ? prio : (prio - 40));

                    double distSq = center.getSquaredDistance(cursor);
                    if (effectiveTier < bestTier) continue;
                    if (effectiveTier == bestTier && distSq >= bestDistSq) continue;

                    // Multi-angle cave visibility check (anti-X-ray, yet spots exposed ores seen from owner or adjacent cave angle!)
                    if (!WorkUtil.isCaveVisible(world, elara, cursor)) {
                        continue;
                    }

                    bestTier = effectiveTier;
                    bestDistSq = distSq;
                    bestPos = cursor.toImmutable();
                }
            }
        }
        return bestPos;
    }

    private BlockPos scanVisibleTarget(World world, Vec3d eyes, int radius,
                                       Predicate<BlockState> pred, Set<BlockPos> exclude, long now) {
        for (int tries = 0; tries < 20; tries++) {
            BlockPos p = WorkUtil.findNearestBlock(world, elara.getBlockPos(), radius, pred, exclude);
            if (p == null) return null;
            BlockState st = world.getBlockState(p);
            if (WorkUtil.isLog(st) && !WorkUtil.isNaturalTreeLog(world, p)) {
                exclude.add(p);
                blacklist(now, p);
                continue;
            }
            if (WorkUtil.isOre(st)) {
                if (!WorkUtil.isCaveVisible(world, elara, p)) {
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
        boolean wood = ConfigManager.get().behavior.autoGatherWood;
        boolean crops = ConfigManager.get().behavior.autoGatherCrops;
        return st -> !isBlacklistedBlock(st)
            && (WorkUtil.isOre(st) || (wood && WorkUtil.isLog(st)) || (crops && WorkUtil.isMatureCrop(st)));
    }

    private boolean isBlacklistedBlock(BlockState st) {
        return isBlacklistedForEntity(elara, st);
    }

    private static boolean isBlacklistedForEntity(ElaraEntity entity, BlockState st) {
        if (WorkUtil.isOre(st) && !OreFilterRegistry.isOreAllowed(st, entity)) {
            return true;
        }
        if (entity == null || entity.getGatherBlacklist().isEmpty()) return false;
        Block block = st.getBlock();
        Item blockAsItem = block.asItem();
        if (blockAsItem != Items.AIR && entity.isGatherBlacklisted(blockAsItem)) return true;
        Item dropItem = BLOCK_ITEM.get(block);
        if (dropItem != null && entity.isGatherBlacklisted(dropItem)) return true;
        return false;
    }

    private Predicate<BlockState> predicateForTask(Task t) {
        return predicateForTask(elara, t);
    }

    private static Predicate<BlockState> predicateForTask(ElaraEntity entity, Task t) {
        return switch (t.kind) {
            case MINE -> st -> WorkUtil.isOre(st) && !isBlacklistedForEntity(entity, st);
            case CHOP -> WorkUtil::isLog;
            case HARVEST -> WorkUtil::isMatureCrop;
            case OBTAIN -> predicateForItem(t.item);
            default -> null;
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
        // Dynamic modpack ore reverse-lookup (e.g. create:raw_zinc -> zinc_ore / deepslate_zinc_ore!)
        Set<Block> moddedOres = resolveModdedOreBlocks(item);
        if (!moddedOres.isEmpty()) {
            return st -> moddedOres.contains(st.getBlock());
        }
        return null;
    }

    private static final Map<Item, Set<Block>> MODDED_ORE_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    /** Maps a modded raw/gem/ingot item (e.g. {@code create:raw_zinc}, {@code mythicmetals:raw_tin}) to matching world ore blocks. */
    public static Set<Block> resolveModdedOreBlocks(Item item) {
        if (item == null || item == Items.AIR) return Set.of();
        return MODDED_ORE_CACHE.computeIfAbsent(item, it -> {
            String stem = extractOreMaterialStem(it);
            if (stem == null || stem.length() < 2) return Set.of();
            Set<Block> hits = new HashSet<>();
            for (Block b : net.minecraft.registry.Registries.BLOCK) {
                BlockState st = b.getDefaultState();
                if (!WorkUtil.isOre(st)) continue;
                String bp = net.minecraft.registry.Registries.BLOCK.getId(b).getPath();
                if (bp.equals(stem + "_ore")
                        || bp.equals("deepslate_" + stem + "_ore")
                        || bp.equals("nether_" + stem + "_ore")
                        || bp.equals("end_" + stem + "_ore")
                        || bp.endsWith("_" + stem + "_ore")) {
                    hits.add(b);
                }
            }
            return hits.isEmpty() ? Set.of() : Set.copyOf(hits);
        });
    }

    public static Block findSampleModdedOreBlock(Item item) {
        Set<Block> s = resolveModdedOreBlocks(item);
        return s.isEmpty() ? null : s.iterator().next();
    }

    private static String extractOreMaterialStem(Item item) {
        String p = net.minecraft.registry.Registries.ITEM.getId(item).getPath();
        if (p.startsWith("raw_")) return p.substring(4);
        String[] suffixes = { "_ingot", "_gem", "_crystal", "_shard", "_dust", "_chunk", "_nugget" };
        for (String suf : suffixes) {
            if (p.endsWith(suf) && p.length() > suf.length() + 1) {
                return p.substring(0, p.length() - suf.length());
            }
        }
        return p;
    }

    public static boolean isGettable(Task t) {
        return t != null && predicateForTask(null, t) != null;
    }

    public static boolean hasNearbyTarget(ElaraEntity elara, Task t) {
        Predicate<BlockState> pred = (t == null) ? null : predicateForTask(elara, t);
        if (pred == null) return false;
        int radius = ConfigManager.get().behavior.workSearchRadius;
        World world = elara.getEntityWorld();
        Set<BlockPos> exclude = new HashSet<>();
        for (int tries = 0; tries < 24; tries++) {
            BlockPos p = WorkUtil.findNearestBlock(world, elara.getBlockPos(), radius, pred, exclude);
            if (p == null) return false;
            BlockState st = world.getBlockState(p);
            if (WorkUtil.isLog(st) && !WorkUtil.isNaturalTreeLog(world, p)) {
                exclude.add(p);
                continue;
            }
            // Must match findTargetFor()'s cave-visibility check so SurvivalTechPlanner NEVER queues
            // an impossible gather task for an invisible buried ore and loops forever!
            if (WorkUtil.isOre(st) && !WorkUtil.isCaveVisible(world, elara, p)) {
                exclude.add(p);
                continue;
            }
            return true;
        }
        return false;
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
        if (t == null) return elara.getTasks().isEmpty() ? "顺手采几块矿" : "准备干你交代的活";
        return switch (t.kind) {
            case MINE -> "挖矿中";
            case CHOP -> "砍树中";
            case HARVEST -> "收庄稼中";
            case OBTAIN -> "收集" + WorkUtil.displayName(t.item);
            default -> t.label();
        };
    }

    private String doneMessage(Task t) {
        return switch (t.kind) {
            case MINE -> "这片矿挖好啦，都在我包里~";
            case CHOP -> "木头砍够咯~";
            case OBTAIN -> "你要的" + WorkUtil.displayName(t.item) + "弄好啦，给你~";
            case HARVEST -> "庄稼收好补种完啦~";
            default -> "这项任务完成啦~";
        };
    }

    private void finishActive(String message) {
        Task t = elara.getTask();
        // Only hand over items if no further tech-chain tasks are waiting behind this sub-step!
        if (t != null && t.kind == Task.Kind.OBTAIN && t.item != null && elara.getTasks().size() <= 1 && pendingHighTierOrePos == null) {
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
