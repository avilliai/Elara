package xyz.apollodorus.elara.entity.goal;

import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.PathAssist;

import java.util.EnumSet;

/**
 * Top-priority emergency goal: the moment her bound owner takes a hit, she drops
 * whatever she's doing — work, following, even chasing another mob — and sprints
 * to his side for a few seconds. Driven by {@link ElaraEntity#markOwnerAttacked}
 * (set from the server damage hook) plus a short timer; once she arrives, the normal
 * {@link ProtectOwnerGoal} target + {@link ElaraAttackGoal} take over to punish the attacker.
 *
 * <p>It sits at goal priority 1 (above melee / follow / work) so it preempts their
 * MOVE control while the rush window is open. Only this goal and the follow goal may
 * later bridge/break terrain toward the owner (see PathAssist, §D); chasing a mob
 * never gets that help — she stays honest about what she can reach.
 */
public class RushToOwnerGoal extends Goal {
    private final ElaraEntity elara;
    private final PathAssist assist = new PathAssist();
    private PlayerEntity owner;
    private int repathCooldown;

    public RushToOwnerGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (!elara.isRushingToOwner()) return false;
        if (elara.isFreeSwimming() || elara.isSubmergedInWater()
                || xyz.apollodorus.elara.entity.CompanionImmersionManager.isImmersionBusy(elara)) return false;
        PlayerEntity o = elara.getOwner();
        if (o == null || o.isSpectator() || o.isRemoved()) return false;
        // Already at his side → nothing to rush toward.
        if (elara.squaredDistanceTo(o) < square(reachDistance())) return false;
        this.owner = o;
        return true;
    }

    @Override
    public boolean shouldContinue() {
        if (!elara.isRushingToOwner() || owner == null) return false;
        if (elara.isFreeSwimming() || elara.isSubmergedInWater()
                || xyz.apollodorus.elara.entity.CompanionImmersionManager.isImmersionBusy(elara)) return false;
        if (owner.isRemoved() || owner.isSpectator()) return false;
        return elara.squaredDistanceTo(owner) > square(reachDistance());
    }

    @Override
    public void start() {
        this.repathCooldown = 0;
    }

    @Override
    public void stop() {
        this.owner = null;
        assist.reset();
        elara.getNavigation().stop();
    }

    @Override
    public void tick() {
        if (owner == null) return;
        elara.getLookControl().lookAt(owner, 30.0f, 30.0f);

        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        double dsq = elara.squaredDistanceTo(owner);
        // Teleport only if she's hopelessly far behind — otherwise she runs, so it
        // reads as urgency rather than an X-ray blink to his side.
        if (dsq > square(b.teleportDistance)) {
            elara.getNavigation().stop();
            elara.requestTeleport(owner.getX(), owner.getY(), owner.getZ());
            return;
        }

        if (--repathCooldown <= 0) {
            repathCooldown = 6;
            elara.getNavigation().startMovingTo(owner, b.moveSpeed * 1.8); // emergency sprint
        }

        // Owner-only terrain assist: kick in only when she genuinely can't path to him.
        if (elara.getEntityWorld() instanceof ServerWorld sw) {
            Path path = elara.getNavigation().getCurrentPath();
            boolean reaches = path != null && path.reachesTarget();
            if (elara.getNavigation().isIdle() && !reaches
                    && dsq > square(reachDistance()) && dsq < square(b.bridgeMaxDistance)) {
                assist.tick(sw, elara, b);
            } else if (!elara.getNavigation().isIdle()) {
                assist.reset();
            }
        }
    }

    private double reachDistance() {
        return Math.max(2.5, ConfigManager.get().behavior.followStopDistance);
    }

    private static double square(double v) {
        return v * v;
    }
}
