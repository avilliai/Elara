package xyz.apollodorus.elara.client.render;

import net.minecraft.client.model.Dilation;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.math.MathHelper;
import xyz.apollodorus.elara.entity.ElaraEntity;

/**
 * Elara's slim humanoid model (Alex 3px arms + full second-layer hat/jacket/sleeves/pants):
 * <ul>
 *   <li><b>Form 1 (优雅法师 · Dawnstar Mage)</b>: calm, poised anime spellcaster choreography — graceful staff sweeps,
 *       delicate left-hand Zero-G levitation &amp; gravity-pull weaving, and decisive vertical staff-plant repulsion (ZERO goofy spinning!);</li>
 *   <li><b>Form 2 (暴力输出 · Astral Sovereign)</b>: sharp, dominant aerial combat poses — violent twin-beat cross-cuts,
 *       sky-slam meteor drops, orbital blade snaps, and the Form 2 exclusive wide-area Astral Waltz!</li>
 *   <li>Exact 3D rigid-body ZYX hip/shoulder welding ({@link #syncJointsToBody}) so limbs NEVER detach during aerial leans or combos!</li>
 * </ul>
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

            this.rightLeg.pitch = 0.05f + moveTilt * 0.6f + hover * 0.03f;
            this.rightLeg.roll  = 0.035f;
            this.leftLeg.pitch  = 0.19f + moveTilt * 0.6f - hover * 0.035f;
            this.leftLeg.roll   = -0.04f;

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

        boolean fullSpinActive = false;
        if (state.animId != ElaraEntity.ANIM_NONE && state.animDuration > 0.0f) {
            float t = MathHelper.clamp(state.animElapsedTicks / state.animDuration, 0.0f, 1.0f);
            if (t < 1.0f) {
                float env = envelope(t, 0.14f, 0.22f);
                switch (state.animId) {
                    // ---- Form 1: Elegant Celestial Mage (ZERO spinning!) ----
                    case ElaraEntity.ANIM_F1_1A -> animF1MageFlick(t, env);
                    case ElaraEntity.ANIM_F1_2A -> animF1MageCrescent(t, env);
                    case ElaraEntity.ANIM_F1_3A -> animF1ZeroGLift(t, env);
                    case ElaraEntity.ANIM_F1_4A -> animF1GravityPull(t, env);
                    case ElaraEntity.ANIM_F1_5A -> animF1StarfallInvoke(t, env);
                    case ElaraEntity.ANIM_F1_SKILL -> animF1StaffPlantRepulse(t, env);
                    case ElaraEntity.ANIM_F1_ZEROG -> animF1ZeroGLift(t, env);
                    case ElaraEntity.ANIM_F1_VORTEX -> animF1GravityPull(t, env);
                    case ElaraEntity.ANIM_F1_COUNTER_SLAM -> animF1RepulsePulse(t, env);
                    // ---- Form 2: Violent Astral Sovereign ----
                    case ElaraEntity.ANIM_ULT_AWAKEN -> animAstralAscension(t, env);
                    case ElaraEntity.ANIM_F2_1A -> animF2DaggerFan(t, env);
                    case ElaraEntity.ANIM_F2_2A -> animF2CrossSlash(t, env);
                    case ElaraEntity.ANIM_F2_3A -> animF2StarArray(t, env);
                    case ElaraEntity.ANIM_F2_4A -> animF2StarfallPillar(t, env);
                    case ElaraEntity.ANIM_F2_5A -> animF2OrbitalChakram(t, env);
                    case ElaraEntity.ANIM_F2_6A -> animF2MeteorSlam(t, env);
                    case ElaraEntity.ANIM_F2_METEOR_RAIN -> animF2MeteorRain(t, env);
                    case ElaraEntity.ANIM_F2_WALTZ -> { animF2ExclusiveWaltz(t, env); fullSpinActive = true; }
                    case ElaraEntity.ANIM_F2_SKILL -> animF2AstralJudgment(t, env);
                    case ElaraEntity.ANIM_DODGE_DASH -> animCelestialBlink(t, env);
                    case ElaraEntity.ANIM_F2_COUNTER -> animF2FlankCounter(t, env);
                    case ElaraEntity.ANIM_F2_TELEPORT_CAST -> animF2TeleportCast(t, env);
                    default -> {}
                }
            }
        }

        if (!state.isInSneakingPose) {
            syncJointsToBody(state, fullSpinActive);
        }
    }

    private void syncJointsToBody(ElaraRenderState state, boolean fullSpinActive) {
        this.body.pitch = MathHelper.clamp(this.body.pitch, -16f * DEG, 22f * DEG);

        attachLimbToBody(this.rightLeg, -1.9f, 12.0f);
        attachLimbToBody(this.leftLeg,   1.9f, 12.0f);
        attachLimbToBody(this.rightArm, -5.0f,  2.0f);
        attachLimbToBody(this.leftArm,   5.0f,  2.0f);

        if (fullSpinActive) {
            this.rightArm.yaw += this.body.yaw;
            this.leftArm.yaw  += this.body.yaw;
            this.rightLeg.yaw  = this.body.yaw;
            this.leftLeg.yaw   = this.body.yaw;
            this.head.yaw     += this.body.yaw * 0.85f;
        } else if (state.formTwo || Math.abs(this.body.pitch) > 0.04f || Math.abs(this.body.yaw) > 0.08f) {
            float follow = this.body.pitch * 0.45f;
            this.rightLeg.pitch += follow;
            this.leftLeg.pitch  += follow;
            this.rightLeg.yaw = this.body.yaw * 0.55f;
            this.leftLeg.yaw  = this.body.yaw * 0.55f;
        }
    }

    private void attachLimbToBody(ModelPart limb, float localX, float localY) {
        float cp = MathHelper.cos(this.body.pitch);
        float sp = MathHelper.sin(this.body.pitch);
        float cy = MathHelper.cos(this.body.yaw);
        float sy = MathHelper.sin(this.body.yaw);
        float cr = MathHelper.cos(this.body.roll);
        float sr = MathHelper.sin(this.body.roll);

        float x1 = localX;
        float y1 = localY * cp;
        float z1 = localY * sp;

        float x2 = x1 * cy + z1 * sy;
        float y2 = y1;
        float z2 = -x1 * sy + z1 * cy;

        float x3 = x2 * cr - y2 * sr;
        float y3 = x2 * sr + y2 * cr;
        float z3 = z2;

        limb.originX = this.body.originX + x3;
        limb.originY = this.body.originY + y3;
        limb.originZ = this.body.originZ + z3;
    }

    // ==================== FORM 1: ELEGANT CELESTIAL MAGE (优雅法师 · 零转圈) ====================

    /** 1A (星屑轻点): Poised diagonal staff flick releasing twin swift Starlight Bolts. */
    private void animF1MageFlick(float t, float env) {
        if (t < 0.26f) {
            float a = easeOutCubic(t / 0.26f);
            blendRightArm(MathHelper.lerp(a, -36f, -112f) * DEG, MathHelper.lerp(a, -8f, -34f) * DEG, MathHelper.lerp(a, 10f, 26f) * DEG, env);
            blendLeftArm(-22f * a * DEG, 12f * a * DEG, -18f * a * DEG, env * 0.85f);
            this.body.yaw -= 14f * a * DEG * env;
        } else {
            float s = easeOutCubic(MathHelper.clamp((t - 0.26f) / 0.62f, 0f, 1f));
            blendRightArm(MathHelper.lerp(s, -112f, -64f) * DEG, MathHelper.lerp(s, -34f, 30f) * DEG, MathHelper.lerp(s, 26f, -10f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s, -22f, -14f) * DEG, 10f * DEG, -24f * DEG, env * 0.85f);
            this.body.yaw += MathHelper.lerp(s, -14f, 16f) * DEG * env;
        }
    }

    /** 2A (双星弧光): Graceful reverse low-to-high staff arc launching twin crossing ribbons. */
    private void animF1MageCrescent(float t, float env) {
        if (t < 0.25f) {
            float a = easeOutCubic(t / 0.25f);
            blendRightArm(MathHelper.lerp(a, -50f, -34f) * DEG, MathHelper.lerp(a, 24f, 40f) * DEG, -14f * a * DEG, env);
            blendLeftArm(-42f * a * DEG, 18f * a * DEG, -22f * a * DEG, env * 0.85f);
            this.body.yaw += 16f * a * DEG * env;
        } else {
            float s = easeOutCubic(MathHelper.clamp((t - 0.25f) / 0.62f, 0f, 1f));
            blendRightArm(MathHelper.lerp(s, -34f, -128f) * DEG, MathHelper.lerp(s, 40f, -32f) * DEG, MathHelper.lerp(s, -14f, 28f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s, -42f, -68f) * DEG, MathHelper.lerp(s, 18f, -12f) * DEG, -30f * DEG, env * 0.85f);
            this.body.yaw += MathHelper.lerp(s, 16f, -18f) * DEG * env;
            this.body.roll -= 4f * MathHelper.sin(s * (float) Math.PI) * DEG * env;
        }
    }

    /** 3A / Skill (失重星锚 · 星缚失重): Calm mage stance — staff poised right, left palm gracefully lifts target skyward! */
    private void animF1ZeroGLift(float t, float env) {
        if (t < 0.55f) {
            float lift = easeOutCubic(t / 0.55f);
            // Right hand holds Starbell Staff gracefully angled out-forward
            blendRightArm(MathHelper.lerp(lift, -48f, -76f) * DEG, -16f * lift * DEG, 22f * lift * DEG, env);
            // Left hand rises delicately palm-up to suspend target in Zero-Gravity!
            blendLeftArm(MathHelper.lerp(lift, -30f, -148f) * DEG, 14f * lift * DEG, -18f * lift * DEG, env);
            this.body.yaw += 14f * lift * DEG * env;
            this.body.pitch -= 4f * lift * DEG * env;
            this.head.pitch -= 8f * lift * DEG * env;
        } else {
            // Crisp downward flick releasing the gravity lock into a starlight slam!
            float snap = easeOutCubic((t - 0.55f) / 0.45f);
            blendRightArm(MathHelper.lerp(snap, -76f, -54f) * DEG, MathHelper.lerp(snap, -16f, 12f) * DEG, 14f * DEG, env);
            blendLeftArm(MathHelper.lerp(snap, -148f, -52f) * DEG, MathHelper.lerp(snap, 14f, -10f) * DEG, -26f * DEG, env);
            this.body.yaw += MathHelper.lerp(snap, 14f, -12f) * DEG * env;
            this.body.pitch += MathHelper.lerp(snap, -4f, 6f) * DEG * env;
        }
    }

    /** 4A / Skill (聚星牵引 · 星潮聚引): Smooth mage spell-weaving — extends hand out then pulls smoothly inward to gather mobs! */
    private void animF1GravityPull(float t, float env) {
        if (t < 0.42f) {
            float reach = easeOutCubic(t / 0.42f);
            // Staff sweeps calmly outward while left hand reaches toward the target area
            blendRightArm(MathHelper.lerp(reach, -52f, -94f) * DEG, MathHelper.lerp(reach, 12f, -34f) * DEG, 24f * reach * DEG, env);
            blendLeftArm(MathHelper.lerp(reach, -24f, -92f) * DEG, -12f * reach * DEG, -22f * reach * DEG, env);
            this.body.yaw -= 14f * reach * DEG * env;
        } else {
            // Smooth telekinetic pull inward toward chest
            float pull = easeInOutSine((t - 0.42f) / 0.58f);
            blendRightArm(MathHelper.lerp(pull, -94f, -72f) * DEG, MathHelper.lerp(pull, -34f, 24f) * DEG, MathHelper.lerp(pull, 24f, 8f) * DEG, env);
            blendLeftArm(MathHelper.lerp(pull, -92f, -66f) * DEG, MathHelper.lerp(pull, -12f, 34f) * DEG, MathHelper.lerp(pull, -22f, -8f) * DEG, env);
            this.body.yaw += MathHelper.lerp(pull, -14f, 12f) * DEG * env;
            this.body.pitch -= 4f * pull * DEG * env;
        }
    }

    /** 5A (终结·坠星齐奏): High serene skyward staff invocation -> graceful conducting downward stroke calling 3 meteors! */
    private void animF1StarfallInvoke(float t, float env) {
        if (t < 0.38f) {
            float rise = easeOutCubic(t / 0.38f);
            blendRightArm(MathHelper.lerp(rise, -64f, -164f) * DEG, -10f * rise * DEG, 12f * rise * DEG, env);
            blendLeftArm(MathHelper.lerp(rise, -20f, -88f) * DEG, 16f * rise * DEG, -24f * rise * DEG, env);
            this.body.pitch -= 7f * rise * DEG * env;
            this.head.pitch -= 10f * rise * DEG * env;
        } else {
            float drop = easeOutCubic((t - 0.38f) / 0.62f);
            blendRightArm(MathHelper.lerp(drop, -164f, -52f) * DEG, MathHelper.lerp(drop, -10f, 18f) * DEG, MathHelper.lerp(drop, 12f, 18f) * DEG, env);
            blendLeftArm(MathHelper.lerp(drop, -88f, -24f) * DEG, 10f * DEG, -36f * DEG, env);
            this.body.pitch += MathHelper.lerp(drop, -7f, 8f) * DEG * env;
            blendLegs(-12f * drop * DEG, 14f * drop * DEG, env * 0.55f);
        }
    }

    /** Skill (星纱斥力 · Starveil Repulse): Pure elegant anime mage vertical staff-plant shockwave — ZERO spinning! */
    private void animF1StaffPlantRepulse(float t, float env) {
        if (t < 0.34f) {
            // Gracefully raises staff vertically beside her right shoulder
            float lift = easeOutCubic(t / 0.34f);
            blendRightArm(MathHelper.lerp(lift, -54f, -156f) * DEG, -8f * lift * DEG, 10f * lift * DEG, env);
            blendLeftArm(MathHelper.lerp(lift, -18f, -62f) * DEG, 22f * lift * DEG, -18f * lift * DEG, env);
            this.body.pitch -= 6f * lift * DEG * env;
            this.head.pitch -= 6f * lift * DEG * env;
        } else if (t < 0.62f) {
            // Decisive crisp vertical staff-plant into the earth expanding the Ice-Blue repulsion rings!
            float plant = easeOutBack((t - 0.34f) / 0.28f);
            blendRightArm(MathHelper.lerp(plant, -156f, -50f) * DEG, 6f * plant * DEG, 6f * DEG, env);
            blendLeftArm(MathHelper.lerp(plant, -62f, -34f) * DEG, MathHelper.lerp(plant, 22f, -16f) * DEG, MathHelper.lerp(plant, -18f, -50f) * DEG, env);
            this.body.pitch += MathHelper.lerp(plant, -6f, 9f) * DEG * env;
            blendLegs(-14f * plant * DEG, 16f * plant * DEG, env * 0.6f);
        } else {
            // Calm poised mage recovery holding staff upright
            float hold = easeOutCubic((t - 0.62f) / 0.38f);
            blendRightArm(MathHelper.lerp(hold, -50f, -66f) * DEG, 4f * DEG, 10f * DEG, env);
            blendLeftArm(MathHelper.lerp(hold, -34f, -20f) * DEG, -8f * DEG, MathHelper.lerp(hold, -50f, -26f) * DEG, env);
            this.body.pitch += MathHelper.lerp(hold, 9f, 0f) * DEG * env;
        }
    }

    /** Reflexive Creeper-Interrupt Repulse: crisp calm twin-hand arcane force push! */
    private void animF1RepulsePulse(float t, float env) {
        float snap = easeOutCubic(MathHelper.clamp(t * 2.2f, 0f, 1f));
        blendRightArm(MathHelper.lerp(snap, -45f, -94f) * DEG, MathHelper.lerp(snap, 16f, -24f) * DEG, MathHelper.lerp(snap, 10f, 34f) * DEG, env);
        blendLeftArm(MathHelper.lerp(snap, -45f, -94f) * DEG, MathHelper.lerp(snap, -16f, 24f) * DEG, MathHelper.lerp(snap, -10f, -34f) * DEG, env);
        this.body.pitch += 7f * snap * DEG * env;
    }

    // ==================== FORM 2: VIOLENT ASTRAL SOVEREIGN (二形态暴力输出) ====================

    /** In-place serene Form 2 ascent: unfurls arms outward like weightless wings while rising straight up. */
    private void animAstralAscension(float t, float env) {
        float open = easeOutCubic(MathHelper.clamp(t * 1.25f, 0f, 1f));
        blendRightArm(-24f * open * DEG, -18f * open * DEG, 56f * open * DEG, env);
        blendLeftArm(-24f * open * DEG,   18f * open * DEG, -56f * open * DEG, env);
        this.body.pitch -= 5f * DEG * open * env;
        this.head.pitch -= 12f * DEG * open * env;
        blendLegs(8f * open * DEG, 26f * open * DEG, env * 0.8f);
    }

    /** Dedicated Form 2 Teleport Cast: looks straight at destination and gracefully raises right arm to project the beacon. */
    private void animF2TeleportCast(float t, float env) {
        float raise = easeOutCubic(MathHelper.clamp(t * 2.0f, 0f, 1f));
        float pulse = MathHelper.sin(t * (float) Math.PI * 2.0f) * 3.0f;
        blendRightArm((-96f + pulse) * raise * DEG, -8f * raise * DEG, 10f * raise * DEG, env);
        blendLeftArm(14f * raise * DEG, 10f * raise * DEG, -24f * raise * DEG, env);
        this.body.yaw -= 14f * DEG * raise * env;
    }

    /** 1A (星芒齐射): Sharp single-hand conductor flick firing 4 Astral Daggers. */
    private void animF2DaggerFan(float t, float env) {
        float s = easeOutCubic(MathHelper.clamp(t * 1.5f, 0f, 1f));
        blendRightArm(MathHelper.lerp(s, -62f, -86f) * DEG, MathHelper.lerp(s, 30f, -54f) * DEG, MathHelper.lerp(s, 6f, 40f) * DEG, env);
        blendLeftArm(18f * DEG, 12f * DEG, -28f * DEG, env * 0.85f);
        this.body.yaw += MathHelper.lerp(s, -18f, 24f) * DEG * env;
    }

    /** 2A (星轨交叉斩): Violent rapid 2-beat X-slash (high-right -> low-left + crisp left counter-slice!). */
    private void animF2CrossSlash(float t, float env) {
        if (t < 0.44f) {
            float s1 = easeOutBack(MathHelper.clamp(t / 0.44f, 0f, 1f));
            blendRightArm(MathHelper.lerp(s1, -144f, -22f) * DEG, MathHelper.lerp(s1, -34f, 48f) * DEG, MathHelper.lerp(s1, 36f, -14f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s1, -12f, -128f) * DEG, MathHelper.lerp(s1, -12f, 28f) * DEG, -48f * DEG, env);
            this.body.yaw += MathHelper.lerp(s1, -28f, 28f) * DEG * env;
            this.body.roll += 7f * MathHelper.sin(MathHelper.clamp(t / 0.44f, 0f, 1f) * (float) Math.PI) * DEG * env;
        } else {
            float s2 = easeOutBack(MathHelper.clamp((t - 0.44f) / 0.56f, 0f, 1f));
            blendRightArm(MathHelper.lerp(s2, -22f, -52f) * DEG, MathHelper.lerp(s2, 48f, -24f) * DEG, 46f * s2 * DEG, env);
            blendLeftArm(MathHelper.lerp(s2, -128f, -20f) * DEG, MathHelper.lerp(s2, 28f, -48f) * DEG, MathHelper.lerp(s2, -48f, 14f) * DEG, env);
            this.body.yaw += MathHelper.lerp(s2, 28f, -26f) * DEG * env;
            this.body.roll -= 7f * MathHelper.sin(MathHelper.clamp((t - 0.44f) / 0.56f, 0f, 1f) * (float) Math.PI) * DEG * env;
        }
    }

    /** 3A (三连星矛): Poised commander aiming stance with crisp 3-beat recoil pulses! */
    private void animF2StarArray(float t, float env) {
        float aim = easeOutCubic(MathHelper.clamp(t * 2.4f, 0f, 1f));
        float pulse = MathHelper.sin(t * (float) Math.PI * 6.0f) * 5.0f;
        blendRightArm((-92f + pulse) * DEG * aim, -6f * DEG * aim, 12f * DEG * aim, env);
        blendLeftArm((-32f - pulse * 0.4f) * DEG * aim, 16f * DEG * aim, -38f * DEG * aim, env);
        this.body.yaw -= 18f * DEG * aim * env;
    }

    /** 4A (苍穹星枪): High sky-lock point -> decisive diagonal downward railgun lance! */
    private void animF2StarfallPillar(float t, float env) {
        if (t < 0.36f) {
            float c = easeOutCubic(t / 0.36f);
            blendRightArm(MathHelper.lerp(c, -68f, -152f) * DEG, -14f * c * DEG, 22f * c * DEG, env);
            blendLeftArm(18f * c * DEG, 12f * c * DEG, -34f * c * DEG, env);
            this.body.yaw -= 18f * c * DEG * env;
            this.head.pitch -= 8f * c * DEG * env;
        } else {
            float fire = easeOutBack(MathHelper.clamp((t - 0.36f) / 0.56f, 0f, 1f));
            blendRightArm(MathHelper.lerp(fire, -152f, -40f) * DEG, MathHelper.lerp(fire, -14f, 24f) * DEG, MathHelper.lerp(fire, 22f, -6f) * DEG, env);
            blendLeftArm(MathHelper.lerp(fire, 18f, -26f) * DEG, -10f * fire * DEG, -48f * fire * DEG, env);
            this.body.yaw += MathHelper.lerp(fire, -18f, 24f) * DEG * env;
            this.body.pitch += 6f * fire * DEG * env;
        }
    }

    /** 5A (星环陨刃): Wide horizontal blade fling -> sharp violent inward snap! */
    private void animF2OrbitalChakram(float t, float env) {
        if (t < 0.48f) {
            float fling = easeOutCubic(t / 0.48f);
            blendRightArm(MathHelper.lerp(fling, -78f, -86f) * DEG, MathHelper.lerp(fling, 30f, -60f) * DEG, MathHelper.lerp(fling, 8f, 64f) * DEG, env);
            blendLeftArm(MathHelper.lerp(fling, -78f, -86f) * DEG, MathHelper.lerp(fling, -30f, 60f) * DEG, MathHelper.lerp(fling, -8f, -64f) * DEG, env);
            this.body.pitch -= 6f * fling * DEG * env;
            blendLegs(14f * fling * DEG, 34f * fling * DEG, env * 0.75f);
        } else {
            float snap = easeOutBack(MathHelper.clamp((t - 0.48f) / 0.42f, 0f, 1f));
            blendRightArm(MathHelper.lerp(snap, -86f, -66f) * DEG, MathHelper.lerp(snap, -60f, 28f) * DEG, MathHelper.lerp(snap, 64f, 6f) * DEG, env);
            blendLeftArm(MathHelper.lerp(snap, -86f, -66f) * DEG, MathHelper.lerp(snap, 60f, -28f) * DEG, MathHelper.lerp(snap, -64f, -6f) * DEG, env);
            this.body.pitch += MathHelper.lerp(snap, -6f, 9f) * DEG * env;
        }
    }

    /** 6A (终结·陨晶坠爆): High twin-arm sky-grasp -> violent downward slam smashing Astral Meteor Blocks into the earth! */
    private void animF2MeteorSlam(float t, float env) {
        if (t < 0.34f) {
            float rise = easeOutCubic(t / 0.34f);
            blendRightArm(MathHelper.lerp(rise, -34f, -166f) * DEG, -18f * rise * DEG, 38f * rise * DEG, env);
            blendLeftArm(MathHelper.lerp(rise, -28f, -158f) * DEG, 18f * rise * DEG, -42f * rise * DEG, env);
            this.body.pitch -= 11f * rise * DEG * env;
            this.head.pitch -= 12f * rise * DEG * env;
            blendLegs(14f * rise * DEG, 38f * rise * DEG, env * 0.85f);
        } else if (t < 0.62f) {
            float smash = easeOutBack(MathHelper.clamp((t - 0.34f) / 0.28f, 0f, 1f));
            blendRightArm(MathHelper.lerp(smash, -166f, -26f) * DEG, MathHelper.lerp(smash, -18f, 20f) * DEG, MathHelper.lerp(smash, 38f, 24f) * DEG, env);
            blendLeftArm(MathHelper.lerp(smash, -158f, -26f) * DEG, MathHelper.lerp(smash, 18f, -20f) * DEG, MathHelper.lerp(smash, -42f, -24f) * DEG, env);
            this.body.pitch += MathHelper.lerp(smash, -11f, 14f) * DEG * env;
            blendLegs(MathHelper.lerp(smash, 14f, -8f) * DEG, MathHelper.lerp(smash, 38f, 16f) * DEG, env * 0.8f);
        } else {
            float hold = easeOutCubic((t - 0.62f) / 0.38f);
            blendRightArm(MathHelper.lerp(hold, -26f, -52f) * DEG, -22f * hold * DEG, MathHelper.lerp(hold, 24f, 56f) * DEG, env);
            blendLeftArm(MathHelper.lerp(hold, -26f, -48f) * DEG, 22f * hold * DEG, MathHelper.lerp(hold, -24f, -56f) * DEG, env);
            this.body.pitch += MathHelper.lerp(hold, 14f, -2f) * DEG * env;
        }
    }

    /** Form 2 Skill (天陨星落 · Meteor Bombardment): Alternating fierce sky-pulls dragging 5 meteor cubes straight down! */
    private void animF2MeteorRain(float t, float env) {
        float beat = MathHelper.sin(t * (float) Math.PI * 5.0f);
        blendRightArm((-96f + beat * 54f) * DEG, (-16f + beat * 14f) * DEG, (34f - beat * 12f) * DEG, env);
        blendLeftArm((-96f - beat * 54f) * DEG, (16f + beat * 14f) * DEG, (-34f - beat * 12f) * DEG, env);
        this.body.yaw += beat * 18f * DEG * env;
        this.body.pitch -= 4f * DEG * env;
        blendLegs(10f * DEG, 32f * DEG, env * 0.75f);
    }

    /** Form 2 EXCLUSIVE Wide-Area Skill (星穹华尔兹): High-speed airborne 360° Sovereign Waltz tearing a huge 8.5-block starlight storm! */
    private void animF2ExclusiveWaltz(float t, float env) {
        float spin = easeInOutSine(MathHelper.clamp(t / 0.84f, 0f, 1f)) * (float) (Math.PI * 2.0);
        this.body.yaw += spin;
        float sweep = MathHelper.sin(t * (float) Math.PI * 2.0f);
        blendRightArm((-78f + sweep * 24f) * DEG, -26f * DEG, (64f + sweep * 10f) * DEG, env);
        blendLeftArm((-74f - sweep * 22f) * DEG, 26f * DEG, (-64f - sweep * 10f) * DEG, env);
        this.body.pitch -= 6f * MathHelper.sin(t * (float) Math.PI) * DEG * env;
        blendLegs(10f * DEG, 36f * DEG, env * 0.85f);
    }

    /** Form 2 Ultimate (奥义·星河审判): Commanding sky-raise -> wide asymmetric sovereign sweep directing the orbital spear storm! */
    private void animF2AstralJudgment(float t, float env) {
        if (t < 0.40f) {
            float r = easeOutCubic(t / 0.40f);
            blendRightArm(MathHelper.lerp(r, -40f, -154f) * DEG, -24f * r * DEG, 48f * r * DEG, env);
            blendLeftArm(MathHelper.lerp(r, -16f, -44f) * DEG, 18f * r * DEG, -58f * r * DEG, env);
            this.body.yaw -= 24f * r * DEG * env;
            this.body.pitch -= 8f * r * DEG * env;
            this.head.pitch -= 10f * r * DEG * env;
            blendLegs(10f * r * DEG, 34f * r * DEG, env * 0.8f);
        } else {
            float s = easeOutBack(MathHelper.clamp((t - 0.40f) / 0.56f, 0f, 1f));
            blendRightArm(MathHelper.lerp(s, -154f, -44f) * DEG, -38f * s * DEG, MathHelper.lerp(s, 48f, 68f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s, -44f, -128f) * DEG, 32f * s * DEG, -54f * DEG, env);
            this.body.yaw += MathHelper.lerp(s, -24f, 28f) * DEG * env;
            this.body.pitch += MathHelper.lerp(s, -8f, 8f) * DEG * env;
        }
    }

    /** Form 1 Dodge: nimble low-profile sidestep lean. */
    private void animCelestialBlink(float t, float env) {
        float peak = MathHelper.sin(t * (float) Math.PI);
        this.body.pitch += 16f * DEG * peak * env;
        blendRightArm(32f * DEG, -12f * DEG, 28f * DEG, env * peak);
        blendLeftArm(32f * DEG,   12f * DEG, -28f * DEG, env * peak);
    }

    /** Form 2 Flank Counter (星影瞬闪反击): Fast lethal diagonal counter-slash (crisp, zero goofy spin!). */
    private void animF2FlankCounter(float t, float env) {
        float s = easeOutBack(MathHelper.clamp(t / 0.72f, 0f, 1f));
        blendRightArm(MathHelper.lerp(s, -142f, -24f) * DEG, MathHelper.lerp(s, -36f, 52f) * DEG, MathHelper.lerp(s, 36f, -16f) * DEG, env);
        blendLeftArm(-24f * DEG, 22f * DEG, -54f * DEG, env);
        this.body.yaw += MathHelper.lerp(s, -28f, 32f) * DEG * env;
        this.body.pitch += 9f * MathHelper.sin(MathHelper.clamp(t, 0f, 1f) * (float) Math.PI) * DEG * env;
        blendLegs(8f * DEG, 34f * DEG, env * 0.8f);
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

    private void blendLegs(float rightPitch, float leftPitch, float alpha) {
        this.rightLeg.pitch = MathHelper.lerp(alpha, this.rightLeg.pitch, rightPitch);
        this.leftLeg.pitch  = MathHelper.lerp(alpha, this.leftLeg.pitch, leftPitch);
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

    private static float easeOutBack(float x) {
        float c = MathHelper.clamp(x, 0f, 1f) - 1f;
        float s = 1.25f;
        return 1f + (s + 1f) * c * c * c + s * c * c;
    }

    private static float easeInOutSine(float x) {
        float c = MathHelper.clamp(x, 0f, 1f);
        return -(MathHelper.cos((float) Math.PI * c) - 1f) * 0.5f;
    }
}
