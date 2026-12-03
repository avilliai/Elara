package xyz.apollodorus.elara.entity.goal;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.LootableContainerBlockEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.ai.MemoryStore;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.ItemAppraiser;
import xyz.apollodorus.elara.entity.work.PathAssist;
import xyz.apollodorus.elara.entity.work.WorkUtil;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Autonomous Split-Up Exploration &amp; Raid Goal ("分头探索 / 去把前面的地狱要塞刷了"):
 * <ul>
 *   <li>Unleashes follow teleport so Elara can venture 60–120 blocks ahead independently.</li>
 *   <li>Actively hunts hostiles in {@code raid} mode (engaging via {@link ElaraAttackGoal} + vacuuming drops),
 *       loots dungeon chests far from home, and logs landmarks (Spawners, Nether Fortress, Bastion, Rare Ores).</li>
 *   <li>Uses {@link PathAssist} + mid-air Fall-Clutch to traverse 3D Nether cliffs/bridges safely, then returns
 *       to the player with a complete spoken &amp; LLM-aware field report!</li>
 * </ul>
 */
public class ExpeditionGoal extends Goal {
    public static final class ExpeditionState {
        public final String mode;         // "scout" | "raid"
        public final String targetHint;
        public final BlockPos startPos;
        public final Direction heading;
        public final int maxDistance;
        public final long endTick;

        public BlockPos currentWaypoint;
        public int stepIndex = 0;
        public boolean returning = false;
        public boolean announcedMidpoint = false;
        public final Set<String> discoveries = new LinkedHashSet<>();
        public final Set<BlockPos> lootedChests = new HashSet<>();
        public final Map<String, Integer> kills = new LinkedHashMap<>();
        public int itemsLooted = 0;
        public LivingEntity lastTrackedTarget = null;

        public ExpeditionState(String mode, String targetHint, BlockPos startPos, Direction heading, int maxDistance, long endTick) {
            this.mode = mode == null ? "scout" : mode;
            this.targetHint = targetHint == null ? "" : targetHint;
            this.startPos = startPos.toImmutable();
            this.heading = heading;
            this.maxDistance = Math.clamp(maxDistance, 24, 140);
            this.endTick = endTick;
        }
    }

    private final ElaraEntity elara;
    private final PathAssist assist = new PathAssist();
    private int repathCd = 0;
    private int scanCd = 0;
    private int waypointStuckTicks = 0;

    public ExpeditionGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    /**
     * Ticked from {@link ElaraEntity#tick()} even while {@link ElaraAttackGoal} owns {@code Control.MOVE},
     * so kills are counted, drops are vacuumed, and new hostiles in a Nether Fortress are chain-targeted!
     */
    public static void tickCombatAndRadar(ServerWorld sw, ElaraEntity elara) {
        ExpeditionState st = elara.getExpedition();
        if (st == null) return;

        // Track kill completion + vacuum drops
        if (st.lastTrackedTarget != null && !st.lastTrackedTarget.isAlive()) {
            String mobName = st.lastTrackedTarget.getType().getName().getString();
            st.kills.merge(mobName, 1, Integer::sum);
            st.lastTrackedTarget = null;
            st.itemsLooted += WorkUtil.vacuumDrops(sw, elara, 7.0);
        }

        // Low-HP emergency retreat!
        if (elara.isLowHealth() && !st.returning) {
            st.returning = true;
            elara.setTarget(null);
            SpeechBus.speak(elara, "前边火力有点猛我血不多啦，先撤回来找你汇合~");
            return;
        }

        if (sw.getTime() >= st.endTick && !st.returning) {
            st.returning = true;
        }

        // In "raid" mode (or self-defense), actively acquire nearby hostiles within 20 blocks!
        if (!st.returning && elara.getTarget() == null && "raid".equalsIgnoreCase(st.mode)) {
            List<HostileEntity> hostiles = sw.getEntitiesByClass(
                HostileEntity.class, elara.getBoundingBox().expand(20.0, 10.0, 20.0),
                h -> h.isAlive() && !h.isSpectator());
            HostileEntity best = null;
            double bestSq = Double.MAX_VALUE;
            for (HostileEntity h : hostiles) {
                double d = elara.squaredDistanceTo(h);
                if (d < bestSq) { bestSq = d; best = h; }
            }
            if (best != null) {
                elara.setTarget(best);
                st.lastTrackedTarget = best;
            }
        } else if (elara.getTarget() != null) {
            st.lastTrackedTarget = elara.getTarget();
        }
    }

    @Override
    public boolean canStart() {
        return elara.getTarget() == null && elara.getExpedition() != null;
    }

    @Override
    public boolean shouldContinue() {
        return elara.getTarget() == null && elara.getExpedition() != null;
    }

    @Override
    public void start() {
        this.repathCd = 0;
        this.waypointStuckTicks = 0;
        this.assist.reset();
        ExpeditionState st = elara.getExpedition();
        if (st != null) {
            elara.setActivity("raid".equalsIgnoreCase(st.mode) ? "自主清剿探索中" : "前方独立探路中");
            if (st.currentWaypoint == null) {
                st.currentWaypoint = computeNextWaypoint(st);
            }
        }
    }

    @Override
    public void stop() {
        this.assist.reset();
        elara.getNavigation().stop();
        if (elara.getExpedition() == null && elara.getTask() == null) {
            elara.setActivity("闲着");
        }
    }

    @Override
    public void tick() {
        ExpeditionState st = elara.getExpedition();
        if (st == null || !(elara.getEntityWorld() instanceof ServerWorld sw)) return;

        // Sweep loose drops along the route
        if (sw.getTime() % 10 == 0) {
            st.itemsLooted += WorkUtil.vacuumDrops(sw, elara, 5.5);
        }

        // Periodic environment discovery scan
        if (--scanCd <= 0) {
            scanCd = 25;
            scanDiscoveriesAndChests(sw, st);
        }

        // Returning to owner phase!
        if (st.returning) {
            PlayerEntity owner = elara.getOwner();
            BlockPos dest = owner != null ? owner.getBlockPos() : st.startPos;
            if (elara.getBlockPos().isWithinDistance(dest, 5.0)) {
                finishAndReport(sw, st);
                return;
            }
            if (sw.getTime() > st.endTick + 240L || elara.squaredDistanceTo(Vec3d.ofCenter(dest)) > 3600.0) {
                // Failsafe recall teleport if far away on return leg
                elara.requestTeleport(dest.getX() + 0.5, dest.getY(), dest.getZ() + 0.5);
                finishAndReport(sw, st);
                return;
            }
            moveToward(sw, dest);
            return;
        }

        // Outbound exploration waypoints
        boolean isRoam = "roam".equalsIgnoreCase(st.mode);
        if (st.currentWaypoint == null || elara.getBlockPos().isWithinDistance(st.currentWaypoint, 4.5) || waypointStuckTicks > 80) {
            st.stepIndex++;
            waypointStuckTicks = 0;
            assist.reset();
            int maxSteps = isRoam ? 6 : Math.max(2, st.maxDistance / 16);
            if (st.stepIndex > maxSteps) {
                st.returning = true;
                return;
            }
            st.currentWaypoint = computeNextWaypoint(st);
        }

        waypointStuckTicks++;
        moveToward(sw, st.currentWaypoint);
    }

    private void moveToward(ServerWorld sw, BlockPos wp) {
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        Vec3d c = Vec3d.ofCenter(wp);
        elara.getLookControl().lookAt(c);
        if (--repathCd <= 0) {
            repathCd = 10;
            elara.getNavigation().startMovingTo(c.x, c.y, c.z, b.moveSpeed * 1.15);
        }
        Path p = elara.getNavigation().getCurrentPath();
        boolean reaches = p != null && p.reachesTarget();
        if (elara.getNavigation().isIdle() && !reaches) {
            if (assist.tickToward(sw, elara, b, wp)) {
                waypointStuckTicks = Math.max(0, waypointStuckTicks - 2);
            }
        }
    }

    private BlockPos computeNextWaypoint(ExpeditionState st) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return st.startPos;

        // Wide multi-direction sightseeing loop when told "自己逛逛吧 / 到处转转" ("roam")!
        if ("roam".equalsIgnoreCase(st.mode)) {
            double angle = (st.stepIndex * 1.15) + (elara.getRandom().nextDouble() * 0.45);
            double r = 24.0 + (st.stepIndex % 3) * 14.0;
            int tx = st.startPos.getX() + (int) Math.round(Math.cos(angle) * r);
            int tz = st.startPos.getZ() + (int) Math.round(Math.sin(angle) * r);
            return findWalkableNear(sw, tx, elara.getBlockY(), tz);
        }

        int dist = Math.min(st.maxDistance, (st.stepIndex + 1) * 16);

        // Snap toward Nether Fortress / Bastion / Spawner blocks if detected ahead!
        String hint = st.targetHint.toLowerCase();
        if (hint.contains("要塞") || hint.contains("fortress") || "raid".equalsIgnoreCase(st.mode)) {
            BlockPos fort = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 24,
                s -> s.isOf(Blocks.SPAWNER) || s.isOf(Blocks.NETHER_BRICKS) || s.isOf(Blocks.NETHER_BRICK_FENCE), null);
            if (fort != null && fort.getSquaredDistance(st.startPos) > elara.getBlockPos().getSquaredDistance(st.startPos)) {
                return fort.up();
            }
        }

        int tx = st.startPos.getX() + st.heading.getOffsetX() * dist;
        int tz = st.startPos.getZ() + st.heading.getOffsetZ() * dist;
        return findWalkableNear(sw, tx, elara.getBlockY(), tz);
    }

    private BlockPos findWalkableNear(ServerWorld sw, int tx, int baseY, int tz) {
        for (int dy = 8; dy >= -16; dy--) {
            BlockPos ground = new BlockPos(tx, baseY + dy, tz);
            if (sw.getBlockState(ground).isSolidBlock(sw, ground)
                    && sw.getBlockState(ground.up()).isReplaceable()
                    && sw.getBlockState(ground.up(2)).isReplaceable()
                    && sw.getFluidState(ground.up()).isEmpty()) {
                return ground.up();
            }
        }
        return new BlockPos(tx, baseY, tz);
    }

    private void scanDiscoveriesAndChests(ServerWorld sw, ExpeditionState st) {
        BlockPos center = elara.getBlockPos();
        BlockPos home = elara.getHomePos();
        boolean farFromHome = home == null || home.getSquaredDistance(center) > 36 * 36;

        for (int dx = -10; dx <= 10; dx += 2) {
            for (int dz = -10; dz <= 10; dz += 2) {
                for (int dy = -5; dy <= 6; dy++) {
                    BlockPos p = center.add(dx, dy, dz);
                    BlockState bs = sw.getBlockState(p);
                    if (bs.isAir()) continue;
                    Block b = bs.getBlock();
                    if (b == Blocks.SPAWNER) {
                        if (st.discoveries.add("刷怪笼(" + p.getX() + "," + p.getY() + "," + p.getZ() + ")") && !st.announcedMidpoint) {
                            st.announcedMidpoint = true;
                            SpeechBus.speak(elara, "前面发现刷怪笼啦（坐标 " + p.getX() + "," + p.getY() + "," + p.getZ() + "），我先上！");
                        }
                    } else if (b == Blocks.NETHER_BRICKS) {
                        st.discoveries.add("下界要塞结构");
                    } else if (b == Blocks.NETHER_WART) {
                        st.discoveries.add("下界疣种植区");
                    } else if (b == Blocks.GILDED_BLACKSTONE || b == Blocks.POLISHED_BLACKSTONE_BRICKS) {
                        st.discoveries.add("猪灵堡垒遗迹");
                    } else if (b == Blocks.BELL) {
                        st.discoveries.add("村庄(" + p.getX() + "," + p.getY() + "," + p.getZ() + ")");
                    } else if (b == Blocks.CRYING_OBSIDIAN) {
                        st.discoveries.add("废弃传送门(" + p.getX() + "," + p.getY() + "," + p.getZ() + ")");
                    } else if (b == Blocks.DIAMOND_ORE || b == Blocks.DEEPSLATE_DIAMOND_ORE) {
                        if (WorkUtil.isExposed(sw, p)) st.discoveries.add("裸露钻石矿(" + p.getX() + "," + p.getY() + "," + p.getZ() + ")");
                    } else if (b == Blocks.ANCIENT_DEBRIS) {
                        st.discoveries.add("远古残骸(" + p.getX() + "," + p.getY() + "," + p.getZ() + ")");
                    } else if ((b == Blocks.CHEST || b == Blocks.BARREL) && farFromHome && !st.lootedChests.contains(p)) {
                        st.lootedChests.add(p.toImmutable());
                        st.discoveries.add("战利品箱(" + p.getX() + "," + p.getY() + "," + p.getZ() + ")");
                        if ("raid".equalsIgnoreCase(st.mode) && p.isWithinDistance(center, 5.0)
                                && sw.getBlockEntity(p) instanceof LootableContainerBlockEntity chest) {
                            st.itemsLooted += lootValuablesFromDungeonChest(chest);
                        }
                    }
                }
            }
        }
    }

    private int lootValuablesFromDungeonChest(LootableContainerBlockEntity chest) {
        int taken = 0;
        for (int i = 0; i < chest.size(); i++) {
            ItemStack s = chest.getStack(i);
            if (s.isEmpty()) continue;
            if (ItemAppraiser.evaluateItemScore(s) >= 25) {
                int before = s.getCount();
                ItemStack rem = elara.addToInventory(s.copy());
                int moved = before - (rem.isEmpty() ? 0 : rem.getCount());
                if (moved > 0) {
                    taken += moved;
                    chest.setStack(i, rem);
                }
            }
        }
        if (taken > 0) chest.markDirty();
        return taken;
    }

    private void finishAndReport(ServerWorld sw, ExpeditionState st) {
        elara.setExpedition(null);
        elara.clearGarrison();
        elara.setFollowing(true);
        StringBuilder summary = new StringBuilder();
        if (!st.kills.isEmpty()) {
            summary.append("清掉了 ");
            st.kills.forEach((k, v) -> summary.append(k).append("×").append(v).append(" "));
        }
        if (!st.discoveries.isEmpty()) {
            if (!summary.isEmpty()) summary.append("，");
            summary.append("发现了 ").append(String.join("、", st.discoveries.stream().limit(4).toList()));
        }
        if (st.itemsLooted > 0) {
            summary.append("，战利品（共 ").append(st.itemsLooted).append(" 件）都装我大背包里啦~");
        }
        String report = summary.isEmpty()
            ? "前面一圈探回来啦，暂时没碰到大群怪物或特殊遗迹~"
            : "我探完回来啦！" + summary;

        MemoryStore.record(elara, "[自主探索汇报] " + report);
        if (ElaraMod.BRAIN == null || !ElaraMod.BRAIN.proactive(elara, "刚结束独立探索回到玩家身边，向他汇报成果：" + report)) {
            SpeechBus.speak(elara, report);
        }
    }
}
