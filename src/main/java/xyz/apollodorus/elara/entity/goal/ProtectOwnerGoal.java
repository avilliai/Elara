package xyz.apollodorus.elara.entity.goal;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.WorkUtil;

import java.util.EnumSet;
import java.util.List;

/**
 * Target-selection goal: when combat is enabled she locks onto hostiles threatening her owner
 * (or herself), letting {@link ElaraAttackGoal} close in and strike — sword up close, the void
 * combo at range. Ports the gist of the original plugins/Guardian.js scan/engage.
 *
 * <p>She is deliberately NOT omniscient: she only targets a mob she can actually
 * SEE and can actually build a path to. A hostile walled off behind blocks, or
 * across a gap she can't cross, simply isn't chosen — so she never stands aggro'd
 * at a wall (the same honesty {@link WorkGoal} applies to buried ore). The one
 * exception is retaliation: anything actively hitting her is fair game.
 */
public class ProtectOwnerGoal extends Goal {
    private static final double ATTACK_REACH_SQ = 9.0; // ~3 blocks: melee range

    private final ElaraEntity elara;
    private LivingEntity candidate;

    // stuck-guard: drop a target she stops closing on (a wall between them)
    private double lastDistSq = Double.MAX_VALUE;
    private int noProgressTicks;
    // brief cooldown so a just-dropped unreachable mob isn't re-locked instantly
    private LivingEntity recentlyDropped;
    private long dropCooldownUntil;
    // periodic re-target so a near threat (esp. one hitting her) takes over from a far one
    private int retargetCd;

    public ProtectOwnerGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.TARGET));
    }

    @Override
    public boolean canStart() {
        if (!elara.isCombatEnabled()) return false;
        this.candidate = findThreat();
        return candidate != null;
    }

    @Override
    public boolean shouldContinue() {
        if (!elara.isCombatEnabled()) return false;
        LivingEntity t = elara.getTarget();
        if (t == null || !t.isAlive()) return false;
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        double maxChase = b.maxChaseDistance;
        double dsq = elara.squaredDistanceTo(t);
        // A visible mob she can range is engageable out to the (larger) ranged distance, not just maxChase.
        double keepSq = Math.max(maxChase * maxChase,
            (b.combatRangedEnabled ? b.rangedMaxDistance * b.rangedMaxDistance : 0));
        if (dsq > keepSq) return false;

        // Out of melee range and not closing the gap (and it isn't hitting her) → she's
        // stuck against terrain. Give the spot up instead of freezing aggro'd at a wall — UNLESS
        // she's a ranged fighter still holding a clear line on it (then standing off is intended).
        boolean rangedHolding = b.combatRangedEnabled && elara.canSee(t)
            && dsq <= b.rangedMaxDistance * b.rangedMaxDistance;
        if (dsq > ATTACK_REACH_SQ && elara.getAttacker() != t && !rangedHolding) {
            if (dsq >= lastDistSq - 0.05) {
                if (++noProgressTicks > 60) {
                    recentlyDropped = t;
                    dropCooldownUntil = elara.getEntityWorld().getTime() + 100L;
                    return false;
                }
            } else {
                noProgressTicks = 0;
            }
        } else {
            noProgressTicks = 0;
        }
        lastDistSq = dsq;
        return true;
    }

    @Override
    public void start() {
        elara.setTarget(candidate);
        this.lastDistSq = Double.MAX_VALUE;
        this.noProgressTicks = 0;
        WorkUtil.equipTool(elara, WorkUtil.ToolKind.SWORD);
    }

    @Override
    public void stop() {
        elara.setTarget(null);
        this.candidate = null;
    }

    /**
     * 周期性重选目标：盯着远处怪打、却被近处怪贴脸打死，是一形态风筝的主要死法。这里每 ~0.5s 复查一次——
     * 正在打她的近处怪最优先，其次是明显更近且能打的威胁——让她始终先解决离自己最近的威胁。
     */
    @Override
    public void tick() {
        if (--retargetCd > 0) return;
        retargetCd = 10;
        LivingEntity current = elara.getTarget();
        if (current == null || !elara.isCombatEnabled()) return;
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        double curSq = elara.squaredDistanceTo(current);

        LivingEntity attacker = elara.getAttacker();
        if (attacker instanceof HostileEntity && attacker.isAlive() && attacker != current
                && elara.squaredDistanceTo(attacker) + 1.0 < curSq) {
            switchTo(attacker);
            return;
        }
        LivingEntity nearer = nearestEngageable(b);
        if (nearer != null && nearer != current && elara.squaredDistanceTo(nearer) + 9.0 < curSq) {
            switchTo(nearer);
        }
    }

    private void switchTo(LivingEntity t) {
        elara.setTarget(t);
        this.lastDistSq = Double.MAX_VALUE;
        this.noProgressTicks = 0;
    }

    /** Nearest hostile she can honestly engage (see + reach/range), scanned around owner-or-self. */
    private LivingEntity nearestEngageable(ElaraConfig.Behavior b) {
        Box box = scanBox(b.guardRadius);
        LivingEntity best = null;
        double bestSq = Double.MAX_VALUE;
        for (Entity e : elara.getEntityWorld().getOtherEntities(elara, box,
                x -> x instanceof HostileEntity && x.isAlive())) {
            LivingEntity le = (LivingEntity) e;
            if (!canEngage(le, b)) continue;
            double sq = threatScore(le);
            if (sq < bestSq) { bestSq = sq; best = le; }
        }
        return best;
    }

    /**
     * Intelligent Threat-Priority Matrix (lower score = strike first!):
     * <ol>
     *   <li>Ignited/nearby Creeper threatening Elara or owner (* 0.12 — #1 emergency interrupt!)</li>
     *   <li>Any hostile actively targeting a low-HP owner (* 0.32)</li>
     *   <li>Ranged / Magic harassers (Skeletons, Pillagers, Witches, Blazes, Ghasts, Evokers) (* 0.30 in Form 2 / * 0.55 in Form 1)</li>
     *   <li>Bosses / High-HP Elites (maxHealth >= 60) (* 0.45)</li>
     *   <li>Nearest melee hostile (* 1.0)</li>
     * </ol>
     */
    private double threatScore(LivingEntity e) {
        double sq = elara.squaredDistanceTo(e);
        if (e instanceof net.minecraft.entity.mob.CreeperEntity creeper) {
            if (creeper.getFuseSpeed() > 0 || creeper.isIgnited() || sq < 49.0) {
                return sq * 0.12;
            }
            return sq * 0.35;
        }
        PlayerEntity owner = elara.getOwner();
        if (owner != null && owner.getHealth() <= 10.0f
                && e instanceof HostileEntity h && h.getTarget() == owner) {
            sq *= 0.32;
        }
        if (e instanceof net.minecraft.entity.ai.RangedAttackMob
                || e instanceof net.minecraft.entity.mob.BlazeEntity
                || e instanceof net.minecraft.entity.mob.GhastEntity
                || e instanceof net.minecraft.entity.mob.WitchEntity) {
            sq *= elara.isFormTwo() ? 0.30 : 0.55;
        }
        if (e.getMaxHealth() >= 60.0f) {
            sq *= 0.45;
        }
        return sq;
    }

    private LivingEntity findThreat() {
        ElaraConfig.Behavior b = ConfigManager.get().behavior;

        // Pile on whatever the owner just swung at — but only if she can honestly get to it.
        LivingEntity assist = elara.getAssistTarget();
        if (assist != null && !elara.isLowHealth() && canEngage(assist, b)) return assist;

        // Retaliation is always allowed: something hitting her is, by definition, right there.
        LivingEntity attacker = elara.getAttacker();
        if (attacker instanceof HostileEntity && attacker.isAlive()) return attacker;

        double r = b.guardRadius;
        PlayerEntity owner = elara.getOwner();

        // When she's badly hurt she stops picking fights and only defends the owner.
        boolean defensiveOnly = elara.isLowHealth();

        // Search around whichever anchor exists; prefer mobs close to companion herself (for better kiting).
        // 驻守时改为以驻守锚点为中心扫描，且只打半径内的怪——她守的是这片区域，不追远。
        Box box = scanBox(r);
        List<Entity> nearby = elara.getEntityWorld().getOtherEntities(elara, box,
            e -> e instanceof HostileEntity && e.isAlive());

        LivingEntity best = null;
        double bestSq = Double.MAX_VALUE;
        for (Entity e : nearby) {
            LivingEntity le = (LivingEntity) e;
            if (defensiveOnly && (owner == null || ((HostileEntity) e).getTarget() != owner)) continue;
            if (!canEngage(le, b)) continue; // skip mobs she can't see / can't reach
            // Prefer mobs closest to companion herself (not owner); 形态二再额外优先远程怪(见 threatScore)。
            double sq = threatScore(le);
            if (sq < bestSq) {
                bestSq = sq;
                best = le;
            }
        }
        return best;
    }

    /**
     * Honest engageability: she must be able to SEE the mob and (optionally) have a
     * real path that actually reaches it. A mob she just gave up on is ignored for a
     * couple of seconds so she doesn't immediately re-lock the same wall.
     */
    private boolean canEngage(LivingEntity e, ElaraConfig.Behavior b) {
        if (e == recentlyDropped && elara.getEntityWorld().getTime() < dropCooldownUntil) return false;
        if (!withinGarrison(e)) return false;   // 驻守时不打区域外的怪
        if (b.combatRequireLineOfSight && !elara.canSee(e)) return false;
        if (b.combatRequireReachable) {
            Path path = elara.getNavigation().findPathTo(e, 0);
            boolean reachable = path != null && path.reachesTarget();
            if (!reachable) {
                // Ranged fallback: a mob she can SEE within ranged band is still engageable
                // (she'll throw void matter across the gap) even with no walking path to it.
                boolean rangedOk = b.combatRangedEnabled && elara.canSee(e)
                    && elara.squaredDistanceTo(e) <= b.rangedMaxDistance * b.rangedMaxDistance;
                if (!rangedOk) return false;
            }
        }
        return true;
    }

    /** Scan box centered on garrison post (when garrisoned), or union of BOTH owner &amp; Elara so travel/beacons always clear threats! */
    private Box scanBox(double r) {
        if (elara.isGarrisoned() && elara.getGarrisonPos() != null) {
            double gr = Math.min(r, Math.max(2.0, ConfigManager.get().behavior.garrisonRadius));
            return new Box(elara.getGarrisonPos()).expand(gr);
        }
        Box selfBox = elara.getBoundingBox().expand(r);
        PlayerEntity owner = elara.getOwner();
        if (owner != null && owner.isAlive() && owner.getEntityWorld() == elara.getEntityWorld()
                && elara.squaredDistanceTo(owner) <= 48.0 * 48.0) {
            return selfBox.union(owner.getBoundingBox().expand(r));
        }
        return selfBox;
    }

    /** When garrisoned, ignore mobs outside the garrison radius so she never chases far from her post. */
    private boolean withinGarrison(Entity e) {
        if (!elara.isGarrisoned()) return true;
        BlockPos g = elara.getGarrisonPos();
        if (g == null) return true;
        double r = Math.max(2.0, ConfigManager.get().behavior.garrisonRadius);
        return e.getBlockPos().getSquaredDistance(g) <= r * r;
    }
}
