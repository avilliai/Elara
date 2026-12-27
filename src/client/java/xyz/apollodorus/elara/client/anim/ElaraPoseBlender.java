package xyz.apollodorus.elara.client.anim;

import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * EntityStudio-inspired Skeletal Montage Pose Blender, Hitstop Controller, AnimDynamics Spring Rig &amp;
 * Frozen-Pose Afterimage Ghost Pool ({@code FrozenPoseMesh} concept!).
 * <ul>
 *   <li><b>Inertial AlphaBlend Cross-Fading</b>: smoothly transitions between any two combat combos, dodges,
 *       or daily poses over {@code 0.08–0.16s} with ZERO abrupt limb snaps!</li>
 *   <li><b>Hitstop (顿帧)</b>: freezes the skeletal playhead for {@code 45–95ms} at heavy strike impact frames
 *       with subtle impact micro-tremor for crisp Wuthering Waves-grade weight!</li>
 *   <li><b>AnimDynamics Secondary Motion</b>: spring-damped aerial roll banking on Form 2 turns &amp; dash inertia!</li>
 *   <li><b>Frozen Pose Afterimages (残影)</b>: snapshots exact bone transforms during Perfect Dodges, Dimension Rifts,
 *       and Star-Step blinks so the renderer can draw luminous translucent ghost silhouettes fading in world space!</li>
 * </ul>
 */
public final class ElaraPoseBlender {
    private ElaraPoseBlender() {}

    /** Complete 6-part humanoid skeletal pose snapshot (radians + body pivot offsets). */
    public static final class PoseSnapshot {
        public float headPitch, headYaw, headRoll;
        public float bodyPitch, bodyYaw, bodyRoll;
        public float rightArmPitch, rightArmYaw, rightArmRoll;
        public float leftArmPitch, leftArmYaw, leftArmRoll;
        public float rightLegPitch, rightLegYaw, rightLegRoll;
        public float leftLegPitch, leftLegYaw, leftLegRoll;

        public void copyFrom(PoseSnapshot o) {
            headPitch = o.headPitch; headYaw = o.headYaw; headRoll = o.headRoll;
            bodyPitch = o.bodyPitch; bodyYaw = o.bodyYaw; bodyRoll = o.bodyRoll;
            rightArmPitch = o.rightArmPitch; rightArmYaw = o.rightArmYaw; rightArmRoll = o.rightArmRoll;
            leftArmPitch = o.leftArmPitch; leftArmYaw = o.leftArmYaw; leftArmRoll = o.leftArmRoll;
            rightLegPitch = o.rightLegPitch; rightLegYaw = o.rightLegYaw; rightLegRoll = o.rightLegRoll;
            leftLegPitch = o.leftLegPitch; leftLegYaw = o.leftLegYaw; leftLegRoll = o.leftLegRoll;
        }

        public PoseSnapshot copy() {
            PoseSnapshot c = new PoseSnapshot();
            c.copyFrom(this);
            return c;
        }

        /** Blends {@code from -> to} by weight {@code w} in {@code [0,1]} into {@code out}. */
        public static void blend(PoseSnapshot from, PoseSnapshot to, float w, PoseSnapshot out) {
            out.headPitch     = ElaraCurves.lerpAngleRad(from.headPitch, to.headPitch, w);
            out.headYaw       = ElaraCurves.lerpAngleRad(from.headYaw, to.headYaw, w);
            out.headRoll      = ElaraCurves.lerpAngleRad(from.headRoll, to.headRoll, w);
            out.bodyPitch     = ElaraCurves.lerpAngleRad(from.bodyPitch, to.bodyPitch, w);
            out.bodyYaw       = ElaraCurves.lerpAngleRad(from.bodyYaw, to.bodyYaw, w);
            out.bodyRoll      = ElaraCurves.lerpAngleRad(from.bodyRoll, to.bodyRoll, w);
            out.rightArmPitch = ElaraCurves.lerpAngleRad(from.rightArmPitch, to.rightArmPitch, w);
            out.rightArmYaw   = ElaraCurves.lerpAngleRad(from.rightArmYaw, to.rightArmYaw, w);
            out.rightArmRoll  = ElaraCurves.lerpAngleRad(from.rightArmRoll, to.rightArmRoll, w);
            out.leftArmPitch  = ElaraCurves.lerpAngleRad(from.leftArmPitch, to.leftArmPitch, w);
            out.leftArmYaw    = ElaraCurves.lerpAngleRad(from.leftArmYaw, to.leftArmYaw, w);
            out.leftArmRoll   = ElaraCurves.lerpAngleRad(from.leftArmRoll, to.leftArmRoll, w);
            out.rightLegPitch = ElaraCurves.lerpAngleRad(from.rightLegPitch, to.rightLegPitch, w);
            out.rightLegYaw   = ElaraCurves.lerpAngleRad(from.rightLegYaw, to.rightLegYaw, w);
            out.rightLegRoll  = ElaraCurves.lerpAngleRad(from.rightLegRoll, to.rightLegRoll, w);
            out.leftLegPitch  = ElaraCurves.lerpAngleRad(from.leftLegPitch, to.leftLegPitch, w);
            out.leftLegYaw    = ElaraCurves.lerpAngleRad(from.leftLegYaw, to.leftLegYaw, w);
            out.leftLegRoll   = ElaraCurves.lerpAngleRad(from.leftLegRoll, to.leftLegRoll, w);
        }
    }

    /** Immutable frozen skeletal ghost left behind in world space during dodges &amp; high-speed rift slashes. */
    public static final class AfterimageGhost {
        public final int entityId;
        public final double worldX, worldY, worldZ;
        public final float bodyYawDeg;
        public final boolean formTwo;
        public final int tintRgb;
        public final long createdNs;
        public final float durationSec;
        public final PoseSnapshot pose;

        public AfterimageGhost(int entityId, double worldX, double worldY, double worldZ,
                               float bodyYawDeg, boolean formTwo, int tintRgb,
                               long createdNs, float durationSec, PoseSnapshot pose) {
            this.entityId = entityId;
            this.worldX = worldX;
            this.worldY = worldY;
            this.worldZ = worldZ;
            this.bodyYawDeg = bodyYawDeg;
            this.formTwo = formTwo;
            this.tintRgb = tintRgb;
            this.createdNs = createdNs;
            this.durationSec = Math.max(0.15f, durationSec);
            this.pose = pose;
        }

        public float progress(long nowNs) {
            return MathHelper.clamp((float) ((nowNs - createdNs) / 1_000_000_000.0) / durationSec, 0.0f, 1.0f);
        }
    }

    private static final class EntityAnimState {
        int lastAnimId = -1;
        int lastAnimStartAge = -1;
        boolean hasLastPose = false;
        final PoseSnapshot blendFrom = new PoseSnapshot();
        final PoseSnapshot lastFinal = new PoseSnapshot();
        long blendStartNs = 0L;
        float blendDurationSec = 0.11f;

        // Hitstop (顿帧) playhead freeze
        long hitstopUntilNs = 0L;
        float hitstopFrozenElapsed = -1.0f;
        float hitstopShakeStrength = 0.0f;

        // AnimDynamics spring-damped aerial banking & secondary inertia
        long lastFrameNs = 0L;
        float lastBodyYawDeg = 0.0f;
        boolean hasPrevYaw = false;
        float springBankRoll = 0.0f;
        float springBankVel = 0.0f;

        // Cached latest live world position & yaw for instant Afterimage capture on S2C packet!
        double lastWorldX, lastWorldY, lastWorldZ;
        float cachedBodyYawDeg;
        boolean cachedFormTwo;
    }

    private static final Map<Integer, EntityAnimState> STATES = new ConcurrentHashMap<>();
    private static final List<AfterimageGhost> GHOSTS = new ArrayList<>();
    private static final int MAX_GHOSTS = 18;

    /** Records latest world transform from renderer so S2C VFX packets can snapshot accurate afterimages anytime. */
    public static void updateEntityTransform(int entityId, double x, double y, double z, float bodyYawDeg, boolean formTwo) {
        if (entityId <= 0) return;
        EntityAnimState st = STATES.computeIfAbsent(entityId, k -> new EntityAnimState());
        st.lastWorldX = x;
        st.lastWorldY = y;
        st.lastWorldZ = z;
        st.cachedBodyYawDeg = bodyYawDeg;
        st.cachedFormTwo = formTwo;
    }

    /** Triggers a crisp Wuthering Waves-style hitstop micro-freeze on Elara's animation playhead! */
    public static void triggerHitstop(int entityId, float durationSec, float microShakeRad) {
        if (entityId <= 0) return;
        EntityAnimState st = STATES.computeIfAbsent(entityId, k -> new EntityAnimState());
        long now = System.nanoTime();
        long targetEnd = now + (long) (MathHelper.clamp(durationSec, 0.03f, 0.16f) * 1_000_000_000.0f);
        if (targetEnd > st.hitstopUntilNs) {
            st.hitstopUntilNs = targetEnd;
            st.hitstopFrozenElapsed = -1.0f; // captures exact elapsed ticks on next frame
            st.hitstopShakeStrength = MathHelper.clamp(microShakeRad, 0.0f, 0.09f);
        }
    }

    /** Returns effective animation elapsed ticks, paused smoothly during active hitstop windows. */
    public static float effectiveElapsedTicks(int entityId, float rawElapsedTicks) {
        EntityAnimState st = STATES.get(entityId);
        if (st == null) return rawElapsedTicks;
        long now = System.nanoTime();
        if (now < st.hitstopUntilNs) {
            if (st.hitstopFrozenElapsed < 0.0f) {
                st.hitstopFrozenElapsed = rawElapsedTicks;
            }
            return st.hitstopFrozenElapsed;
        }
        st.hitstopFrozenElapsed = -1.0f;
        return rawElapsedTicks;
    }

    /** Returns subtle high-frequency impact tremor (radians) during hitstop frames for tactile punch. */
    public static float hitstopTremor(int entityId) {
        EntityAnimState st = STATES.get(entityId);
        if (st == null) return 0.0f;
        long now = System.nanoTime();
        if (now >= st.hitstopUntilNs) return 0.0f;
        float phase = (float) ((now / 1_000_000.0) * 0.28);
        return MathHelper.sin(phase) * st.hitstopShakeStrength;
    }

    /**
     * AnimDynamics damped spring for aerial banking roll in response to yaw turn velocity
     * (gives Form 2 flight &amp; swift turns natural Shorekeeper/Jinhsi aerodynamic lean!).
     */
    public static float updateAerialBankRoll(int entityId, float bodyYawDeg, boolean active) {
        if (entityId <= 0) return 0.0f;
        EntityAnimState st = STATES.computeIfAbsent(entityId, k -> new EntityAnimState());
        long now = System.nanoTime();
        float dt = st.lastFrameNs == 0L ? 0.016f : MathHelper.clamp((float) ((now - st.lastFrameNs) / 1_000_000_000.0), 0.001f, 0.05f);
        st.lastFrameNs = now;

        float targetBank = 0.0f;
        if (active && st.hasPrevYaw) {
            float dYaw = MathHelper.wrapDegrees(bodyYawDeg - st.lastBodyYawDeg);
            float yawRate = dYaw / Math.max(0.008f, dt); // deg/sec
            targetBank = MathHelper.clamp(-yawRate * 0.0011f, -0.20f, 0.20f);
        }
        st.lastBodyYawDeg = bodyYawDeg;
        st.hasPrevYaw = true;

        // Critically-damped harmonic spring (omega=12, zeta=0.85)
        float stiffness = 144.0f;
        float damping = 20.4f;
        float force = (targetBank - st.springBankRoll) * stiffness - st.springBankVel * damping;
        st.springBankVel += force * dt;
        st.springBankRoll = MathHelper.clamp(st.springBankRoll + st.springBankVel * dt, -0.24f, 0.24f);
        return st.springBankRoll;
    }

    /**
     * Applies EntityStudio-style {@code AlphaBlend} inertial cross-fading between outgoing and incoming animations,
     * eliminating sudden limb snapping when chaining combos or canceling into a Perfect Dodge!
     */
    public static void applyInertialBlend(int entityId, int animId, int animStartKey, boolean isCombatAnim,
                                          PoseSnapshot targetPose, PoseSnapshot outPose) {
        if (entityId <= 0) {
            outPose.copyFrom(targetPose);
            return;
        }
        EntityAnimState st = STATES.computeIfAbsent(entityId, k -> new EntityAnimState());
        long now = System.nanoTime();

        boolean changed = (animId != st.lastAnimId) || (animStartKey != st.lastAnimStartAge);
        if (changed) {
            if (st.hasLastPose) {
                st.blendFrom.copyFrom(st.lastFinal);
                st.blendStartNs = now;
                // Snappier 0.085s blend in combat for responsive cancels, silkier 0.16s blend for calm immersion poses
                st.blendDurationSec = isCombatAnim ? 0.085f : 0.16f;
            }
            st.lastAnimId = animId;
            st.lastAnimStartAge = animStartKey;
        }

        if (st.hasLastPose && st.blendStartNs > 0L) {
            float elapsed = (float) ((now - st.blendStartNs) / 1_000_000_000.0);
            if (elapsed < st.blendDurationSec) {
                float w = ElaraCurves.eval(ElaraCurves.BlendOption.CUBIC_IN_OUT, elapsed / st.blendDurationSec);
                PoseSnapshot.blend(st.blendFrom, targetPose, w, outPose);
            } else {
                st.blendStartNs = 0L;
                outPose.copyFrom(targetPose);
            }
        } else {
            outPose.copyFrom(targetPose);
        }

        st.lastFinal.copyFrom(outPose);
        st.hasLastPose = true;
    }

    /** Captures a luminous frozen 3D skeletal Afterimage Ghost at {@code (wx, wy, wz)} using Elara's current pose! */
    public static void spawnAfterimage(int entityId, double wx, double wy, double wz,
                                       float yawOverrideDeg, boolean formTwo, int tintRgb, float durationSec) {
        if (entityId <= 0) return;
        EntityAnimState st = STATES.get(entityId);
        PoseSnapshot snap = (st != null && st.hasLastPose) ? st.lastFinal.copy() : new PoseSnapshot();
        float yaw = Float.isFinite(yawOverrideDeg)
            ? yawOverrideDeg
            : (st != null ? st.cachedBodyYawDeg : 0.0f);
        synchronized (GHOSTS) {
            long now = System.nanoTime();
            pruneExpiredLocked(now);
            if (GHOSTS.size() >= MAX_GHOSTS) {
                GHOSTS.remove(0);
            }
            GHOSTS.add(new AfterimageGhost(entityId, wx, wy, wz, yaw, formTwo, tintRgb, now, durationSec, snap));
        }
    }

    /** Returns active afterimage ghosts belonging to {@code entityId} (and prunes expired ones). */
    public static List<AfterimageGhost> getActiveGhostsFor(int entityId) {
        long now = System.nanoTime();
        List<AfterimageGhost> out = null;
        synchronized (GHOSTS) {
            Iterator<AfterimageGhost> it = GHOSTS.iterator();
            while (it.hasNext()) {
                AfterimageGhost g = it.next();
                if (g.progress(now) >= 1.0f) {
                    it.remove();
                    continue;
                }
                if (g.entityId == entityId) {
                    if (out == null) out = new ArrayList<>(4);
                    out.add(g);
                }
            }
        }
        return out == null ? List.of() : out;
    }

    public static boolean hasActiveGhostsFor(int entityId) {
        long now = System.nanoTime();
        synchronized (GHOSTS) {
            for (AfterimageGhost g : GHOSTS) {
                if (g.entityId == entityId && g.progress(now) < 1.0f) return true;
            }
        }
        return false;
    }

    private static void pruneExpiredLocked(long now) {
        GHOSTS.removeIf(g -> g.progress(now) >= 1.0f);
    }

    public static void clearAll() {
        STATES.clear();
        synchronized (GHOSTS) { GHOSTS.clear(); }
    }
}
