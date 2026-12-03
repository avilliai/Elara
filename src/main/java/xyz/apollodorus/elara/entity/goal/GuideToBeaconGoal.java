package xyz.apollodorus.elara.entity.goal;

import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.PathAssist;

import java.util.EnumSet;

/**
 * 星标带路：当玩家投掷信标、{@link ElaraEntity#setGuideTarget} 给了她一个落点，她就带路过去——
 * 这正是用来在崎岖地形帮玩家搭路的（沿途卡住会垒瞬时星辉柱/架桥，复用 {@link PathAssist}）。
 *
 * <p>优先级低于战斗/冲向受击玩家（Swim/Rush/Attack），所以「保护玩家」仍是最高优先级：战斗时这个目标被抢占、
 * 战斗结束后自动继续前往落点。抵达后她在周围闲逛并开始 30s 计时；若 30s 内玩家没到附近、或玩家途中遭到攻击，
 * 就传送回玩家身边并结束带路。再投一次信标会替换目标，{@code /elara stop|come} 会清除（见 clearTask→clearGuide）。
 */
public class GuideToBeaconGoal extends Goal {
    private static final double ARRIVE_DIST_SQ = 9.0;   // ~3 blocks: close enough to count as "arrived"
    private static final double OWNER_NEAR_SQ = 36.0;   // ~6 blocks: owner caught up → done

    private final ElaraEntity elara;
    private final PathAssist assist = new PathAssist();
    private int repathCd;
    private int loiterCd;
    private int travelTicks;

    public GuideToBeaconGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        return elara.isGuiding() && elara.getTarget() == null;
    }

    @Override
    public boolean shouldContinue() {
        // Keep the goal alive while a guide is set; the selector preempts it for combat (higher priority),
        // and it resumes once the fight ends.
        return elara.isGuiding();
    }

    @Override
    public void start() {
        this.repathCd = 0;
        this.loiterCd = 0;
        this.travelTicks = 0;
        assist.reset();
    }

    @Override
    public void stop() {
        assist.reset();
        elara.getNavigation().stop();
    }

    @Override
    public boolean shouldRunEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return;
        BlockPos target = elara.getGuideTarget();
        if (target == null) return;
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        Vec3d center = Vec3d.ofCenter(target);
        elara.getLookControl().lookAt(center);

        if (!elara.isGuideArrived()) {
            travel(sw, b, target, center);
        } else {
            loiter(sw, b, target, center);
        }
    }

    /** Path to the beacon, bridging/pillaring through rough terrain when stuck; mark arrived when close. */
    private void travel(ServerWorld sw, ElaraConfig.Behavior b, BlockPos target, Vec3d center) {
        double dsq = elara.squaredDistanceTo(center);
        if (dsq <= ARRIVE_DIST_SQ) {
            elara.getNavigation().stop();
            elara.markGuideArrived();
            return;
        }
        travelTicks++;

        if (--repathCd <= 0) {
            repathCd = 10;
            elara.getNavigation().startMovingTo(center.x, center.y, center.z, b.moveSpeed * 1.1);
        }

        // Terrain assist: when she genuinely can't path there (a wall / a gap / a height), break or lay
        // transient void matter — this is the whole point (helping the player cross rough ground).
        if (b.allowOwnerPathAssist) {
            Path path = elara.getNavigation().getCurrentPath();
            boolean reaches = path != null && path.reachesTarget();
            if (elara.getNavigation().isIdle() && !reaches) {
                assist.tickToward(sw, elara, b, target);
            } else if (!elara.getNavigation().isIdle()) {
                assist.reset();
            }
        }

        // If she's been trying a very long time and is at least nearish, treat it as arrived so she
        // doesn't grind forever on an impossible spot.
        if (travelTicks > 600 && dsq <= 64.0) {
            elara.getNavigation().stop();
            elara.markGuideArrived();
        }
    }

    /** Loiter near the beacon; finish when the owner arrives, or teleport back on timeout / owner-attacked. */
    private void loiter(ServerWorld sw, ElaraConfig.Behavior b, BlockPos target, Vec3d center) {
        PlayerEntity owner = elara.getOwner();

        // Owner caught up to the spot → guide complete.
        if (owner != null && owner.squaredDistanceTo(center) <= OWNER_NEAR_SQ) {
            speak(ElaraConfig.pickOne(ConfigManager.get().prompts.guideArrive));
            elara.clearGuide();
            elara.getNavigation().stop();
            return;
        }

        // Owner was attacked while she's waiting here, or 30s passed without him showing → go back to him.
        if (elara.isRushingToOwner() || elara.guideLoiterExpired()) {
            if (owner != null) {
                elara.getNavigation().stop();
                elara.requestTeleport(owner.getX(), owner.getY(), owner.getZ());
            }
            speak(ElaraConfig.pickOne(ConfigManager.get().prompts.guideTimeout));
            elara.clearGuide();
            return;
        }

        // Gentle pottering around the beacon while she waits.
        if (--loiterCd <= 0 && elara.getNavigation().isIdle()) {
            loiterCd = 20 + elara.getRandom().nextInt(40);
            double r = 2.5;
            double nx = center.x + (elara.getRandom().nextDouble() * 2 - 1) * r;
            double nz = center.z + (elara.getRandom().nextDouble() * 2 - 1) * r;
            elara.getNavigation().startMovingTo(nx, center.y, nz, b.moveSpeed * 0.5);
        }
    }

    private void speak(String prompt) {
        if (ElaraMod.BRAIN != null && prompt != null && !prompt.isBlank()) {
            ElaraMod.BRAIN.proactive(elara, prompt);
        }
    }
}
