package xyz.apollodorus.elara.client.render;

import net.minecraft.client.model.Dilation;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.math.MathHelper;
import xyz.apollodorus.elara.entity.ElaraEntity;

/**
 * Elara's slim humanoid model (Alex 3px arms + full second-layer hat/jacket/sleeves/pants)
 * with original choreographed Starlight Form 1 &amp; Astral Sovereign Form 2 skeletal animations.
 */
public class ElaraEntityModel extends BipedEntityModel<ElaraRenderState> {
    private static final float DEG = (float) (Math.PI / 180.0);

    public ElaraEntityModel(ModelPart root) {
        super(root);
    }

    public static TexturedModelData getTexturedModelData() {
        return TexturedModelData.of(PlayerEntityModel.getTexturedModelData(new Dilation(0.0f), true), 64, 64);
    }

    @Override
    public void setAngles(ElaraRenderState state) {
        super.setAngles(state);
        if (state.sleeping) return;

        float age = state.renderAge;

        // Form 2: serene, upright mid-air levitation (zero forward hunch while hovering still!)
        if (state.formTwo) {
            float hover = MathHelper.sin(age * 0.10f);
            float sway  = MathHelper.sin(age * 0.06f);
            float moveTilt = MathHelper.clamp((state.limbSwingAmplitude - 0.16f) * 0.20f, 0.0f, 0.11f);
            this.body.pitch = -0.015f + moveTilt + hover * 0.014f;
            this.body.roll  = sway * 0.022f;

            // Graceful natural airborne legs: one gently trailing, one lightly poised
            this.rightLeg.pitch = 0.05f + moveTilt * 0.6f + hover * 0.03f;
            this.rightLeg.roll  = 0.035f;
            this.leftLeg.pitch  = 0.19f + moveTilt * 0.6f - hover * 0.035f;
            this.leftLeg.roll   = -0.04f;

            // Light, poised outward arms (relaxed & airy, never cramped in front)
            this.rightArm.pitch = -0.10f + hover * 0.05f;
            this.rightArm.roll  =  0.22f + sway * 0.04f;
            this.rightArm.yaw   = -0.06f;

            this.leftArm.pitch  = -0.08f - hover * 0.05f;
            this.leftArm.roll   = -0.22f - sway * 0.04f;
            this.leftArm.yaw    =  0.06f;
        } else if (state.limbSwingAmplitude < 0.08f) {
            float breath = MathHelper.sin(age * 0.08f);
            this.rightArm.roll += 0.04f + breath * 0.02f;
            this.leftArm.roll  -= 0.04f + breath * 0.02f;
        }

        if (state.animId != ElaraEntity.ANIM_NONE && state.animDuration > 0.0f) {
            float t = MathHelper.clamp(state.animElapsedTicks / state.animDuration, 0.0f, 1.0f);
            if (t < 1.0f) {
                float env = envelope(t, 0.16f, 0.24f);
                switch (state.animId) {
                    case ElaraEntity.ANIM_F1_1A -> animF1Sweep(t, env);
                    case ElaraEntity.ANIM_F1_2A -> animF1TwinCrescent(t, env);
                    case ElaraEntity.ANIM_F1_3A -> animF1StarHalo(t, env);
                    case ElaraEntity.ANIM_F1_4A -> animF1StarVolley(t, env);
                    case ElaraEntity.ANIM_F1_SKILL -> animF1StarveilWaltz(t, env);
                    case ElaraEntity.ANIM_ULT_AWAKEN -> animAstralAscension(t, env);
                    case ElaraEntity.ANIM_F2_1A -> animF2DaggerFan(t, env);
                    case ElaraEntity.ANIM_F2_2A -> animF2CrossSlash(t, env);
                    case ElaraEntity.ANIM_F2_3A -> animF2StarArray(t, env);
                    case ElaraEntity.ANIM_F2_4A -> animF2StarfallPillar(t, env);
                    case ElaraEntity.ANIM_F2_SKILL -> animF2AstralJudgment(t, env);
                    case ElaraEntity.ANIM_DODGE_DASH -> animCelestialBlink(t, env);
                    case ElaraEntity.ANIM_F2_TELEPORT_CAST -> animF2TeleportCast(t, env);
                    default -> {}
                }
            }
        }

        // Always weld hip & shoulder pivots to the rotated torso so leaning in mid-air NEVER detaches legs from body!
        if (!state.isInSneakingPose) {
            syncJointsToBody(state);
        }
    }

    /**
     * Exact 3D rigid-body kinematics matching {@link ModelPart#rotate} (ZYX intrinsic: pitch X -> yaw Y -> roll Z).
     * Because {@code rightLeg}, {@code leftLeg}, {@code rightArm}, and {@code leftArm} are siblings of {@code body}
     * rather than children in {@link BipedEntityModel}, any {@code body.pitch} or {@code body.roll} (especially
     * backward/forward aerial leans) otherwise shifts the waist away from `(±1.9, 12, 0)` and visibly splits the waist.
     */
    private void syncJointsToBody(ElaraRenderState state) {
        this.body.pitch = MathHelper.clamp(this.body.pitch, -16f * DEG, 22f * DEG);

        attachLimbToBody(this.rightLeg, -1.9f, 12.0f);
        attachLimbToBody(this.leftLeg,   1.9f, 12.0f);
        attachLimbToBody(this.rightArm, -5.0f,  2.0f);
        attachLimbToBody(this.leftArm,   5.0f,  2.0f);

        // Smoothly follow torso tilt with partial hip follow-through when airborne or in Form 2 so posture stays fluid
        if (state.formTwo || Math.abs(this.body.pitch) > 0.04f) {
            float follow = this.body.pitch * 0.45f;
            this.rightLeg.pitch += follow;
            this.leftLeg.pitch  += follow;
            this.rightLeg.yaw = this.body.yaw;
            this.leftLeg.yaw  = this.body.yaw;
        }
    }

    private void attachLimbToBody(ModelPart limb, float localX, float localY) {
        float cp = MathHelper.cos(this.body.pitch);
        float sp = MathHelper.sin(this.body.pitch);
        float cy = MathHelper.cos(this.body.yaw);
        float sy = MathHelper.sin(this.body.yaw);
        float cr = MathHelper.cos(this.body.roll);
        float sr = MathHelper.sin(this.body.roll);

        // 1. Rotate by pitch around X
        float x1 = localX;
        float y1 = localY * cp;
        float z1 = localY * sp;
        // 2. Rotate by yaw around Y
        float x2 = x1 * cy + z1 * sy;
        float y2 = y1;
        float z2 = -x1 * sy + z1 * cy;
        // 3. Rotate by roll around Z
        float x3 = x2 * cr - y2 * sr;
        float y3 = x2 * sr + y2 * cr;
        float z3 = z2;

        limb.originX = this.body.originX + x3;
        limb.originY = this.body.originY + y3;
        limb.originZ = this.body.originZ + z3;
    }

    private void animF1Sweep(float t, float env) {
        float s = easeOutCubic(MathHelper.clamp(t * 1.45f, 0f, 1f));
        blendRightArm(MathHelper.lerp(s, -22f, -124f) * DEG, MathHelper.lerp(s, -34f, 40f) * DEG, MathHelper.lerp(s, 26f, -16f) * DEG, env);
        blendLeftArm(-20f * DEG, -14f * DEG, -24f * DEG, env * 0.8f);
        this.body.yaw += MathHelper.lerp(s, -15f, 17f) * DEG * env;
    }

    private void animF1TwinCrescent(float t, float env) {
        float s = easeOutCubic(MathHelper.clamp(t * 1.35f, 0f, 1f));
        blendRightArm(MathHelper.lerp(s, -118f, -44f) * DEG, MathHelper.lerp(s, 46f, -44f) * DEG, MathHelper.lerp(s, -18f, 38f) * DEG, env);
        blendLeftArm(-48f * DEG, 22f * DEG, -30f * DEG, env * 0.85f);
        this.body.yaw += MathHelper.lerp(s, 18f, -20f) * DEG * env;
    }

    private void animF1StarHalo(float t, float env) {
        float lift = MathHelper.sin(MathHelper.clamp(t * 1.15f, 0f, 1f) * (float) Math.PI * 0.5f);
        blendRightArm(-156f * DEG, 12f * DEG, 10f * DEG, env * lift);
        blendLeftArm(-112f * DEG, -26f * DEG, -18f * DEG, env * lift * 0.9f);
        this.body.pitch -= 6f * DEG * env * lift;
        this.head.pitch -= 9f * DEG * env * lift;
    }

    private void animF1StarVolley(float t, float env) {
        float strike = t < 0.35f ? 0f : easeOutCubic((t - 0.35f) / 0.65f);
        float rPitch = t < 0.35f
            ? MathHelper.lerp(t / 0.35f, -90f, -166f) * DEG
            : MathHelper.lerp(strike, -166f, -40f) * DEG;
        blendRightArm(rPitch, MathHelper.lerp(strike, 14f, -20f) * DEG, MathHelper.lerp(strike, -10f, 22f) * DEG, env);
        blendLeftArm(MathHelper.lerp(strike, -90f, -18f) * DEG, -10f * DEG, -34f * DEG, env);
        this.body.pitch += MathHelper.lerp(strike, -8f, 13f) * DEG * env;
    }

    private void animF1StarveilWaltz(float t, float env) {
        float spin = t * (float) Math.PI * 1.6f;
        blendRightArm((-92f + MathHelper.sin(spin) * 38f) * DEG, MathHelper.cos(spin) * 56f * DEG, 24f * DEG, env);
        blendLeftArm((-86f - MathHelper.sin(spin) * 24f) * DEG, -34f * DEG, -36f * DEG, env);
        this.body.yaw += MathHelper.cos(spin) * 28f * DEG * env;
    }

    /** In-place serene Form 2 ascent: unfurls arms outward like weightless wings while rising straight up. */
    private void animAstralAscension(float t, float env) {
        float open = easeOutCubic(MathHelper.clamp(t * 1.25f, 0f, 1f));
        blendRightArm(-24f * open * DEG, -18f * open * DEG, 52f * open * DEG, env);
        blendLeftArm(-24f * open * DEG,   18f * open * DEG, -52f * open * DEG, env);
        this.body.pitch -= 4f * DEG * open * env;
        this.head.pitch -= 10f * DEG * open * env;
    }

    /** Dedicated Form 2 Teleport Cast: looks straight at destination and gracefully raises right arm to project the beacon. */
    private void animF2TeleportCast(float t, float env) {
        float raise = easeOutCubic(MathHelper.clamp(t * 2.0f, 0f, 1f));
        float pulse = MathHelper.sin(t * (float) Math.PI * 2.0f) * 3.0f;
        blendRightArm((-96f + pulse) * raise * DEG, -8f * raise * DEG, 10f * raise * DEG, env);
        blendLeftArm(14f * raise * DEG, 10f * raise * DEG, -20f * raise * DEG, env);
        this.body.yaw -= 14f * DEG * raise * env;
    }

    /** 1A (星芒齐射): Effortless single-hand fan flick (right arm sweeps outward, left arm poised gracefully back). */
    private void animF2DaggerFan(float t, float env) {
        float s = easeOutCubic(MathHelper.clamp(t * 1.45f, 0f, 1f));
        blendRightArm(MathHelper.lerp(s, -68f, -82f) * DEG, MathHelper.lerp(s, 24f, -48f) * DEG, MathHelper.lerp(s, 6f, 34f) * DEG, env);
        blendLeftArm(16f * DEG, 12f * DEG, -24f * DEG, env * 0.85f);
        this.body.yaw += MathHelper.lerp(s, -14f, 18f) * DEG * env;
    }

    /** 2A (星轨交叉): Crisp asymmetric diagonal saber-slash (left arm flares wide for balance, right arm slices high-to-low). */
    private void animF2CrossSlash(float t, float env) {
        float s = easeOutCubic(MathHelper.clamp(t * 1.35f, 0f, 1f));
        blendRightArm(MathHelper.lerp(s, -138f, -26f) * DEG, MathHelper.lerp(s, -28f, 36f) * DEG, MathHelper.lerp(s, 30f, -12f) * DEG, env);
        blendLeftArm(-14f * DEG, -18f * DEG, -54f * DEG, env);
        this.body.yaw += MathHelper.lerp(s, -22f, 24f) * DEG * env;
        this.body.roll += MathHelper.sin(t * (float) Math.PI) * 5f * DEG * env;
    }

    /** 3A (奇点牵引 · Event Horizon): Extends right arm forward & gently beckons inward to pull enemies into the singularity. */
    private void animF2StarArray(float t, float env) {
        float reach = easeOutCubic(MathHelper.clamp(t * 1.6f, 0f, 1f));
        float pull = easeInOutSine(MathHelper.clamp((t - 0.30f) / 0.70f, 0f, 1f));
        blendRightArm(MathHelper.lerp(pull, -98f, -72f) * DEG * reach, MathHelper.lerp(pull, -14f, 16f) * DEG, MathHelper.lerp(pull, 20f, -6f) * DEG, env);
        blendLeftArm(18f * DEG * reach, 14f * DEG, -26f * DEG, env);
        this.body.yaw += MathHelper.lerp(pull, -14f, 10f) * DEG * env;
    }

    /** 4A (引力坍缩 · Gravitational Collapse): Gathers gravity with open arm -> sharp decisive inward crush/drop! */
    private void animF2StarfallPillar(float t, float env) {
        if (t < 0.44f) {
            float c = easeOutCubic(t / 0.44f);
            blendRightArm(MathHelper.lerp(c, -64f, -126f) * DEG, MathHelper.lerp(c, -6f, -38f) * DEG, MathHelper.lerp(c, 12f, 44f) * DEG, env);
            blendLeftArm(MathHelper.lerp(c, 12f, -40f) * DEG, 18f * c * DEG, -42f * c * DEG, env);
            this.body.yaw -= 18f * c * DEG * env;
            this.head.pitch -= 5f * c * DEG * env;
        } else {
            float crush = easeOutCubic((t - 0.44f) / 0.56f);
            blendRightArm(MathHelper.lerp(crush, -126f, -44f) * DEG, MathHelper.lerp(crush, -38f, 34f) * DEG, MathHelper.lerp(crush, 44f, -14f) * DEG, env);
            blendLeftArm(MathHelper.lerp(crush, -40f, -18f) * DEG, MathHelper.lerp(crush, 18f, -10f) * DEG, MathHelper.lerp(crush, -42f, -16f) * DEG, env);
            this.body.yaw += MathHelper.lerp(crush, -18f, 22f) * DEG * env;
            this.body.pitch += 6f * crush * DEG * env;
        }
    }

    /** Skill E (星河审判): Sweeping asymmetric waltz flourish — contrasting high/low wide arcs conducting the orbital barrage! */
    private void animF2AstralJudgment(float t, float env) {
        if (t < 0.42f) {
            float r = easeOutCubic(t / 0.42f);
            blendRightArm(MathHelper.lerp(r, -40f, -134f) * DEG, -24f * r * DEG, 46f * r * DEG, env);
            blendLeftArm(MathHelper.lerp(r, -10f, -34f) * DEG, 18f * r * DEG, -54f * r * DEG, env);
            this.body.yaw -= 24f * r * DEG * env;
            this.body.pitch -= 5f * r * DEG * env;
        } else {
            float s = easeOutCubic((t - 0.42f) / 0.58f);
            blendRightArm(MathHelper.lerp(s, -134f, -52f) * DEG, MathHelper.lerp(s, -24f, -46f) * DEG, MathHelper.lerp(s, 46f, 62f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s, -34f, -118f) * DEG, MathHelper.lerp(s, 18f, 34f) * DEG, MathHelper.lerp(s, -54f, -48f) * DEG, env);
            this.body.yaw += MathHelper.lerp(s, -24f, 26f) * DEG * env;
            this.body.pitch += MathHelper.lerp(s, -5f, 4f) * DEG * env;
        }
    }

    private void animCelestialBlink(float t, float env) {
        float peak = MathHelper.sin(t * (float) Math.PI);
        this.body.pitch += 20f * DEG * peak * env;
        blendRightArm(36f * DEG, -12f * DEG, 30f * DEG, env * peak);
        blendLeftArm(36f * DEG,   12f * DEG, -30f * DEG, env * peak);
    }

    private void blendRightArm(float pitch, float yaw, float roll, float alpha) {
        this.rightArm.pitch = MathHelper.lerp(alpha, this.rightArm.pitch, pitch);
        this.rightArm.yaw   = MathHelper.lerp(alpha, this.rightArm.yaw, yaw);
        this.rightArm.roll  = MathHelper.lerp(alpha, this.rightArm.roll, roll);
    }

    private void blendLeftArm(float pitch, float yaw, float roll, float alpha) {
        this.leftArm.pitch = MathHelper.lerp(alpha, this.leftArm.pitch, pitch);
        this.leftArm.yaw   = MathHelper.lerp(alpha, this.leftArm.yaw, yaw);
        this.leftArm.roll  = MathHelper.lerp(alpha, this.leftArm.roll, roll);
    }

    private static float envelope(float t, float fadeIn, float fadeOut) {
        float in = fadeIn <= 0f ? 1f : MathHelper.clamp(t / fadeIn, 0f, 1f);
        float out = fadeOut <= 0f ? 1f : MathHelper.clamp((1f - t) / fadeOut, 0f, 1f);
        return easeInOutSine(Math.min(in, out));
    }

    private static float easeOutCubic(float x) {
        float inv = 1f - MathHelper.clamp(x, 0f, 1f);
        return 1f - inv * inv * inv;
    }

    private static float easeInOutSine(float x) {
        float c = MathHelper.clamp(x, 0f, 1f);
        return -(MathHelper.cos((float) Math.PI * c) - 1f) * 0.5f;
    }
}
