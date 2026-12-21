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
 * upgraded with <b>Epic Fight-inspired Boss-Spec skeletal choreography</b>:
 * <ul>
 *   <li>3-phase keyframe curves: Anticipation (前摇蓄力) -> High-Velocity Snap (爆发挥击) -> Expressive Follow-Through (收势残心);</li>
 *   <li>Full-body kinetic coupling: torso twist/lean, dynamic leg lunges, airborne knee poise, and smooth 360°/720° pirouette spins;</li>
 *   <li>Exact 3D rigid-body ZYX hip/shoulder welding ({@link #syncJointsToBody}) so dramatic combat poses &amp; aerial spins NEVER detach joints!</li>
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

        boolean fullSpinActive = false;
        if (state.animId != ElaraEntity.ANIM_NONE && state.animDuration > 0.0f) {
            float t = MathHelper.clamp(state.animElapsedTicks / state.animDuration, 0.0f, 1.0f);
            if (t < 1.0f) {
                float env = envelope(t, 0.14f, 0.22f);
                switch (state.animId) {
                    case ElaraEntity.ANIM_F1_1A -> animF1Sweep(t, env);
                    case ElaraEntity.ANIM_F1_2A -> animF1TwinCrescent(t, env);
                    case ElaraEntity.ANIM_F1_3A -> { animF1SakuraWaltz(t, env); fullSpinActive = true; }
                    case ElaraEntity.ANIM_F1_4A -> animF1StarVolley(t, env);
                    case ElaraEntity.ANIM_F1_5A -> animF1BlossomFinisher(t, env);
                    case ElaraEntity.ANIM_F1_SKILL -> { animF1StarveilWaltz(t, env); fullSpinActive = true; }
                    case ElaraEntity.ANIM_F1_COUNTER_SLAM -> animF1CounterSlam(t, env);
                    case ElaraEntity.ANIM_ULT_AWAKEN -> animAstralAscension(t, env);
                    case ElaraEntity.ANIM_F2_1A -> animF2DaggerFan(t, env);
                    case ElaraEntity.ANIM_F2_2A -> animF2CrossSlash(t, env);
                    case ElaraEntity.ANIM_F2_3A -> animF2StarArray(t, env);
                    case ElaraEntity.ANIM_F2_4A -> animF2StarfallPillar(t, env);
                    case ElaraEntity.ANIM_F2_5A -> animF2OrbitalChakram(t, env);
                    case ElaraEntity.ANIM_F2_6A -> animF2NightSakuraCataclysm(t, env);
                    case ElaraEntity.ANIM_F2_SKILL -> { animF2AstralJudgment(t, env); fullSpinActive = true; }
                    case ElaraEntity.ANIM_DODGE_DASH -> animCelestialBlink(t, env);
                    case ElaraEntity.ANIM_F2_COUNTER -> { animF2SakuraCounter(t, env); fullSpinActive = true; }
                    case ElaraEntity.ANIM_F2_TELEPORT_CAST -> animF2TeleportCast(t, env);
                    default -> {}
                }
            }
        }

        // Always weld hip & shoulder pivots to the rotated torso so leaning/lunging/spinning NEVER detaches limbs!
        if (!state.isInSneakingPose) {
            syncJointsToBody(state, fullSpinActive);
        }
    }

    /**
     * Exact 3D rigid-body kinematics matching {@link ModelPart#rotate} (ZYX intrinsic: pitch X -> yaw Y -> roll Z).
     * When {@code fullSpinActive} is true (360°/720° pirouettes), arms and legs inherit full torso yaw cleanly so
     * Elara twirls like an anime ribbon dancer with zero joint dislocation!
     */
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
            this.rightLeg.yaw = this.body.yaw * 0.65f;
            this.leftLeg.yaw  = this.body.yaw * 0.65f;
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

    // ==================== FORM 1 (晨星樱舞) EPIC-FIGHT CHOREOGRAPHY ====================

    /** 1A (樱星横挥): Crisp coil anticipation -> whip diagonal staff slash + forward lunge! */
    private void animF1Sweep(float t, float env) {
        if (t < 0.26f) {
            float a = easeOutCubic(t / 0.26f);
            blendRightArm(MathHelper.lerp(a, -24f, -126f) * DEG, MathHelper.lerp(a, -10f, -54f) * DEG, MathHelper.lerp(a, 14f, 44f) * DEG, env);
            blendLeftArm(-24f * a * DEG, 16f * a * DEG, -26f * a * DEG, env);
            this.body.yaw -= 26f * a * DEG * env;
            blendLegs(-14f * a * DEG, 18f * a * DEG, env * 0.7f);
        } else {
            float s = easeOutBack(MathHelper.clamp((t - 0.26f) / 0.56f, 0f, 1f));
            blendRightArm(MathHelper.lerp(s, -126f, -32f) * DEG, MathHelper.lerp(s, -54f, 48f) * DEG, MathHelper.lerp(s, 44f, -20f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s, -24f, 22f) * DEG, -18f * s * DEG, -38f * DEG, env);
            this.body.yaw += MathHelper.lerp(s, -26f, 34f) * DEG * env;
            this.body.pitch += 8f * MathHelper.sin(s * (float) Math.PI) * DEG * env;
            blendLegs(MathHelper.lerp(s, -14f, 26f) * DEG, MathHelper.lerp(s, 18f, -24f) * DEG, env * 0.75f);
        }
    }

    /** 2A (双月樱弧): Reverse low-to-high rising slash with balanced opposite-leg step! */
    private void animF1TwinCrescent(float t, float env) {
        if (t < 0.24f) {
            float a = easeOutCubic(t / 0.24f);
            blendRightArm(MathHelper.lerp(a, -36f, -18f) * DEG, MathHelper.lerp(a, 42f, 56f) * DEG, -24f * a * DEG, env);
            blendLeftArm(-56f * a * DEG, 26f * a * DEG, -32f * a * DEG, env);
            this.body.yaw += 28f * a * DEG * env;
        } else {
            float s = easeOutCubic(MathHelper.clamp((t - 0.24f) / 0.62f, 0f, 1f));
            blendRightArm(MathHelper.lerp(s, -18f, -142f) * DEG, MathHelper.lerp(s, 56f, -46f) * DEG, MathHelper.lerp(s, -24f, 42f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s, -56f, -94f) * DEG, MathHelper.lerp(s, 26f, -22f) * DEG, -44f * DEG, env);
            this.body.yaw += MathHelper.lerp(s, 28f, -32f) * DEG * env;
            this.body.roll -= 7f * MathHelper.sin(s * (float) Math.PI) * DEG * env;
            blendLegs(MathHelper.lerp(s, 22f, -24f) * DEG, MathHelper.lerp(s, -20f, 28f) * DEG, env * 0.75f);
        }
    }

    /** 3A (落樱华尔兹): Full 360° graceful ballet pirouette spin with outstretched blossom arms! */
    private void animF1SakuraWaltz(float t, float env) {
        float spin = easeInOutSine(MathHelper.clamp(t / 0.85f, 0f, 1f)) * (float) (Math.PI * 2.0);
        this.body.yaw += spin;
        this.body.pitch -= 5f * MathHelper.sin(t * (float) Math.PI) * DEG * env;
        blendRightArm(-78f * DEG, -14f * DEG, 56f * DEG, env);
        blendLeftArm(-72f * DEG, 14f * DEG, -56f * DEG, env);
        // Cute dainty ballet leg poise during spin
        blendLegs(10f * DEG, 34f * DEG, env * 0.8f);
    }

    /** 4A (流星追影): Deep crouched anticipation -> soaring upward staff summon! */
    private void animF1StarVolley(float t, float env) {
        if (t < 0.34f) {
            float c = easeOutCubic(t / 0.34f);
            blendRightArm(MathHelper.lerp(c, -60f, -168f) * DEG, 12f * c * DEG, 14f * c * DEG, env);
            blendLeftArm(MathHelper.lerp(c, -20f, -110f) * DEG, -18f * c * DEG, -26f * c * DEG, env);
            this.body.pitch -= 9f * c * DEG * env;
            this.head.pitch -= 12f * c * DEG * env;
            blendLegs(-22f * c * DEG, 26f * c * DEG, env * 0.7f);
        } else {
            float strike = easeOutCubic((t - 0.34f) / 0.66f);
            blendRightArm(MathHelper.lerp(strike, -168f, -34f) * DEG, MathHelper.lerp(strike, 12f, -24f) * DEG, MathHelper.lerp(strike, 14f, 28f) * DEG, env);
            blendLeftArm(MathHelper.lerp(strike, -110f, 18f) * DEG, -12f * DEG, -42f * DEG, env);
            this.body.pitch += MathHelper.lerp(strike, -9f, 14f) * DEG * env;
            blendLegs(MathHelper.lerp(strike, -22f, 28f) * DEG, MathHelper.lerp(strike, 26f, -18f) * DEG, env * 0.75f);
        }
    }

    /** 5A (终结·星樱花绽): High two-hand staff poise -> crisp vertical staff slam blooming 5 cherry petals! */
    private void animF1BlossomFinisher(float t, float env) {
        if (t < 0.35f) {
            float rise = easeOutCubic(t / 0.35f);
            blendRightArm(MathHelper.lerp(rise, -50f, -172f) * DEG, -12f * rise * DEG, 16f * rise * DEG, env);
            blendLeftArm(MathHelper.lerp(rise, -40f, -158f) * DEG, 12f * rise * DEG, -16f * rise * DEG, env);
            this.body.pitch -= 10f * rise * DEG * env;
            this.head.pitch -= 10f * rise * DEG * env;
            blendLegs(14f * rise * DEG, 28f * rise * DEG, env * 0.75f);
        } else if (t < 0.62f) {
            float slam = easeOutBack((t - 0.35f) / 0.27f);
            blendRightArm(MathHelper.lerp(slam, -172f, -42f) * DEG, MathHelper.lerp(slam, -12f, 16f) * DEG, 10f * DEG, env);
            blendLeftArm(MathHelper.lerp(slam, -158f, -38f) * DEG, MathHelper.lerp(slam, 12f, -16f) * DEG, -24f * DEG, env);
            this.body.pitch += MathHelper.lerp(slam, -10f, 16f) * DEG * env;
            blendLegs(-26f * slam * DEG, 30f * slam * DEG, env * 0.85f);
        } else {
            // Expressive follow-through: graceful open-arm blossom pose!
            float hold = easeOutCubic((t - 0.62f) / 0.38f);
            blendRightArm(MathHelper.lerp(hold, -42f, -68f) * DEG, MathHelper.lerp(hold, 16f, -24f) * DEG, MathHelper.lerp(hold, 10f, 48f) * DEG, env);
            blendLeftArm(MathHelper.lerp(hold, -38f, -52f) * DEG, MathHelper.lerp(hold, -16f, 20f) * DEG, MathHelper.lerp(hold, -24f, -48f) * DEG, env);
            this.body.pitch += MathHelper.lerp(hold, 16f, 2f) * DEG * env;
            blendLegs(MathHelper.lerp(hold, -26f, -8f) * DEG, MathHelper.lerp(hold, 30f, 14f) * DEG, env * 0.7f);
        }
    }

    /** Skill (星纱樱舞): Radiant double ribbon-waltz (720° graceful spin) unfurling sakura rings! */
    private void animF1StarveilWaltz(float t, float env) {
        float spin = easeInOutSine(MathHelper.clamp(t / 0.90f, 0f, 1f)) * (float) (Math.PI * 4.0);
        this.body.yaw += spin;
        float wave = MathHelper.sin(t * (float) Math.PI * 2.0f);
        blendRightArm((-88f + wave * 28f) * DEG, -18f * DEG, (58f + wave * 12f) * DEG, env);
        blendLeftArm((-84f - wave * 24f) * DEG, 18f * DEG, (-58f - wave * 12f) * DEG, env);
        blendLegs(14f * DEG, 32f * DEG, env * 0.75f);
    }

    /** Reflexive Creeper-Interrupt Shockwave: crisp defensive double-palm outward pulse! */
    private void animF1CounterSlam(float t, float env) {
        float snap = easeOutCubic(MathHelper.clamp(t * 2.2f, 0f, 1f));
        blendRightArm(MathHelper.lerp(snap, -45f, -96f) * DEG, MathHelper.lerp(snap, 20f, -34f) * DEG, MathHelper.lerp(snap, 10f, 44f) * DEG, env);
        blendLeftArm(MathHelper.lerp(snap, -45f, -96f) * DEG, MathHelper.lerp(snap, -20f, 34f) * DEG, MathHelper.lerp(snap, -10f, -44f) * DEG, env);
        this.body.pitch += 10f * snap * DEG * env;
        blendLegs(-18f * snap * DEG, 22f * snap * DEG, env * 0.75f);
    }

    // ==================== FORM 2 (夜樱星穹) BOSS-SPEC CHOREOGRAPHY ====================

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

    /** 1A (星芒樱羽): Effortless single-hand conductor fan flick with airy counterbalance. */
    private void animF2DaggerFan(float t, float env) {
        float s = easeOutCubic(MathHelper.clamp(t * 1.45f, 0f, 1f));
        blendRightArm(MathHelper.lerp(s, -64f, -84f) * DEG, MathHelper.lerp(s, 28f, -52f) * DEG, MathHelper.lerp(s, 6f, 38f) * DEG, env);
        blendLeftArm(18f * DEG, 12f * DEG, -28f * DEG, env * 0.85f);
        this.body.yaw += MathHelper.lerp(s, -16f, 22f) * DEG * env;
    }

    /** 2A (夜樱十字斩): Epic Fight rapid 2-beat X-slash (right high-to-low + left counter sweep!). */
    private void animF2CrossSlash(float t, float env) {
        if (t < 0.45f) {
            float s1 = easeOutCubic(t / 0.45f);
            blendRightArm(MathHelper.lerp(s1, -142f, -24f) * DEG, MathHelper.lerp(s1, -32f, 44f) * DEG, MathHelper.lerp(s1, 34f, -14f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s1, -10f, -124f) * DEG, MathHelper.lerp(s1, -12f, 26f) * DEG, -48f * DEG, env);
            this.body.yaw += MathHelper.lerp(s1, -26f, 26f) * DEG * env;
            this.body.roll += 6f * MathHelper.sin(s1 * (float) Math.PI) * DEG * env;
        } else {
            float s2 = easeOutCubic((t - 0.45f) / 0.55f);
            blendRightArm(MathHelper.lerp(s2, -24f, -52f) * DEG, MathHelper.lerp(s2, 44f, -24f) * DEG, 46f * s2 * DEG, env);
            blendLeftArm(MathHelper.lerp(s2, -124f, -22f) * DEG, MathHelper.lerp(s2, 26f, -44f) * DEG, MathHelper.lerp(s2, -48f, 12f) * DEG, env);
            this.body.yaw += MathHelper.lerp(s2, 26f, -24f) * DEG * env;
            this.body.roll -= 6f * MathHelper.sin(s2 * (float) Math.PI) * DEG * env;
        }
    }

    /** 3A (三连星矛): Poised boss-archer stance with crisp 3-beat recoil pulses! */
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
            blendRightArm(MathHelper.lerp(fire, -152f, -42f) * DEG, MathHelper.lerp(fire, -14f, 22f) * DEG, MathHelper.lerp(fire, 22f, -6f) * DEG, env);
            blendLeftArm(MathHelper.lerp(fire, 18f, -26f) * DEG, -10f * fire * DEG, -48f * fire * DEG, env);
            this.body.yaw += MathHelper.lerp(fire, -18f, 22f) * DEG * env;
            this.body.pitch += 5f * fire * DEG * env;
        }
    }

    /** 5A (樱陨星环刃): Wide horizontal chakram fling -> sharp inward snap! */
    private void animF2OrbitalChakram(float t, float env) {
        if (t < 0.48f) {
            float fling = easeOutCubic(t / 0.48f);
            blendRightArm(MathHelper.lerp(fling, -78f, -86f) * DEG, MathHelper.lerp(fling, 30f, -58f) * DEG, MathHelper.lerp(fling, 8f, 62f) * DEG, env);
            blendLeftArm(MathHelper.lerp(fling, -78f, -86f) * DEG, MathHelper.lerp(fling, -30f, 58f) * DEG, MathHelper.lerp(fling, -8f, -62f) * DEG, env);
            this.body.pitch -= 6f * fling * DEG * env;
            blendLegs(14f * fling * DEG, 34f * fling * DEG, env * 0.75f);
        } else {
            // Decisive inward snap pulling all 6 blades together!
            float snap = easeOutBack(MathHelper.clamp((t - 0.48f) / 0.42f, 0f, 1f));
            blendRightArm(MathHelper.lerp(snap, -86f, -68f) * DEG, MathHelper.lerp(snap, -58f, 24f) * DEG, MathHelper.lerp(snap, 62f, 8f) * DEG, env);
            blendLeftArm(MathHelper.lerp(snap, -86f, -68f) * DEG, MathHelper.lerp(snap, 58f, -24f) * DEG, MathHelper.lerp(snap, -62f, -8f) * DEG, env);
            this.body.pitch += MathHelper.lerp(snap, -6f, 8f) * DEG * env;
        }
    }

    /** 6A (终结·千樱星瀑): Boss-phase asymmetric crescendo -> regal double-arm downward cataclysm! */
    private void animF2NightSakuraCataclysm(float t, float env) {
        if (t < 0.36f) {
            float rise = easeOutCubic(t / 0.36f);
            blendRightArm(MathHelper.lerp(rise, -30f, -158f) * DEG, -22f * rise * DEG, 42f * rise * DEG, env);
            blendLeftArm(MathHelper.lerp(rise, -20f, -142f) * DEG, 22f * rise * DEG, -48f * rise * DEG, env);
            this.body.pitch -= 10f * rise * DEG * env;
            this.head.pitch -= 12f * rise * DEG * env;
            this.body.yaw -= 18f * rise * DEG * env;
            blendLegs(12f * rise * DEG, 38f * rise * DEG, env * 0.85f);
        } else if (t < 0.65f) {
            float drop = easeOutBack((t - 0.36f) / 0.29f);
            blendRightArm(MathHelper.lerp(drop, -158f, -34f) * DEG, MathHelper.lerp(drop, -22f, 18f) * DEG, MathHelper.lerp(drop, 42f, 28f) * DEG, env);
            blendLeftArm(MathHelper.lerp(drop, -142f, -38f) * DEG, MathHelper.lerp(drop, 22f, -18f) * DEG, MathHelper.lerp(drop, -48f, -34f) * DEG, env);
            this.body.pitch += MathHelper.lerp(drop, -10f, 12f) * DEG * env;
            this.body.yaw += MathHelper.lerp(drop, -18f, 22f) * DEG * env;
            blendLegs(MathHelper.lerp(drop, 12f, -10f) * DEG, MathHelper.lerp(drop, 38f, 18f) * DEG, env * 0.8f);
        } else {
            // Regal floating finish holding wide radiant arms
            float fin = easeOutCubic((t - 0.65f) / 0.35f);
            blendRightArm(MathHelper.lerp(fin, -34f, -54f) * DEG, -24f * fin * DEG, MathHelper.lerp(fin, 28f, 58f) * DEG, env);
            blendLeftArm(MathHelper.lerp(fin, -38f, -48f) * DEG, 24f * fin * DEG, MathHelper.lerp(fin, -34f, -58f) * DEG, env);
            this.body.pitch += MathHelper.lerp(fin, 12f, -2f) * DEG * env;
        }
    }

    /** Skill (奥义·星河夜樱审判): Grand 360° levitating conductor pirouette commanding the orbital sakura barrage! */
    private void animF2AstralJudgment(float t, float env) {
        float spin = easeInOutSine(MathHelper.clamp(t / 0.72f, 0f, 1f)) * (float) (Math.PI * 2.0);
        this.body.yaw += spin;
        if (t < 0.45f) {
            float r = easeOutCubic(t / 0.45f);
            blendRightArm(MathHelper.lerp(r, -40f, -146f) * DEG, -24f * r * DEG, 52f * r * DEG, env);
            blendLeftArm(MathHelper.lerp(r, -16f, -44f) * DEG, 18f * r * DEG, -58f * r * DEG, env);
            this.body.pitch -= 7f * r * DEG * env;
            blendLegs(10f * r * DEG, 34f * r * DEG, env * 0.8f);
        } else {
            float s = easeOutCubic((t - 0.45f) / 0.55f);
            blendRightArm(MathHelper.lerp(s, -146f, -54f) * DEG, -36f * s * DEG, MathHelper.lerp(s, 52f, 66f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s, -44f, -126f) * DEG, 32f * s * DEG, -54f * DEG, env);
            this.body.pitch += MathHelper.lerp(s, -7f, 6f) * DEG * env;
        }
    }

    /** Form 1 Dodge: nimble low-profile sidestep lean. */
    private void animCelestialBlink(float t, float env) {
        float peak = MathHelper.sin(t * (float) Math.PI);
        this.body.pitch += 18f * DEG * peak * env;
        blendRightArm(34f * DEG, -12f * DEG, 32f * DEG, env * peak);
        blendLeftArm(34f * DEG,   12f * DEG, -32f * DEG, env * peak);
    }

    /** Form 2 Flank Counter (樱影瞬闪反击): 360° spinning anime swordmaster riposte slash! */
    private void animF2SakuraCounter(float t, float env) {
        float spin = easeOutCubic(MathHelper.clamp(t / 0.78f, 0f, 1f)) * (float) (Math.PI * 2.0);
        this.body.yaw += spin;
        blendRightArm(MathHelper.lerp(t, -120f, -42f) * DEG, -38f * DEG, 54f * DEG, env);
        blendLeftArm(-24f * DEG, 22f * DEG, -52f * DEG, env);
        this.body.pitch += 8f * MathHelper.sin(t * (float) Math.PI) * DEG * env;
        blendLegs(8f * DEG, 36f * DEG, env * 0.8f);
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

    /** Crisp Epic Fight snap curve with subtle kinetic overshoot (~6%) for punchy hit feel! */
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
