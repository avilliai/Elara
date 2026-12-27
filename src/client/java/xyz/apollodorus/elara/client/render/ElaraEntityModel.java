package xyz.apollodorus.elara.client.render;

import net.minecraft.client.model.Dilation;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.math.MathHelper;
import xyz.apollodorus.elara.client.anim.ElaraCurves;
import xyz.apollodorus.elara.client.anim.ElaraPoseBlender;
import xyz.apollodorus.elara.entity.ElaraEntity;

/**
 * Elara's slim humanoid model (Alex 3px arms + full second-layer hat/jacket/sleeves/pants):
 * <ul>
 *   <li><b>Form 1 (优雅法师 · Dawnstar Mage)</b>: calm, poised anime spellcaster choreography — graceful staff sweeps,
 *       delicate left-hand Zero-G levitation &amp; gravity-pull weaving, and decisive vertical staff-plant repulsion;</li>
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

        // Side-by-side peaceful curled sleeping posture beside the player (or daytime lazy bed nap!)
        if (state.cuddleSleeping) {
            applyCuddleSleepPose(age, state.cuddleSide);
            if (state.animId == ElaraEntity.ANIM_DAY_NAP_TUCK && state.animDuration > 0.0f) {
                float nt = MathHelper.clamp(state.animElapsedTicks / state.animDuration, 0.0f, 1.0f);
                float nenv = envelope(nt, 0.15f, 0.25f);
                float snuggle = MathHelper.sin(nt * (float) Math.PI * 3.0f);
                this.head.roll  += snuggle * 8f * DEG * nenv;
                this.head.pitch += 6f * DEG * nenv;
                this.rightArm.pitch -= 14f * DEG * nenv;
                this.leftArm.pitch  -= 10f * DEG * nenv;
            }
            syncJointsToBody(state, false);
            return;
        }
        // Cozy seated posture tucked in the player's lap (legs folded cleanly forward, ZERO leg twist!)
        if (state.lapSitting && !state.formTwo) {
            this.rightLeg.pitch = -78f * DEG;
            this.leftLeg.pitch  = -74f * DEG;
            this.rightLeg.yaw   = 12f * DEG;
            this.leftLeg.yaw    = -12f * DEG;
            this.rightLeg.roll  = 0f;
            this.leftLeg.roll   = 0f;
        } else if (state.idlePosture == ElaraEntity.POSTURE_BED_EDGE_SIT && !state.formTwo) {
            // Natural relaxed sitting on the open edge of the bed: thighs flat on mattress, legs extending cleanly out & swaying gently!
            this.head.yaw = MathHelper.clamp(this.head.yaw, -56f * DEG, 56f * DEG);
            float legSwing = MathHelper.sin(age * 0.11f) * 5.0f * DEG;
            this.rightLeg.pitch = -83f * DEG + legSwing;
            this.leftLeg.pitch  = -83f * DEG - legSwing;
            this.rightLeg.yaw   = 4f * DEG;
            this.leftLeg.yaw    = -4f * DEG;
            this.rightLeg.roll  = 0f;
            this.leftLeg.roll   = 0f;
        } else if (state.idlePosture == ElaraEntity.POSTURE_BENCH_SIT && !state.formTwo) {
            // Cute sitting pose on wooden stairs / bench swinging both legs playfully back and forth!
            this.head.yaw = MathHelper.clamp(this.head.yaw, -56f * DEG, 56f * DEG);
            float swing = MathHelper.sin(age * 0.14f) * 7.5f * DEG;
            this.rightLeg.pitch = -83f * DEG + swing;
            this.leftLeg.pitch  = -83f * DEG - swing;
            this.rightLeg.yaw   = 4f * DEG;
            this.leftLeg.yaw    = -4f * DEG;
            this.rightLeg.roll  = 0f;
            this.leftLeg.roll   = 0f;
        } else if (state.idlePosture == ElaraEntity.POSTURE_CROUCH_COZY && !state.formTwo) {
            // Cozy crouch beside a campfire/furnace or smelling a flower!
            this.rightLeg.pitch = -32f * DEG;
            this.leftLeg.pitch  = -24f * DEG;
            this.rightLeg.yaw   = 8f * DEG;
            this.leftLeg.yaw    = -8f * DEG;
            this.rightLeg.roll  = 0f;
            this.leftLeg.roll   = 0f;
        }

        // Graceful underwater 3D swimming pose (blends smoothly between active breaststroke/flutter swim and soft buoyant hover-tread!)
        if (state.swimmingDive && !state.formTwo && state.animId != ElaraEntity.ANIM_UNDERWATER_KISS) {
            applyUnderwaterSwimPose(age, state.swimSpeed);
        } else if (state.formTwo) {
            float hover = MathHelper.sin(age * 0.10f);
            float sway  = MathHelper.sin(age * 0.06f);
            float moveTilt = MathHelper.clamp((state.limbSwingAmplitude - 0.16f) * 0.20f, 0.0f, 0.11f);
            this.body.pitch = -0.015f + moveTilt + hover * 0.014f;
            float dynBank = ElaraPoseBlender.updateAerialBankRoll(state.entityId, state.bodyYawDeg, true);
            this.body.roll  = sway * 0.022f + dynBank;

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
        boolean combatAnimActive = false;
        float effectiveElapsed = ElaraPoseBlender.effectiveElapsedTicks(state.entityId, state.animElapsedTicks);
        if (state.animId != ElaraEntity.ANIM_NONE && state.animDuration > 0.0f) {
            float t = MathHelper.clamp(effectiveElapsed / state.animDuration, 0.0f, 1.0f);
            if (t < 1.0f) {
                float env = envelope(t, 0.14f, 0.22f);
                combatAnimActive = isCombatAnim(state.animId);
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
                    case ElaraEntity.ANIM_INTRO_STARFALL -> animIntroStarfall(t, env);
                    case ElaraEntity.ANIM_F1_PRISM_MIRROR -> animF1PrismMirror(t, env);
                    case ElaraEntity.ANIM_F1_BUTTERFLY_WALTZ -> animF1ButterflyWaltz(t, env);
                    case ElaraEntity.ANIM_F1_HEAVY_FORTE -> animF1HeavyForte(t, env);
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
                    case ElaraEntity.ANIM_F2_DIMENSION_RIFT -> animF2DimensionRift(t, env);
                    case ElaraEntity.ANIM_F2_STAR_DOMAIN -> animF2StarDomain(t, env);
                    case ElaraEntity.ANIM_F2_PLUNGE_BREAKER -> animF2PlungeBreaker(t, env);
                    case ElaraEntity.ANIM_DODGE_DASH -> animCelestialBlink(t, env);
                    case ElaraEntity.ANIM_F2_COUNTER -> animF2FlankCounter(t, env);
                    case ElaraEntity.ANIM_F2_TELEPORT_CAST -> animF2TeleportCast(t, env);
                    // ---- Wuthering Waves-Inspired Showpiece Idles ----
                    case ElaraEntity.ANIM_IDLE_BUTTERFLY_PERCH -> animIdleButterflyPerch(t, env, age);
                    case ElaraEntity.ANIM_IDLE_ASTROLABE_WEAVE -> animIdleAstrolabeWeave(t, env, age);
                    case ElaraEntity.ANIM_IDLE_PIANO_AIR -> animIdlePianoAir(t, env, age);
                    case ElaraEntity.ANIM_IDLE_PRISM_PLAY -> animIdlePrismPlay(t, env, age);
                    case ElaraEntity.ANIM_IDLE_STAR_CATCH -> animIdleStarCatch(t, env, age);
                    case ElaraEntity.ANIM_IDLE_HAIR_BREEZE -> animIdleHairBreeze(t, env);
                    case ElaraEntity.ANIM_IDLE_HUM_SWAY -> animIdleHumSway(env, age);
                    case ElaraEntity.ANIM_IDLE_F2_MEDITATE -> animIdleF2Meditate(env, age);
                    // ---- Galgame & Intimate Companion Immersion Animations ----
                    case ElaraEntity.ANIM_UNDERWATER_KISS -> animUnderwaterKiss(t, env, age);
                    case ElaraEntity.ANIM_GOODNIGHT_KISS -> animGoodnightKiss(t, env);
                    case ElaraEntity.ANIM_SLEEP_CUDDLE -> { /* strictly handled when state.cuddleSleeping == true */ }
                    case ElaraEntity.ANIM_MORNING_STRETCH -> animMorningStretch(t, env);
                    case ElaraEntity.ANIM_OFFER_HAND -> animOfferHand(t, env, age);
                    case ElaraEntity.ANIM_HOLD_HAND_WALK -> animHoldHandWalk(t, env, age);
                    case ElaraEntity.ANIM_HAPPY_HOP -> animHappyHop(t, env);
                    case ElaraEntity.ANIM_SHY_BLUSH -> animShyBlush(t, env);
                    case ElaraEntity.ANIM_IDLE_HEAD_TILT -> animIdleHeadTilt(t, env);
                    case ElaraEntity.ANIM_IDLE_FIDGET_SWAY -> animIdleFidgetSway(t, env);
                    case ElaraEntity.ANIM_IDLE_WAVE -> animIdleWave(t, env);
                    case ElaraEntity.ANIM_IDLE_BOOK_READ -> animIdleBookRead(t, env, age);
                    case ElaraEntity.ANIM_IDLE_TIPTOE_PEEK -> animIdleTiptoePeek(t, env);
                    case ElaraEntity.ANIM_THUNDER_STARTLE -> animThunderStartle(t, env);
                    case ElaraEntity.ANIM_GIFT_CLASP -> animGiftClasp(t, env);
                    case ElaraEntity.ANIM_RESCUE_CATCH -> animRescueCatch(t, env);
                    // ---- Mutual Eye-Contact Galgame Gaze Reactions ----
                    case ElaraEntity.ANIM_GAZE_PULL_KISS -> animGazePullKiss(t, env, age);
                    case ElaraEntity.ANIM_GAZE_POUT_SCOLD -> animGazePoutScold(t, env);
                    case ElaraEntity.ANIM_GAZE_HUG -> animGazeHug(t, env, age);
                    case ElaraEntity.ANIM_GAZE_HEADPAT_ASK -> animGazeHeadpatAsk(t, env, age);
                    case ElaraEntity.ANIM_HEADPAT_HAPPY -> animHeadpatHappy(t, env, age);
                    case ElaraEntity.ANIM_GAZE_SHY_PEEK -> animGazeShyPeek(t, env);
                    case ElaraEntity.ANIM_GAZE_TWIRL_POSE -> { animGazeTwirlPose(t, env); if (t < 0.48f) fullSpinActive = true; }
                    case ElaraEntity.ANIM_GAZE_DUST_BRUSH -> animGazeDustBrush(t, env);
                    // ---- Interactive Lap Cuddle, Behind Tease & Daily Immersion ----
                    case ElaraEntity.ANIM_LAP_NESTLE -> { if (state.lapSitting) animLapNestle(t, env, age); }
                    case ElaraEntity.ANIM_LAP_HEADPAT -> { if (state.lapSitting || state.idlePosture == ElaraEntity.POSTURE_BED_EDGE_SIT) animLapHeadpat(t, env, age); }
                    case ElaraEntity.ANIM_LAP_TICKLE -> { if (state.lapSitting) animLapTickle(t, env, age); }
                    case ElaraEntity.ANIM_BEHIND_POKE_STARTLE -> animBehindPokeStartle(t, env);
                    case ElaraEntity.ANIM_BEHIND_HUG_SHY -> animBehindHugShy(t, env, age);
                    case ElaraEntity.ANIM_GAZE_WHISPER -> animGazeWhisper(t, env);
                    case ElaraEntity.ANIM_RAIN_SHAKE -> animRainShake(t, env);
                    case ElaraEntity.ANIM_STARGAZE_POINT -> animStargazePoint(t, env, age);
                    case ElaraEntity.ANIM_FEED_CARE -> animFeedCare(t, env);
                    // ---- Cozy Home & Girlfriend Idle Living Animations (strictly gated by matching posture!) ----
                    case ElaraEntity.ANIM_BED_EDGE_SIT -> { if (state.idlePosture == ElaraEntity.POSTURE_BED_EDGE_SIT) animBedEdgeSit(env, age); }
                    case ElaraEntity.ANIM_BED_EDGE_SIT_READ -> { if (state.idlePosture == ElaraEntity.POSTURE_BED_EDGE_SIT) animBedEdgeSitRead(env, age); }
                    case ElaraEntity.ANIM_BED_EDGE_SIT_POKE -> { if (state.idlePosture == ElaraEntity.POSTURE_BED_EDGE_SIT) animBedEdgeSitPoke(t, env); }
                    case ElaraEntity.ANIM_IDLE_READ_TURN -> animIdleReadTurn(env, age);
                    case ElaraEntity.ANIM_WARM_HANDS -> animWarmHands(env, age);
                    case ElaraEntity.ANIM_WINDOW_GAZE -> animWindowGaze(env, age);
                    case ElaraEntity.ANIM_SMELL_FLOWER -> animSmellFlower(env, age);
                    case ElaraEntity.ANIM_BENCH_SWING -> { if (state.idlePosture == ElaraEntity.POSTURE_BENCH_SIT) animBenchSwing(env, age); }
                    default -> {}
                }
            }
        }

        // Apply subtle tactile hitstop impact micro-tremor during freeze frames!
        float tremor = ElaraPoseBlender.hitstopTremor(state.entityId);
        if (Math.abs(tremor) > 1e-4f) {
            this.body.roll += tremor * 0.55f;
            this.rightArm.pitch += tremor;
            this.leftArm.pitch -= tremor * 0.7f;
        }

        // EntityStudio-style AlphaBlend inertial cross-fading (skipped during 360° spins & GUI preview)
        if (state.entityId > 0 && !fullSpinActive && !state.cuddleSleeping && !state.lapSitting
                && state.idlePosture == ElaraEntity.POSTURE_NONE) {
            ElaraPoseBlender.PoseSnapshot targetPose = captureCurrentPose();
            ElaraPoseBlender.PoseSnapshot blendedPose = new ElaraPoseBlender.PoseSnapshot();
            ElaraPoseBlender.applyInertialBlend(state.entityId, state.animId, state.animStartAge, combatAnimActive, targetPose, blendedPose);
            applyPoseAngles(blendedPose);
        }

        if (!state.isInSneakingPose) {
            syncJointsToBody(state, fullSpinActive);
        }
    }

    /** Applies a captured frozen skeletal pose snapshot for rendering luminous 3D Afterimage Ghosts! */
    public void applyFrozenGhostPose(ElaraPoseBlender.PoseSnapshot snap) {
        if (snap == null) return;
        this.head.originX = 0f; this.head.originY = 0f; this.head.originZ = 0f;
        this.body.originX = 0f; this.body.originY = 0f; this.body.originZ = 0f;
        applyPoseAngles(snap);
        attachLimbToBody(this.rightLeg, -1.9f, 12.0f);
        attachLimbToBody(this.leftLeg,   1.9f, 12.0f);
        attachLimbToBody(this.rightArm, -5.0f,  2.0f);
        attachLimbToBody(this.leftArm,   5.0f,  2.0f);
        onGhostPoseSynced();
    }

    private void onGhostPoseSynced() {}

    private ElaraPoseBlender.PoseSnapshot captureCurrentPose() {
        ElaraPoseBlender.PoseSnapshot s = new ElaraPoseBlender.PoseSnapshot();
        s.headPitch = this.head.pitch; s.headYaw = this.head.yaw; s.headRoll = this.head.roll;
        s.bodyPitch = this.body.pitch; s.bodyYaw = this.body.yaw; s.bodyRoll = this.body.roll;
        s.rightArmPitch = this.rightArm.pitch; s.rightArmYaw = this.rightArm.yaw; s.rightArmRoll = this.rightArm.roll;
        s.leftArmPitch  = this.leftArm.pitch;  s.leftArmYaw  = this.leftArm.yaw;  s.leftArmRoll  = this.leftArm.roll;
        s.rightLegPitch = this.rightLeg.pitch; s.rightLegYaw = this.rightLeg.yaw; s.rightLegRoll = this.rightLeg.roll;
        s.leftLegPitch  = this.leftLeg.pitch;  s.leftLegYaw  = this.leftLeg.yaw;  s.leftLegRoll  = this.leftLeg.roll;
        return s;
    }

    private void applyPoseAngles(ElaraPoseBlender.PoseSnapshot s) {
        this.head.pitch = s.headPitch; this.head.yaw = s.headYaw; this.head.roll = s.headRoll;
        this.body.pitch = s.bodyPitch; this.body.yaw = s.bodyYaw; this.body.roll = s.bodyRoll;
        this.rightArm.pitch = s.rightArmPitch; this.rightArm.yaw = s.rightArmYaw; this.rightArm.roll = s.rightArmRoll;
        this.leftArm.pitch  = s.leftArmPitch;  this.leftArm.yaw  = s.leftArmYaw;  this.leftArm.roll  = s.leftArmRoll;
        this.rightLeg.pitch = s.rightLegPitch; this.rightLeg.yaw = s.rightLegYaw; this.rightLeg.roll = s.rightLegRoll;
        this.leftLeg.pitch  = s.leftLegPitch;  this.leftLeg.yaw  = s.leftLegYaw;  this.leftLeg.roll  = s.leftLegRoll;
    }

    private static boolean isCombatAnim(int id) {
        return (id >= ElaraEntity.ANIM_F1_1A && id <= ElaraEntity.ANIM_F2_METEOR_RAIN)
            || (id >= ElaraEntity.ANIM_INTRO_STARFALL && id <= ElaraEntity.ANIM_F2_PLUNGE_BREAKER);
    }

    private void syncJointsToBody(ElaraRenderState state, boolean fullSpinActive) {
        this.body.pitch = MathHelper.clamp(this.body.pitch, -16f * DEG, 22f * DEG);

        attachLimbToBody(this.rightLeg, -1.9f, 12.0f);
        attachLimbToBody(this.leftLeg,   1.9f, 12.0f);
        attachLimbToBody(this.rightArm, -5.0f,  2.0f);
        attachLimbToBody(this.leftArm,   5.0f,  2.0f);

        boolean preserveCustomLegs = !state.formTwo && (state.lapSitting || state.idlePosture != ElaraEntity.POSTURE_NONE);
        if (fullSpinActive) {
            this.rightArm.yaw += this.body.yaw;
            this.leftArm.yaw  += this.body.yaw;
            this.rightLeg.yaw  = this.body.yaw;
            this.leftLeg.yaw   = this.body.yaw;
            this.head.yaw     += this.body.yaw * 0.85f;
        } else if (!preserveCustomLegs && (state.formTwo || Math.abs(this.body.pitch) > 0.04f || Math.abs(this.body.yaw) > 0.08f)) {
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

    // ==================== FORM 1: ELEGANT CELESTIAL MAGE (优雅法师) ====================

    /** 1A (星页轻引): Graceful open-palm mage gesture conducting her floating Grimoire to fire twin Starlight Bolts! */
    private void animF1MageFlick(float t, float env) {
        if (t < 0.28f) {
            float a = easeOutCubic(t / 0.28f);
            blendRightArm(MathHelper.lerp(a, -40f, -104f) * DEG, MathHelper.lerp(a, -6f, -24f) * DEG, MathHelper.lerp(a, 14f, 28f) * DEG, env);
            blendLeftArm(-42f * a * DEG, 18f * a * DEG, -20f * a * DEG, env * 0.9f);
            this.body.yaw -= 12f * a * DEG * env;
        } else {
            float s = easeOutCubic(MathHelper.clamp((t - 0.28f) / 0.62f, 0f, 1f));
            blendRightArm(MathHelper.lerp(s, -104f, -72f) * DEG, MathHelper.lerp(s, -24f, 22f) * DEG, MathHelper.lerp(s, 28f, 10f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s, -42f, -28f) * DEG, 14f * DEG, -24f * DEG, env * 0.9f);
            this.body.yaw += MathHelper.lerp(s, -12f, 14f) * DEG * env;
        }
    }

    /** 2A (双页弧光): Sweeping two-hand mage conductor arc guiding the floating Grimoire across her front! */
    private void animF1MageCrescent(float t, float env) {
        if (t < 0.26f) {
            float a = easeOutCubic(t / 0.26f);
            blendRightArm(MathHelper.lerp(a, -48f, -66f) * DEG, MathHelper.lerp(a, 18f, 36f) * DEG, 8f * a * DEG, env);
            blendLeftArm(MathHelper.lerp(a, -36f, -74f) * DEG, MathHelper.lerp(a, -12f, 22f) * DEG, -18f * a * DEG, env);
            this.body.yaw += 14f * a * DEG * env;
        } else {
            float s = easeOutCubic(MathHelper.clamp((t - 0.26f) / 0.64f, 0f, 1f));
            blendRightArm(MathHelper.lerp(s, -66f, -108f) * DEG, MathHelper.lerp(s, 36f, -34f) * DEG, MathHelper.lerp(s, 8f, 32f) * DEG, env);
            blendLeftArm(MathHelper.lerp(s, -74f, -86f) * DEG, MathHelper.lerp(s, 22f, -24f) * DEG, MathHelper.lerp(s, -18f, -34f) * DEG, env);
            this.body.yaw += MathHelper.lerp(s, 14f, -18f) * DEG * env;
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

    /** Form 2 Flank Counter (星影瞬闪反击): Fast lethal diagonal counter-slash. */
    private void animF2FlankCounter(float t, float env) {
        float s = easeOutBack(MathHelper.clamp(t / 0.72f, 0f, 1f));
        blendRightArm(MathHelper.lerp(s, -142f, -24f) * DEG, MathHelper.lerp(s, -36f, 52f) * DEG, MathHelper.lerp(s, 36f, -16f) * DEG, env);
        blendLeftArm(-24f * DEG, 22f * DEG, -54f * DEG, env);
        this.body.yaw += MathHelper.lerp(s, -28f, 32f) * DEG * env;
        this.body.pitch += 9f * MathHelper.sin(MathHelper.clamp(t, 0f, 1f) * (float) Math.PI) * DEG * env;
        blendLegs(8f * DEG, 34f * DEG, env * 0.8f);
    }

    // ==================== UNDERWATER DIVING & GALGAME COMPANION ANIMATIONS ====================

    /**
     * Smooth free 3D underwater swimming: glides seamlessly between active mermaid-breaststroke and gentle buoyant hover!
     * Uses CONSTANT time frequencies (scaling ONLY amplitude with {@code swimSpeed}) so speed fluctuations NEVER cause
     * phase-modulation leg twitching!
     */
    private void applyUnderwaterSwimPose(float age, float swimSpeed) {
        float spd = MathHelper.clamp(swimSpeed, 0.0f, 1.0f);
        // Constant languid frequencies -> zero phase-jump twitching at any entity age!
        float kick = MathHelper.sin(age * 0.20f);
        float stroke = MathHelper.sin(age * 0.13f);
        float hoverDrift = MathHelper.sin(age * 0.09f);

        float kickAmp = MathHelper.lerp(spd, 8f, 22f);
        float armAmp  = MathHelper.lerp(spd, 5f, 16f);

        this.head.pitch = MathHelper.lerp(spd, -6f, -34f) * DEG;
        this.body.pitch = MathHelper.lerp(spd, 2f, 5f) * DEG;
        this.body.roll  = stroke * MathHelper.lerp(spd, 2.0f, 4.5f) * DEG;

        // Cleanly override vanilla walking leg angles so water movement never bleeds jitter into legs!
        this.rightLeg.pitch = (MathHelper.lerp(spd, 10f, 15f) + kick * kickAmp) * DEG;
        this.leftLeg.pitch  = (MathHelper.lerp(spd, 14f, 15f) - kick * kickAmp) * DEG;
        this.rightLeg.yaw   = 0.0f;
        this.leftLeg.yaw    = 0.0f;
        this.rightLeg.roll  = 4f * DEG;
        this.leftLeg.roll   = -4f * DEG;

        // Swept breaststroke arms while cruising -> soft floating buoyant sway when hovering!
        float armPitchBase = MathHelper.lerp(spd, -18f, -32f);
        float armRollBase  = MathHelper.lerp(spd, 20f, 26f);
        this.rightArm.pitch = (armPitchBase + stroke * armAmp) * DEG;
        this.rightArm.yaw   = 0.0f;
        this.rightArm.roll  = (armRollBase + Math.max(0f, stroke) * armAmp + hoverDrift * 3.5f) * DEG;
        this.leftArm.pitch  = (armPitchBase - stroke * armAmp) * DEG;
        this.leftArm.yaw    = 0.0f;
        this.leftArm.roll   = (-armRollBase - Math.max(0f, -stroke) * armAmp - hoverDrift * 3.5f) * DEG;
    }

    /** Peaceful flat-on-mattress sleeping pose (relaxed limbs resting naturally on the quilt — ZERO vertical sticks or clipping!). */
    private void applyCuddleSleepPose(float age, int cuddleSide) {
        float dir = cuddleSide >= 0 ? 1.0f : -1.0f;
        float breath = MathHelper.sin(age * 0.08f);
        this.head.pitch = 2f * DEG + breath * 1.0f * DEG;
        this.head.yaw   = -dir * 10f * DEG;
        this.head.roll  = dir * 5f * DEG;
        this.body.pitch = breath * 0.6f * DEG;
        this.body.yaw   = 0.0f;
        this.body.roll  = 0.0f;
        // Arms resting peacefully near her stomach/sides right on top of the quilt (ZERO ceiling-pointing!)
        this.rightArm.pitch = -10f * DEG + breath * 1.2f * DEG;
        this.rightArm.yaw   = 16f * DEG;
        this.rightArm.roll  = 6f * DEG;
        this.leftArm.pitch  = -8f * DEG - breath * 1.0f * DEG;
        this.leftArm.yaw    = -14f * DEG;
        this.leftArm.roll   = -6f * DEG;
        // Relaxed legs resting smoothly along the mattress (ZERO stiff floating V-legs!)
        this.rightLeg.pitch = -3f * DEG;
        this.leftLeg.pitch  = -5f * DEG;
        this.rightLeg.yaw   = 2f * DEG;
        this.leftLeg.yaw    = -2f * DEG;
        this.rightLeg.roll  = 2f * DEG;
        this.leftLeg.roll   = -2f * DEG;
    }

    /** Detailed Underwater Oxygen Rescue Embrace &amp; Kiss: approaches, wraps arms warmly around neck, leans in, then pulls back shyly! */
    private void animUnderwaterKiss(float t, float env, float age) {
        float drift = MathHelper.sin(age * 0.14f);
        if (t < 0.24f) {
            // Reach gently forward toward the player's shoulders
            float a = easeOutCubic(t / 0.24f);
            blendRightArm(MathHelper.lerp(a, -22f, -86f) * DEG, MathHelper.lerp(a, 0f, 22f) * DEG, MathHelper.lerp(a, 18f, 12f) * DEG, env);
            blendLeftArm(MathHelper.lerp(a, -22f, -82f) * DEG, MathHelper.lerp(a, 0f, -22f) * DEG, MathHelper.lerp(a, -18f, -12f) * DEG, env);
            this.body.pitch += 6f * a * DEG * env;
            this.head.roll  += 10f * a * DEG * env;
        } else if (t < 0.74f) {
            // Tender underwater embrace & kiss peak (arms hugging gently around shoulders/neck, tilted face close-up!)
            float hold = MathHelper.sin(MathHelper.clamp((t - 0.24f) / 0.50f, 0f, 1f) * (float) Math.PI);
            blendRightArm((-96f - hold * 8f) * DEG, (34f + hold * 8f) * DEG, 10f * DEG, env);
            blendLeftArm((-92f - hold * 8f) * DEG, (-34f - hold * 8f) * DEG, -10f * DEG, env);
            this.body.pitch += (10f + hold * 6f) * DEG * env;
            this.head.pitch += (4f + hold * 5f) * DEG * env;
            this.head.roll  += (13f + hold * 4f) * DEG * env;
        } else {
            // Gentle shy release & slight drift back
            float rel = easeOutCubic((t - 0.74f) / 0.26f);
            blendRightArm(MathHelper.lerp(rel, -96f, -54f) * DEG, MathHelper.lerp(rel, 34f, 24f) * DEG, 14f * DEG, env);
            blendLeftArm(MathHelper.lerp(rel, -92f, -50f) * DEG, MathHelper.lerp(rel, -34f, -20f) * DEG, -14f * DEG, env);
            this.body.pitch += MathHelper.lerp(rel, 10f, -2f) * DEG * env;
            this.head.roll  += MathHelper.lerp(rel, 13f, -6f) * DEG * env;
            this.head.yaw   += 12f * rel * DEG * env;
        }
        // Soft weightless underwater leg drift
        blendLegs((14f + drift * 7f) * DEG, (26f - drift * 7f) * DEG, env * 0.85f);
    }

    /** Tender Bedside Goodnight Kiss: leans down softly over the player's pillow, gently rests hand beside bed, kisses goodnight! */
    private void animGoodnightKiss(float t, float env) {
        if (t < 0.34f) {
            float a = easeOutCubic(t / 0.34f);
            this.body.pitch += 16f * a * DEG * env;
            this.head.pitch += 22f * a * DEG * env;
            this.head.roll  -= 11f * a * DEG * env;
            blendRightArm(MathHelper.lerp(a, -24f, -96f) * DEG, 22f * a * DEG, 12f * DEG, env);
            blendLeftArm(MathHelper.lerp(a, -18f, -52f) * DEG, -10f * a * DEG, -16f * DEG, env);
        } else if (t < 0.72f) {
            float peak = MathHelper.sin(MathHelper.clamp((t - 0.34f) / 0.38f, 0f, 1f) * (float) Math.PI);
            this.body.pitch += (16f + peak * 5f) * DEG * env;
            this.head.pitch += (24f + peak * 8f) * DEG * env;
            this.head.roll  -= (12f + peak * 5f) * DEG * env;
            blendRightArm((-96f - peak * 8f) * DEG, (24f + peak * 6f) * DEG, 10f * DEG, env);
            blendLeftArm((-54f - peak * 6f) * DEG, -12f * DEG, -18f * DEG, env);
        } else {
            float up = easeOutCubic((t - 0.72f) / 0.28f);
            this.body.pitch += MathHelper.lerp(up, 16f, 2f) * DEG * env;
            this.head.pitch += MathHelper.lerp(up, 24f, 8f) * DEG * env;
            this.head.roll  -= MathHelper.lerp(up, 12f, 4f) * DEG * env;
            blendRightArm(MathHelper.lerp(up, -96f, -38f) * DEG, MathHelper.lerp(up, 24f, 14f) * DEG, 10f * DEG, env);
            blendLeftArm(MathHelper.lerp(up, -54f, -16f) * DEG, -6f * DEG, -12f * DEG, env);
        }
    }

    /** Cute sleepy morning double-arm overhead stretch + gentle happy sway! */
    private void animMorningStretch(float t, float env) {
        float arch = MathHelper.sin(t * (float) Math.PI);
        float sway = MathHelper.sin(t * (float) Math.PI * 2.0f);
        blendRightArm((-156f + sway * 6f) * DEG, -10f * DEG, (22f + arch * 12f) * DEG, env * arch);
        blendLeftArm((-156f - sway * 6f) * DEG, 10f * DEG, (-22f - arch * 12f) * DEG, env * arch);
        this.body.pitch -= 7f * arch * DEG * env;
        this.body.roll  += sway * 5f * DEG * env;
        this.head.pitch -= 12f * arch * DEG * env;
        this.head.roll  += sway * 8f * DEG * env;
    }

    /** Extends her right hand gracefully forward palm-up inviting you to take her hand! */
    private void animOfferHand(float t, float env, float age) {
        float bob = MathHelper.sin(age * 0.15f);
        blendRightArm((-68f + bob * 4f) * DEG, -10f * DEG, (10f + bob * 3f) * DEG, env);
        blendLeftArm(18f * DEG, -18f * DEG, -14f * DEG, env * 0.85f);
        this.body.pitch += 5f * DEG * env;
        this.body.yaw   -= 8f * DEG * env;
        this.head.roll  += (11f + bob * 2.5f) * DEG * env;
    }

    /** Hand-in-hand walking pose: reaches right hand softly back toward player, glancing affectionately over shoulder! */
    private void animHoldHandWalk(float t, float env, float age) {
        float glance = Math.max(0f, MathHelper.sin(age * 0.055f));
        blendRightArm(24f * DEG, -14f * DEG, 22f * DEG, env);
        this.head.yaw  += glance * 26f * DEG * env;
        this.head.roll += glance * 7f * DEG * env;
    }

    /** Joyful celebratory hop with upbeat arm flare! */
    private void animHappyHop(float t, float env) {
        float bounce = Math.abs(MathHelper.sin(t * (float) Math.PI * 2.0f));
        blendRightArm((-52f - bounce * 46f) * DEG, -14f * DEG, (36f + bounce * 22f) * DEG, env);
        blendLeftArm((-52f - bounce * 46f) * DEG, 14f * DEG, (-36f - bounce * 22f) * DEG, env);
        this.head.roll += MathHelper.sin(t * (float) Math.PI * 2.0f) * 10f * DEG * env;
        this.body.pitch -= 4f * bounce * DEG * env;
    }

    /** Flustered post-kiss shy pose: hands tucked near cheeks/collarbone + bashful gaze away! */
    private void animShyBlush(float t, float env) {
        float fidget = MathHelper.sin(t * (float) Math.PI * 3.0f);
        blendRightArm(-74f * DEG, 28f * DEG, 10f * DEG, env);
        blendLeftArm(-70f * DEG, -28f * DEG, -10f * DEG, env);
        this.head.yaw   += 18f * DEG * env;
        this.head.pitch += 10f * DEG * env;
        this.head.roll  += (8f + fidget * 3f) * DEG * env;
        this.body.yaw   += 6f * DEG * env;
    }

    /** Affectionate Galgame head-tilt + curious finger near chin when you stare at her! */
    private void animIdleHeadTilt(float t, float env) {
        blendRightArm(-86f * DEG, 26f * DEG, 8f * DEG, env);
        blendLeftArm(16f * DEG, -16f * DEG, -14f * DEG, env * 0.8f);
        this.head.roll += 18f * DEG * env;
        this.body.roll += 3f * DEG * env;
    }

    /** Playful hands-behind-back gentle left-right sway while relaxing beside you! */
    private void animIdleFidgetSway(float t, float env) {
        float sway = MathHelper.sin(t * (float) Math.PI * 4.0f);
        blendRightArm(26f * DEG, 24f * DEG, -12f * DEG, env);
        blendLeftArm(26f * DEG, -24f * DEG, 12f * DEG, env);
        this.body.roll += sway * 6f * DEG * env;
        this.body.yaw  += sway * 10f * DEG * env;
        this.head.roll -= sway * 7f * DEG * env;
    }

    /** Bright cheerful right-hand wave when reuniting! */
    private void animIdleWave(float t, float env) {
        float wave = MathHelper.sin(t * (float) Math.PI * 5.0f);
        blendRightArm(-138f * DEG, -8f * DEG, (18f + wave * 20f) * DEG, env);
        blendLeftArm(12f * DEG, 0f, -14f * DEG, env * 0.7f);
        this.head.roll += (10f + wave * 3f) * DEG * env;
    }

    /** Form 1 magical leisure: looks cleanly straight down onto her floating Grimoire &amp; gently turns pages! */
    private void animIdleBookRead(float t, float env, float age) {
        animIdleReadTurn(env, age);
    }

    /** Curious natural forward glance when you open a crafting table, furnace, or chest (relaxed hands, zero forced pose!). */
    private void animIdleTiptoePeek(float t, float env) {
        float look = MathHelper.sin(t * (float) Math.PI * 2.0f);
        this.body.pitch += 8f * DEG * env;
        blendRightArm(-24f * DEG, 8f * DEG, 10f * DEG, env * 0.7f);
        blendLeftArm(-18f * DEG, -8f * DEG, -10f * DEG, env * 0.7f);
        this.head.pitch -= 4f * DEG * env;
        this.head.roll  += look * 7f * DEG * env;
    }

    /** Cute thunderstorm startle: tiny jump + both hands flying up to cover her ears! */
    private void animThunderStartle(float t, float env) {
        float shiver = MathHelper.sin(t * (float) Math.PI * 8.0f);
        blendRightArm(-116f * DEG, 28f * DEG, 14f * DEG, env);
        blendLeftArm(-116f * DEG, -28f * DEG, -14f * DEG, env);
        this.body.pitch += 8f * DEG * env;
        this.body.roll  += shiver * 4f * DEG * env;
        this.head.pitch += 12f * DEG * env;
    }

    /** Delighted clasp: both hands happily clasped near chest when you gift her something nice! */
    private void animGiftClasp(float t, float env) {
        float joy = MathHelper.sin(t * (float) Math.PI * 3.0f);
        blendRightArm(-62f * DEG, 34f * DEG, 8f * DEG, env);
        blendLeftArm(-62f * DEG, -34f * DEG, -8f * DEG, env);
        this.head.roll  += (10f + joy * 5f) * DEG * env;
        this.body.roll  += joy * 4f * DEG * env;
    }

    /** Emotional protective catch &amp; steady stance during Mom Mode lethal death rescue! */
    private void animRescueCatch(float t, float env) {
        if (t < 0.35f) {
            float a = easeOutBack(t / 0.35f);
            // Reaches both hands urgently forward to catch you & ward off the fatal blow!
            blendRightArm(MathHelper.lerp(a, -30f, -94f) * DEG, MathHelper.lerp(a, 0f, 26f) * DEG, 12f * DEG, env);
            blendLeftArm(MathHelper.lerp(a, -30f, -94f) * DEG, MathHelper.lerp(a, 0f, -26f) * DEG, -12f * DEG, env);
            this.body.pitch += 10f * a * DEG * env;
            this.head.pitch -= 4f * a * DEG * env;
        } else {
            float hold = easeInOutSine(MathHelper.clamp((t - 0.35f) / 0.65f, 0f, 1f));
            blendRightArm(MathHelper.lerp(hold, -94f, -68f) * DEG, MathHelper.lerp(hold, 26f, 18f) * DEG, 10f * DEG, env);
            blendLeftArm(MathHelper.lerp(hold, -94f, -68f) * DEG, MathHelper.lerp(hold, -26f, -18f) * DEG, -10f * DEG, env);
            this.body.pitch += MathHelper.lerp(hold, 10f, 4f) * DEG * env;
            this.head.roll  += MathHelper.sin(hold * (float) Math.PI) * 9f * DEG * env;
        }
    }

    // ==================== MUTUAL EYE-CONTACT GALGAME INTERACTION ANIMATIONS ====================

    /** 1. Pull Hand &amp; Press-In Kiss: reaches out to tug your hand warmly -> bold tender lean-in kiss -> flustered step back! */
    private void animGazePullKiss(float t, float env, float age) {
        if (t < 0.28f) {
            // Reaches right hand forward to gently take & tug player's hand closer
            float a = easeOutCubic(t / 0.28f);
            blendRightArm(MathHelper.lerp(a, -28f, -76f) * DEG, MathHelper.lerp(a, -6f, 14f) * DEG, 10f * DEG, env);
            blendLeftArm(MathHelper.lerp(a, -14f, -48f) * DEG, -12f * a * DEG, -14f * DEG, env);
            this.body.yaw -= 10f * a * DEG * env;
            this.body.pitch += 5f * a * DEG * env;
            this.head.roll += 8f * a * DEG * env;
        } else if (t < 0.76f) {
            // Bold tender lean-in kiss: leans smoothly forward, arms framing shoulders/cheek, tilted close-up gaze!
            float u = MathHelper.clamp((t - 0.28f) / 0.48f, 0f, 1f);
            float peak = MathHelper.sin(u * (float) Math.PI);
            blendRightArm((-98f - peak * 8f) * DEG, (30f + peak * 8f) * DEG, 10f * DEG, env);
            blendLeftArm((-86f - peak * 8f) * DEG, (-28f - peak * 8f) * DEG, -10f * DEG, env);
            this.body.pitch += (12f + peak * 6f) * DEG * env;
            this.head.pitch += (-3f + peak * 5f) * DEG * env;
            this.head.roll  += (13f + peak * 4f) * DEG * env;
        } else {
            // Shy flustered release & bashful glance aside
            float rel = easeOutCubic((t - 0.76f) / 0.24f);
            blendRightArm(MathHelper.lerp(rel, -98f, -66f) * DEG, MathHelper.lerp(rel, 30f, 26f) * DEG, 12f * DEG, env);
            blendLeftArm(MathHelper.lerp(rel, -86f, -62f) * DEG, MathHelper.lerp(rel, -28f, -24f) * DEG, -12f * DEG, env);
            this.body.pitch += MathHelper.lerp(rel, 12f, -2f) * DEG * env;
            this.head.yaw   += 18f * rel * DEG * env;
            this.head.roll  += MathHelper.lerp(rel, 13f, -7f) * DEG * env;
        }
    }

    /** 2. Pout &amp; Playful Scold: hand on hip + wagging finger scolding you for slacking off, then folding arms pouting sideways! */
    private void animGazePoutScold(float t, float env) {
        if (t < 0.50f) {
            float u = t / 0.50f;
            float wag = MathHelper.sin(u * (float) Math.PI * 5.0f);
            // Left hand planted firmly on hip; right hand wagging playfully at you!
            blendLeftArm(18f * DEG, -22f * DEG, -44f * DEG, env);
            blendRightArm((-94f + wag * 14f) * DEG, (8f + wag * 6f) * DEG, 12f * DEG, env);
            this.body.pitch += 7f * DEG * env;
            this.head.yaw   += wag * 11f * DEG * env;
            this.head.roll  += -6f * DEG * env;
        } else {
            // Folds both arms pouting indignantly and peeks sideways shyly!
            float u = easeOutCubic((t - 0.50f) / 0.50f);
            blendRightArm(-62f * DEG, MathHelper.lerp(u, 14f, 40f) * DEG, -12f * DEG, env);
            blendLeftArm(-62f * DEG, MathHelper.lerp(u, -22f, -40f) * DEG, 12f * DEG, env);
            this.body.yaw  += 12f * u * DEG * env;
            this.head.yaw  += 24f * u * DEG * env;
            this.head.roll -= 10f * u * DEG * env;
        }
    }

    /** 3. Warm Embrace Hug: opens arms wide -> wraps snuggly around you resting head on shoulder with gentle breathing sway! */
    private void animGazeHug(float t, float env, float age) {
        float breath = MathHelper.sin(age * 0.14f);
        if (t < 0.25f) {
            float a = easeOutCubic(t / 0.25f);
            blendRightArm(MathHelper.lerp(a, -22f, -84f) * DEG, -10f * a * DEG, MathHelper.lerp(a, 14f, 48f) * DEG, env);
            blendLeftArm(MathHelper.lerp(a, -22f, -84f) * DEG, 10f * a * DEG, MathHelper.lerp(a, -14f, -48f) * DEG, env);
            this.body.pitch += 6f * a * DEG * env;
            this.head.roll  += 8f * a * DEG * env;
        } else if (t < 0.80f) {
            float snug = easeOutCubic(MathHelper.clamp((t - 0.25f) / 0.18f, 0f, 1f));
            blendRightArm((-104f + breath * 3f) * DEG, MathHelper.lerp(snug, -10f, 38f) * DEG, MathHelper.lerp(snug, 48f, 8f) * DEG, env);
            blendLeftArm((-102f - breath * 3f) * DEG, MathHelper.lerp(snug, 10f, -38f) * DEG, MathHelper.lerp(snug, -48f, -8f) * DEG, env);
            this.body.pitch += (9f + breath * 1.5f) * DEG * env;
            this.body.roll  += breath * 3.5f * DEG * env;
            this.head.pitch += 8f * DEG * env;
            this.head.roll  += (19f + breath * 2.5f) * DEG * env;
        } else {
            float rel = easeOutCubic((t - 0.80f) / 0.20f);
            blendRightArm(MathHelper.lerp(rel, -104f, -36f) * DEG, MathHelper.lerp(rel, 38f, 10f) * DEG, 18f * DEG, env);
            blendLeftArm(MathHelper.lerp(rel, -102f, -36f) * DEG, MathHelper.lerp(rel, -38f, -10f) * DEG, -18f * DEG, env);
            this.body.pitch += MathHelper.lerp(rel, 9f, 0f) * DEG * env;
            this.head.roll  += MathHelper.lerp(rel, 19f, 5f) * DEG * env;
        }
    }

    /** 4. Nestle In Asking for Headpats: hops right up to your chest, tilts head down expectantly with clasped hands! */
    private void animGazeHeadpatAsk(float t, float env, float age) {
        float sway = MathHelper.sin(age * 0.16f);
        blendRightArm((-66f + sway * 3f) * DEG, 28f * DEG, 10f * DEG, env);
        blendLeftArm((-66f - sway * 3f) * DEG, -28f * DEG, -10f * DEG, env);
        this.body.pitch += 10f * DEG * env;
        this.body.roll  += sway * 4.5f * DEG * env;
        this.head.pitch += (20f + Math.abs(sway) * 3f) * DEG * env;
        this.head.roll  += (11f + sway * 5f) * DEG * env;
    }

    /** 5. Blissful Headpat Response: melts happily into your palm swaying gently side-to-side like a content kitten! */
    private void animHeadpatHappy(float t, float env, float age) {
        float purr = MathHelper.sin(t * (float) Math.PI * 4.0f);
        float bounce = Math.abs(MathHelper.sin(t * (float) Math.PI * 3.0f));
        blendRightArm((-74f - bounce * 8f) * DEG, 32f * DEG, 8f * DEG, env);
        blendLeftArm((-74f - bounce * 8f) * DEG, -32f * DEG, -8f * DEG, env);
        this.body.pitch += 7f * DEG * env;
        this.body.roll  += purr * 6f * DEG * env;
        this.head.pitch += (12f + bounce * 5f) * DEG * env;
        this.head.roll  += purr * 16f * DEG * env;
    }

    /** 6. Shy Cover-Face &amp; Peek: both hands rush up covering blush -> lowers one hand slightly to peek at you! */
    private void animGazeShyPeek(float t, float env) {
        if (t < 0.44f) {
            float a = easeOutCubic(t / 0.44f);
            blendRightArm(MathHelper.lerp(a, -30f, -112f) * DEG, 34f * a * DEG, 8f * DEG, env);
            blendLeftArm(MathHelper.lerp(a, -30f, -112f) * DEG, -34f * a * DEG, -8f * DEG, env);
            this.body.yaw  += 10f * a * DEG * env;
            this.head.pitch += 10f * a * DEG * env;
            this.head.roll  += 8f * a * DEG * env;
        } else {
            float p = easeOutCubic((t - 0.44f) / 0.56f);
            // Lowers right hand slightly to peek over her fingers while left hand stays by cheek!
            blendRightArm(MathHelper.lerp(p, -112f, -74f) * DEG, MathHelper.lerp(p, 34f, 22f) * DEG, 12f * DEG, env);
            blendLeftArm(-106f * DEG, -30f * DEG, -8f * DEG, env);
            this.body.yaw   += MathHelper.lerp(p, 10f, 4f) * DEG * env;
            this.head.pitch += MathHelper.lerp(p, 10f, 2f) * DEG * env;
            this.head.roll  += (14f + MathHelper.sin(p * (float) Math.PI) * 4f) * DEG * env;
        }
    }

    /** 7. Playful Outfit Twirl &amp; Cheeky Pose: joyful light spin showing off -> cute hand-by-cheek wink stance! */
    private void animGazeTwirlPose(float t, float env) {
        if (t < 0.48f) {
            float s = easeInOutSine(t / 0.48f);
            this.body.yaw += s * 360f * DEG * env;
            blendRightArm(-42f * DEG, -8f * DEG, 52f * DEG, env);
            blendLeftArm(-42f * DEG, 8f * DEG, -52f * DEG, env);
            this.head.roll += 10f * MathHelper.sin(s * (float) Math.PI) * DEG * env;
        } else {
            float p = easeOutBack(MathHelper.clamp((t - 0.48f) / 0.35f, 0f, 1f));
            // Cute pose: right hand raised near cheek, left hand playfully on hip, confident tilt!
            blendRightArm(MathHelper.lerp(p, -42f, -116f) * DEG, MathHelper.lerp(p, -8f, 20f) * DEG, MathHelper.lerp(p, 52f, 16f) * DEG, env);
            blendLeftArm(MathHelper.lerp(p, -42f, 16f) * DEG, -20f * p * DEG, MathHelper.lerp(p, -52f, -40f) * DEG, env);
            this.body.roll += 5f * p * DEG * env;
            this.head.roll += 18f * p * DEG * env;
        }
    }

    /** 8. Tender Dust-Brush / Collar Straighten: leans close brushing cave dust gently off your cheek/shoulder! */
    private void animGazeDustBrush(float t, float env) {
        float brush = MathHelper.sin(t * (float) Math.PI * 6.0f);
        blendRightArm((-96f + brush * 12f) * DEG, (16f + brush * 14f) * DEG, 12f * DEG, env);
        blendLeftArm(-66f * DEG, -14f * DEG, -12f * DEG, env);
        this.body.pitch += 9f * DEG * env;
        this.head.pitch -= 3f * DEG * env;
        this.head.roll  += (9f + brush * 3f) * DEG * env;
    }

    // ==================== INTERACTIVE LAP CUDDLE, BEHIND TEASE & DAILY ANIMATIONS ====================

    /** Curled warmly sitting in the player's lap: soft breathing, hands resting gently on lap/chest, looking affectionately up! */
    private void animLapNestle(float t, float env, float age) {
        float breath = MathHelper.sin(age * 0.10f);
        this.body.pitch += (-6f + breath * 1.5f) * DEG * env;
        this.body.roll  += (5f + breath * 2.0f) * DEG * env;
        this.head.pitch += (-14f + breath * 2.0f) * DEG * env;
        this.head.roll  += (12f + breath * 2.5f) * DEG * env;
        blendRightArm((-52f + breath * 3f) * DEG, 26f * DEG, 10f * DEG, env);
        blendLeftArm((-56f - breath * 3f) * DEG, -24f * DEG, -10f * DEG, env);
        this.rightLeg.pitch = (-80f + breath * 2.5f) * DEG;
        this.leftLeg.pitch  = (-74f - breath * 2.5f) * DEG;
    }

    /** Blissful lap headpat response: leans warmly into your palm rubbing head gently + happy little dangling foot kicks! */
    private void animLapHeadpat(float t, float env, float age) {
        float purr = MathHelper.sin(t * (float) Math.PI * 4.0f);
        float kick = MathHelper.sin(age * 0.28f);
        this.body.pitch += -4f * DEG * env;
        this.body.roll  += purr * 6.5f * DEG * env;
        this.head.pitch += (-10f + Math.abs(purr) * 5f) * DEG * env;
        this.head.roll  += purr * 18f * DEG * env;
        blendRightArm((-74f - Math.abs(purr) * 8f) * DEG, 34f * DEG, 8f * DEG, env);
        blendLeftArm((-74f - Math.abs(purr) * 8f) * DEG, -34f * DEG, -8f * DEG, env);
        this.rightLeg.pitch = (-78f + kick * 10f) * DEG;
        this.leftLeg.pitch  = (-76f - kick * 10f) * DEG;
    }

    /** Playful laughing tickle squirm in your lap: curls inward defending ribs/waist, wiggling shoulders &amp; kicking giggling feet! */
    private void animLapTickle(float t, float env, float age) {
        float wiggle = MathHelper.sin(t * (float) Math.PI * 9.0f);
        float kick   = MathHelper.sin(t * (float) Math.PI * 10.0f);
        this.body.pitch += (14f + Math.abs(wiggle) * 4f) * DEG * env;
        this.body.roll  += wiggle * 13f * DEG * env;
        this.body.yaw   += wiggle * 11f * DEG * env;
        this.head.pitch += (8f + Math.abs(wiggle) * 6f) * DEG * env;
        this.head.roll  += -wiggle * 16f * DEG * env;
        // Both arms clutch defensively across waist/ribs while squirming & giggling!
        blendRightArm((-58f + wiggle * 14f) * DEG, (44f + wiggle * 8f) * DEG, (-10f + wiggle * 12f) * DEG, env);
        blendLeftArm((-58f - wiggle * 14f) * DEG, (-44f + wiggle * 8f) * DEG, (10f + wiggle * 12f) * DEG, env);
        this.rightLeg.pitch = (-72f + kick * 18f) * DEG;
        this.leftLeg.pitch  = (-72f - kick * 18f) * DEG;
    }

    /** Startled jump from behind-the-back shoulder poke -> whips around puffing cheeks &amp; playfully shaking fist! */
    private void animBehindPokeStartle(float t, float env) {
        if (t < 0.30f) {
            float j = MathHelper.sin((t / 0.30f) * (float) Math.PI);
            // Surprised little jolt + hands flying up defensively near shoulders!
            blendRightArm((-118f - j * 14f) * DEG, 18f * DEG, (28f + j * 18f) * DEG, env);
            blendLeftArm((-118f - j * 14f) * DEG, -18f * DEG, (-28f - j * 18f) * DEG, env);
            this.body.pitch -= 7f * j * DEG * env;
            this.head.roll  += 12f * j * DEG * env;
        } else {
            // Faces you pouting & playfully shaking her right hand at you!
            float scold = MathHelper.sin(((t - 0.30f) / 0.70f) * (float) Math.PI * 4.0f);
            blendLeftArm(18f * DEG, -20f * DEG, -42f * DEG, env);
            blendRightArm((-92f + scold * 16f) * DEG, (10f + scold * 8f) * DEG, 12f * DEG, env);
            this.body.pitch += 6f * DEG * env;
            this.head.yaw   += scold * 10f * DEG * env;
            this.head.roll  -= 8f * DEG * env;
        }
    }

    /** Caught in a gentle hug from behind: freezes shyly -> turns face affectionately over shoulder &amp; rests hands over yours! */
    private void animBehindHugShy(float t, float env, float age) {
        float breath = MathHelper.sin(age * 0.14f);
        if (t < 0.24f) {
            float a = easeOutCubic(t / 0.24f);
            blendRightArm(-62f * a * DEG, 32f * a * DEG, 8f * DEG, env);
            blendLeftArm(-62f * a * DEG, -32f * a * DEG, -8f * DEG, env);
            this.body.pitch -= 4f * a * DEG * env;
        } else {
            float u = easeInOutSine(MathHelper.clamp((t - 0.24f) / 0.30f, 0f, 1f));
            // Hands gently folded over yours at her waist, leaning slightly back while looking affectionately over shoulder!
            blendRightArm((-52f + breath * 2.5f) * DEG, 36f * DEG, 6f * DEG, env);
            blendLeftArm((-52f - breath * 2.5f) * DEG, -36f * DEG, -6f * DEG, env);
            this.body.pitch += (-7f + breath * 1.5f) * DEG * env;
            this.head.yaw   += (36f * u) * DEG * env;
            this.head.roll  += (14f + breath * 2f) * DEG * env;
        }
    }

    /** Intimate ear-whisper: leans subtly forward-sideways cupping right hand near cheek whispering a secret! */
    private void animGazeWhisper(float t, float env) {
        float hold = MathHelper.sin(MathHelper.clamp(t, 0f, 1f) * (float) Math.PI);
        blendRightArm((-106f - hold * 6f) * DEG, 34f * DEG, 8f * DEG, env);
        blendLeftArm(-38f * DEG, -14f * DEG, -14f * DEG, env * 0.85f);
        this.body.pitch += (11f + hold * 4f) * DEG * env;
        this.body.yaw   -= 10f * DEG * env;
        this.head.roll  += (14f + hold * 3f) * DEG * env;
        this.head.yaw   += 10f * DEG * env;
    }

    /** Shakes raindrops playfully off her sleeves &amp; hair after stepping under shelter! */
    private void animRainShake(float t, float env) {
        float shake = MathHelper.sin(t * (float) Math.PI * 7.0f);
        blendRightArm((-56f + shake * 18f) * DEG, -8f * DEG, (28f + shake * 14f) * DEG, env);
        blendLeftArm((-56f - shake * 18f) * DEG, 8f * DEG, (-28f + shake * 14f) * DEG, env);
        this.head.roll += shake * 12f * DEG * env;
        this.body.roll += shake * 4f * DEG * env;
    }

    /** Serene midnight/campfire stargazing: gazes peacefully skyward pointing gently up at the stars! */
    private void animStargazePoint(float t, float env, float age) {
        float drift = MathHelper.sin(age * 0.08f);
        blendRightArm((-136f + drift * 4f) * DEG, (-10f + drift * 5f) * DEG, 12f * DEG, env);
        blendLeftArm(-44f * DEG, 20f * DEG, -12f * DEG, env * 0.85f);
        this.body.pitch -= 6f * DEG * env;
        this.head.pitch -= 22f * DEG * env;
        this.head.roll  += (7f + drift * 2f) * DEG * env;
    }

    /** Caring meal handoff: holds warm food eagerly forward in both hands leaning softly toward you! */
    private void animFeedCare(float t, float env) {
        float offer = MathHelper.sin(MathHelper.clamp(t, 0f, 1f) * (float) Math.PI);
        blendRightArm((-74f - offer * 10f) * DEG, 22f * DEG, 6f * DEG, env);
        blendLeftArm((-74f - offer * 10f) * DEG, -22f * DEG, -6f * DEG, env);
        this.body.pitch += (7f + offer * 3f) * DEG * env;
        this.head.roll  += 10f * DEG * env;
    }

    // ==================== COZY HOME & GIRLFRIEND IDLE LIVING ANIMATIONS ====================

    /** Natural relaxed sitting on the bed edge: hands resting lightly on the mattress beside her hips, calm breathing sway! */
    private void animBedEdgeSit(float env, float age) {
        float sway = MathHelper.sin(age * 0.075f);
        float breath = MathHelper.sin(age * 0.12f);
        // Hands resting gently on the mattress edge beside her hips (natural propped-up bedside posture!)
        blendRightArm((10f + breath * 1.5f) * DEG, -8f * DEG, (15f + sway * 1.8f) * DEG, env);
        blendLeftArm((10f - breath * 1.5f) * DEG, 8f * DEG, (-15f + sway * 1.8f) * DEG, env);
        this.body.pitch += (2.5f + breath * 1.0f) * DEG * env;
        this.body.roll  += sway * 2.4f * DEG * env;
        this.head.roll  += (4f - sway * 3.5f) * DEG * env;
    }

    /** Sitting on the bed edge reading her floating Grimoire hovered right in front of her knees! */
    private void animBedEdgeSitRead(float env, float age) {
        float breath = MathHelper.sin(age * 0.08f);
        // Smooth calm right-hand page turn once every ~4s (zero snappy jerk!)
        float phase = (age % 80f) / 80f;
        float turnWave = (phase > 0.72f) ? MathHelper.sin(((phase - 0.72f) / 0.28f) * (float) Math.PI) : 0f;
        blendLeftArm((-44f + breath * 1.5f) * DEG, 18f * DEG, -8f * DEG, env);
        blendRightArm((-48f - turnWave * 14f) * DEG, (20f - turnWave * 22f) * DEG, (6f + turnWave * 8f) * DEG, env);
        this.body.pitch += (4.5f + breath * 0.9f) * DEG * env;
        // Override head yaw/pitch cleanly so eyes lock directly onto the open floating pages!
        this.head.yaw   = MathHelper.lerp(env, this.head.yaw, 0.0f);
        this.head.pitch = MathHelper.lerp(env, this.head.pitch, (26f + breath * 1.0f) * DEG);
        this.head.roll  = MathHelper.lerp(env, this.head.roll, (MathHelper.sin(age * 0.05f) * 2.4f - turnWave * 1.8f) * DEG);
    }

    /** Adorable startled cheek-poke reaction while sitting on the bed edge: clutches cheek &amp; pouts waving hand! */
    private void animBedEdgeSitPoke(float t, float env) {
        float recoil = MathHelper.sin(MathHelper.clamp(t / 0.35f, 0f, 1f) * (float) Math.PI);
        float wave = MathHelper.sin(t * (float) Math.PI * 5.0f);
        blendRightArm(-94f * DEG, 32f * DEG, 12f * DEG, env);
        blendLeftArm((-60f + wave * 12f) * DEG, -10f * DEG, (-16f - wave * 10f) * DEG, env);
        this.body.pitch -= (5f * recoil) * DEG * env;
        this.head.roll  += (12f - recoil * 5f) * DEG * env;
        this.head.yaw   += wave * 6f * DEG * env;
    }

    /** Casual standing Grimoire reading anywhere: calm eyes locked straight onto the floating pages with smooth page turns! */
    private void animIdleReadTurn(float env, float age) {
        float breath = MathHelper.sin(age * 0.075f);
        float phase = (age % 78f) / 78f;
        float turn = (phase > 0.72f) ? MathHelper.sin(((phase - 0.72f) / 0.28f) * (float) Math.PI) : 0f;
        // Relaxed arms framed below eye-line so nothing blocks her face or clips the open book
        blendLeftArm((-52f + breath * 1.6f) * DEG, 18f * DEG, -8f * DEG, env);
        blendRightArm((-56f - turn * 15f) * DEG, (20f - turn * 24f) * DEG, (6f + turn * 9f) * DEG, env);
        this.body.pitch += (3.5f + breath * 0.8f) * DEG * env;
        this.body.roll  += MathHelper.sin(age * 0.045f) * 1.4f * DEG * env;
        // Lock head gaze cleanly straight forward & gently down right onto the floating open book!
        this.head.yaw   = MathHelper.lerp(env, this.head.yaw, 0.0f);
        this.head.pitch = MathHelper.lerp(env, this.head.pitch, (28f + breath * 1.0f) * DEG);
        this.head.roll  = MathHelper.lerp(env, this.head.roll, (MathHelper.sin(age * 0.05f) * 2.8f - turn * 2.0f) * DEG);
    }

    /** Cozy fireplace/furnace/campfire hand-warming: crouching gently rubbing both warm palms near the glow! */
    private void animWarmHands(float env, float age) {
        float rub = MathHelper.sin(age * 0.24f);
        float breath = MathHelper.sin(age * 0.11f);
        blendRightArm((-74f + rub * 6f) * DEG, (28f - rub * 5f) * DEG, 6f * DEG, env);
        blendLeftArm((-74f - rub * 6f) * DEG, (-28f - rub * 5f) * DEG, -6f * DEG, env);
        this.body.pitch += (13f + breath * 1.6f) * DEG * env;
        this.head.pitch += (8f + breath * 1.5f) * DEG * env;
        this.head.roll  += MathHelper.sin(age * 0.07f) * 6f * DEG * env;
    }

    /** Dreamy window daydreaming: leaning softly forward resting hands on windowsill watching clouds/rain! */
    private void animWindowGaze(float env, float age) {
        float drift = MathHelper.sin(age * 0.06f);
        float breath = MathHelper.sin(age * 0.10f);
        blendRightArm(-46f * DEG, 12f * DEG, 8f * DEG, env);
        blendLeftArm(-46f * DEG, -12f * DEG, -8f * DEG, env);
        this.body.pitch += (9f + breath * 1.4f) * DEG * env;
        this.head.yaw   += drift * 16f * DEG * env;
        this.head.roll  += (9f + drift * 4f) * DEG * env;
        this.head.pitch -= 4f * DEG * env;
    }

    /** Cute crouching flower-sniffing: cups hands gently near the bloom and leans in happily to smell it! */
    private void animSmellFlower(float env, float age) {
        float sniff = MathHelper.sin(age * 0.14f);
        blendRightArm((-64f - sniff * 5f) * DEG, 20f * DEG, 8f * DEG, env);
        blendLeftArm((-64f - sniff * 5f) * DEG, -20f * DEG, -8f * DEG, env);
        this.body.pitch += (16f + sniff * 3f) * DEG * env;
        this.head.pitch += (18f + sniff * 4f) * DEG * env;
        this.head.roll  += (8f + MathHelper.sin(age * 0.09f) * 4f) * DEG * env;
    }

    /** Sitting on a stair/chair/sofa gently propping hands beside hips while swaying &amp; humming! */
    private void animBenchSwing(float env, float age) {
        float sway = MathHelper.sin(age * 0.085f);
        blendRightArm(10f * DEG, -10f * DEG, (16f + sway * 2f) * DEG, env);
        blendLeftArm(10f * DEG, 10f * DEG, (-16f + sway * 2f) * DEG, env);
        this.body.roll += sway * 4.2f * DEG * env;
        this.head.roll -= sway * 5.5f * DEG * env;
        this.head.yaw  += MathHelper.sin(age * 0.05f) * 14f * DEG * env;
    }

    // ==================== WUTHERING WAVES COMBAT SKILLS ====================

    /** Intro Skill (变奏登场 ·「晨星变奏」): Poised sweeping arrival flourish with crisp wrist open &amp; slight lean! */
    private void animIntroStarfall(float t, float env) {
        float snap = ElaraCurves.eval(ElaraCurves.BlendOption.WHIP_SNAP, t);
        blendRightArm(MathHelper.lerp(snap, -124f, -68f) * DEG, MathHelper.lerp(snap, 28f, -44f) * DEG, MathHelper.lerp(snap, 10f, 54f) * DEG, env);
        blendLeftArm(MathHelper.lerp(snap, -42f, -58f) * DEG, MathHelper.lerp(snap, -10f, 26f) * DEG, MathHelper.lerp(snap, -16f, -32f) * DEG, env);
        this.body.yaw   += MathHelper.lerp(snap, -22f, 18f) * DEG * env;
        this.body.pitch += MathHelper.lerp(snap, 10f, -3f) * DEG * env;
        this.head.roll  += 6f * MathHelper.sin(t * (float) Math.PI) * DEG * env;
    }

    /** Form 1 Skill 4 (折光星镜 — Phoebe): Draws an octagonal prism frame in front -> crisp twin-palm snap outward! */
    private void animF1PrismMirror(float t, float env) {
        if (t < 0.42f) {
            float frame = easeOutCubic(t / 0.42f);
            blendRightArm(MathHelper.lerp(frame, -44f, -94f) * DEG, MathHelper.lerp(frame, 10f, 24f) * DEG, MathHelper.lerp(frame, 8f, 26f) * DEG, env);
            blendLeftArm(MathHelper.lerp(frame, -44f, -94f) * DEG, MathHelper.lerp(frame, -10f, -24f) * DEG, MathHelper.lerp(frame, -8f, -26f) * DEG, env);
            this.body.pitch -= 4f * frame * DEG * env;
            this.head.roll  += 5f * frame * DEG * env;
        } else {
            float snap = ElaraCurves.eval(ElaraCurves.BlendOption.BACK_OUT, MathHelper.clamp((t - 0.42f) / 0.48f, 0f, 1f));
            blendRightArm(MathHelper.lerp(snap, -94f, -78f) * DEG, MathHelper.lerp(snap, 24f, -48f) * DEG, MathHelper.lerp(snap, 26f, 52f) * DEG, env);
            blendLeftArm(MathHelper.lerp(snap, -94f, -78f) * DEG, MathHelper.lerp(snap, -24f, 48f) * DEG, MathHelper.lerp(snap, -26f, -52f) * DEG, env);
            this.body.pitch += MathHelper.lerp(snap, -4f, 6f) * DEG * env;
        }
    }

    /** Form 1 Skill 5 (星蝶徊光 — Shorekeeper): Graceful curved conductor arc releasing fluttering starlight butterflies! */
    private void animF1ButterflyWaltz(float t, float env) {
        float flow = ElaraCurves.eval(ElaraCurves.BlendOption.CUBIC_IN_OUT, t);
        float arc = MathHelper.sin(t * (float) Math.PI);
        blendRightArm(MathHelper.lerp(flow, -36f, -126f) * DEG, MathHelper.lerp(flow, 32f, -38f) * DEG, MathHelper.lerp(flow, 8f, 44f) * DEG, env);
        blendLeftArm(MathHelper.lerp(flow, -68f, -44f) * DEG, MathHelper.lerp(flow, -18f, 22f) * DEG, MathHelper.lerp(flow, -18f, -42f) * DEG, env);
        this.body.yaw   += MathHelper.lerp(flow, -18f, 20f) * DEG * env;
        this.body.roll  += arc * 7f * DEG * env;
        this.body.pitch -= arc * 5f * DEG * env;
        this.head.roll  -= arc * 8f * DEG * env;
    }

    /** Form 1 Full-Forte (满回路·星枢裁决): Gathers starlight to heart -> decisive double-hand beam release! */
    private void animF1HeavyForte(float t, float env) {
        if (t < 0.36f) {
            float gather = easeOutCubic(t / 0.36f);
            blendRightArm(MathHelper.lerp(gather, -40f, -112f) * DEG, MathHelper.lerp(gather, 10f, 34f) * DEG, 12f * DEG, env);
            blendLeftArm(MathHelper.lerp(gather, -40f, -112f) * DEG, MathHelper.lerp(gather, -10f, -34f) * DEG, -12f * DEG, env);
            this.body.pitch -= 7f * gather * DEG * env;
        } else {
            float fire = ElaraCurves.eval(ElaraCurves.BlendOption.EXP_OUT, MathHelper.clamp((t - 0.36f) / 0.56f, 0f, 1f));
            blendRightArm(MathHelper.lerp(fire, -112f, -88f) * DEG, MathHelper.lerp(fire, 34f, -12f) * DEG, MathHelper.lerp(fire, 12f, 24f) * DEG, env);
            blendLeftArm(MathHelper.lerp(fire, -112f, -88f) * DEG, MathHelper.lerp(fire, -34f, 12f) * DEG, MathHelper.lerp(fire, -12f, -24f) * DEG, env);
            this.body.pitch += MathHelper.lerp(fire, -7f, 8f) * DEG * env;
            blendLegs(-12f * fire * DEG, 16f * fire * DEG, env * 0.65f);
        }
    }

    /** Form 2 Skill F (裂穹星斩 — Jinhsi × Cartethyia): Twin lightning cross-cuts -> poised sovereign finger-snap detonation! */
    private void animF2DimensionRift(float t, float env) {
        if (t < 0.32f) {
            float s1 = ElaraCurves.eval(ElaraCurves.BlendOption.WHIP_SNAP, t / 0.32f);
            blendRightArm(MathHelper.lerp(s1, -152f, -20f) * DEG, MathHelper.lerp(s1, -36f, 52f) * DEG, MathHelper.lerp(s1, 40f, -12f) * DEG, env);
            blendLeftArm(-26f * DEG, 14f * DEG, -52f * DEG, env);
            this.body.yaw  += MathHelper.lerp(s1, -32f, 30f) * DEG * env;
            this.body.roll += 9f * MathHelper.sin((t / 0.32f) * (float) Math.PI) * DEG * env;
        } else if (t < 0.64f) {
            float s2 = ElaraCurves.eval(ElaraCurves.BlendOption.WHIP_SNAP, (t - 0.32f) / 0.32f);
            blendRightArm(-36f * DEG, -24f * DEG, 56f * DEG, env);
            blendLeftArm(MathHelper.lerp(s2, -148f, -18f) * DEG, MathHelper.lerp(s2, 36f, -52f) * DEG, MathHelper.lerp(s2, -40f, 14f) * DEG, env);
            this.body.yaw  += MathHelper.lerp(s2, 30f, -30f) * DEG * env;
            this.body.roll -= 9f * MathHelper.sin(((t - 0.32f) / 0.32f) * (float) Math.PI) * DEG * env;
        } else {
            // Poised sovereign snap detonating all 3 spatial rifts at once!
            float snap = ElaraCurves.eval(ElaraCurves.BlendOption.BACK_OUT, MathHelper.clamp((t - 0.64f) / 0.30f, 0f, 1f));
            blendRightArm(MathHelper.lerp(snap, -36f, -118f) * DEG, MathHelper.lerp(snap, -24f, -12f) * DEG, MathHelper.lerp(snap, 56f, 22f) * DEG, env);
            blendLeftArm(MathHelper.lerp(snap, -18f, -30f) * DEG, 22f * DEG, -58f * DEG, env);
            this.body.yaw   += MathHelper.lerp(snap, -30f, 12f) * DEG * env;
            this.body.pitch -= 6f * snap * DEG * env;
            this.head.roll  += 10f * snap * DEG * env;
        }
        blendLegs(10f * DEG, 34f * DEG, env * 0.85f);
    }

    /** Form 2 Resonance Liberation (星海终末域 — Shorekeeper × Jinhsi): Serene Zero-G ascension -> sweeping sovereign decree! */
    private void animF2StarDomain(float t, float env) {
        if (t < 0.44f) {
            float rise = easeOutCubic(t / 0.44f);
            blendRightArm(MathHelper.lerp(rise, -30f, -142f) * DEG, -26f * rise * DEG, MathHelper.lerp(rise, 24f, 64f) * DEG, env);
            blendLeftArm(MathHelper.lerp(rise, -30f, -138f) * DEG, 26f * rise * DEG, MathHelper.lerp(rise, -24f, -64f) * DEG, env);
            this.body.pitch -= 12f * rise * DEG * env;
            this.head.pitch -= 16f * rise * DEG * env;
            blendLegs(6f * rise * DEG, 38f * rise * DEG, env * 0.9f);
        } else {
            float decree = ElaraCurves.eval(ElaraCurves.BlendOption.WHIP_SNAP, MathHelper.clamp((t - 0.44f) / 0.50f, 0f, 1f));
            blendRightArm(MathHelper.lerp(decree, -142f, -48f) * DEG, MathHelper.lerp(decree, -26f, 26f) * DEG, MathHelper.lerp(decree, 64f, 22f) * DEG, env);
            blendLeftArm(MathHelper.lerp(decree, -138f, -72f) * DEG, MathHelper.lerp(decree, 26f, -32f) * DEG, MathHelper.lerp(decree, -64f, -52f) * DEG, env);
            this.body.yaw   += MathHelper.lerp(decree, -18f, 24f) * DEG * env;
            this.body.pitch += MathHelper.lerp(decree, -12f, 12f) * DEG * env;
            blendLegs(-8f * decree * DEG, 24f * decree * DEG, env * 0.8f);
        }
    }

    /** Form 2 Skill G (陨星裂地斩): High aerial tuck -> ferocious vertical plunge strike slamming the earth! */
    private void animF2PlungeBreaker(float t, float env) {
        if (t < 0.30f) {
            float tuck = easeOutCubic(t / 0.30f);
            blendRightArm(MathHelper.lerp(tuck, -40f, -168f) * DEG, 12f * tuck * DEG, 22f * tuck * DEG, env);
            blendLeftArm(MathHelper.lerp(tuck, -40f, -164f) * DEG, -12f * tuck * DEG, -22f * tuck * DEG, env);
            this.body.pitch -= 12f * tuck * DEG * env;
            blendLegs(-28f * tuck * DEG, 24f * tuck * DEG, env * 0.85f);
        } else {
            float dive = ElaraCurves.eval(ElaraCurves.BlendOption.BACK_OUT, MathHelper.clamp((t - 0.30f) / 0.45f, 0f, 1f));
            blendRightArm(MathHelper.lerp(dive, -168f, -18f) * DEG, MathHelper.lerp(dive, 12f, 24f) * DEG, MathHelper.lerp(dive, 22f, 34f) * DEG, env);
            blendLeftArm(MathHelper.lerp(dive, -164f, -18f) * DEG, MathHelper.lerp(dive, -12f, -24f) * DEG, MathHelper.lerp(dive, -22f, -34f) * DEG, env);
            this.body.pitch += MathHelper.lerp(dive, -12f, 18f) * DEG * env;
            blendLegs(-18f * dive * DEG, 22f * dive * DEG, env * 0.85f);
        }
    }

    // ==================== WUTHERING WAVES SHOWPIECE IDLE ANIMATIONS ====================

    /** Idle 1 (指尖栖蝶 — Shorekeeper): Gently lifts palm to let a 3D Starlight Butterfly perch &amp; follows it with her eyes! */
    private void animIdleButterflyPerch(float t, float env, float age) {
        float hover = MathHelper.sin(age * 0.14f);
        if (t < 0.25f) {
            float a = easeOutCubic(t / 0.25f);
            blendRightArm(MathHelper.lerp(a, -14f, -84f) * DEG, MathHelper.lerp(a, 0f, 18f) * DEG, MathHelper.lerp(a, 8f, 16f) * DEG, env);
            blendLeftArm(-22f * a * DEG, -14f * a * DEG, -12f * a * DEG, env);
            this.head.pitch += 6f * a * DEG * env;
            this.head.roll  += 10f * a * DEG * env;
        } else if (t < 0.78f) {
            float watch = MathHelper.sin(((t - 0.25f) / 0.53f) * (float) Math.PI * 2.0f);
            blendRightArm((-84f + hover * 3.5f) * DEG, (18f + watch * 8f) * DEG, (16f + hover * 2f) * DEG, env);
            blendLeftArm((-24f - hover * 2f) * DEG, -16f * DEG, -14f * DEG, env);
            this.body.roll  += watch * 2.8f * DEG * env;
            this.head.yaw   += (-8f + watch * 10f) * DEG * env;
            this.head.pitch += (5f - Math.abs(watch) * 4f) * DEG * env;
            this.head.roll  += (11f + watch * 4f) * DEG * env;
        } else {
            // Soft upward gaze & farewell wave as butterfly ascends into the sky!
            float bye = easeOutCubic((t - 0.78f) / 0.22f);
            blendRightArm(MathHelper.lerp(bye, -84f, -112f) * DEG, MathHelper.lerp(bye, 18f, -10f) * DEG, 20f * DEG, env);
            blendLeftArm(-18f * DEG, -12f * DEG, -12f * DEG, env);
            this.head.pitch += MathHelper.lerp(bye, 5f, -14f) * DEG * env;
            this.head.roll  += MathHelper.lerp(bye, 11f, 4f) * DEG * env;
        }
    }

    /** Idle 2 (掌心星轨 — Shorekeeper/Phoebe): Cups palms together -> slowly unfurls a rotating miniature Astrolabe! */
    private void animIdleAstrolabeWeave(float t, float env, float age) {
        float breath = MathHelper.sin(age * 0.11f);
        if (t < 0.34f) {
            float open = easeInOutSine(t / 0.34f);
            blendRightArm(MathHelper.lerp(open, -44f, -72f) * DEG, MathHelper.lerp(open, 28f, -14f) * DEG, MathHelper.lerp(open, 4f, 28f) * DEG, env);
            blendLeftArm(MathHelper.lerp(open, -44f, -72f) * DEG, MathHelper.lerp(open, -28f, 14f) * DEG, MathHelper.lerp(open, -4f, -28f) * DEG, env);
            this.head.pitch += 10f * open * DEG * env;
        } else {
            float spin = MathHelper.sin(((t - 0.34f) / 0.66f) * (float) Math.PI * 2.0f);
            blendRightArm((-72f + spin * 10f) * DEG, (-14f + spin * 16f) * DEG, (28f + breath * 3f) * DEG, env);
            blendLeftArm((-72f - spin * 8f) * DEG, (14f - spin * 12f) * DEG, (-28f - breath * 3f) * DEG, env);
            this.body.yaw   += spin * 7f * DEG * env;
            this.head.pitch += (10f + breath * 2f) * DEG * env;
            this.head.roll  += (6f + spin * 5f) * DEG * env;
        }
    }

    /** Idle 3 (星键轻奏 — Shorekeeper): Gracefully plays invisible floating starlight piano keys in mid-air! */
    private void animIdlePianoAir(float t, float env, float age) {
        float rTap = MathHelper.sin(age * 0.42f);
        float lTap = MathHelper.sin(age * 0.42f + 1.9f);
        float sway = MathHelper.sin(age * 0.11f);
        blendRightArm((-64f + rTap * 8f) * DEG, (10f + sway * 12f) * DEG, (10f + rTap * 5f) * DEG, env);
        blendLeftArm((-64f + lTap * 8f) * DEG, (-10f + sway * 12f) * DEG, (-10f - lTap * 5f) * DEG, env);
        this.body.roll  += sway * 4.5f * DEG * env;
        this.body.pitch += (4f + Math.abs(sway) * 2f) * DEG * env;
        this.head.roll  += (-sway * 8f) * DEG * env;
        this.head.pitch += (10f + MathHelper.sin(age * 0.21f) * 3f) * DEG * env;
    }

    /** Idle 4 (折光戏法 — Phoebe): Playfully frames &amp; rotates a tiny light prism between both palms! */
    private void animIdlePrismPlay(float t, float env, float age) {
        float tilt = MathHelper.sin(t * (float) Math.PI * 2.0f);
        blendRightArm((-82f + tilt * 12f) * DEG, (20f - tilt * 10f) * DEG, (14f + tilt * 8f) * DEG, env);
        blendLeftArm((-82f - tilt * 12f) * DEG, (-20f - tilt * 10f) * DEG, (-14f + tilt * 8f) * DEG, env);
        this.body.roll  += tilt * 4.5f * DEG * env;
        this.head.roll  += (10f + tilt * 10f) * DEG * env;
        this.head.pitch += 8f * DEG * env;
    }

    /** Idle 5 (轻踏星辉 — Jinhsi/Carlotta): One hand poised behind back, right palm gently catches falling starlight -> brings to heart! */
    private void animIdleStarCatch(float t, float env, float age) {
        if (t < 0.56f) {
            float reach = easeInOutSine(t / 0.56f);
            blendRightArm(MathHelper.lerp(reach, -24f, -132f) * DEG, MathHelper.lerp(reach, 0f, -10f) * DEG, 18f * reach * DEG, env);
            blendLeftArm(18f * reach * DEG, -18f * reach * DEG, -14f * reach * DEG, env);
            this.body.pitch -= 5f * reach * DEG * env;
            this.head.pitch -= 16f * reach * DEG * env;
            this.head.roll  += 8f * reach * DEG * env;
        } else {
            float hold = easeInOutSine((t - 0.56f) / 0.44f);
            blendRightArm(MathHelper.lerp(hold, -132f, -66f) * DEG, MathHelper.lerp(hold, -10f, 34f) * DEG, MathHelper.lerp(hold, 18f, 8f) * DEG, env);
            blendLeftArm(16f * DEG, -16f * DEG, -12f * DEG, env);
            this.body.pitch += MathHelper.lerp(hold, -5f, 3f) * DEG * env;
            this.head.pitch += MathHelper.lerp(hold, -16f, 6f) * DEG * env;
            this.head.roll  += MathHelper.lerp(hold, 8f, -6f) * DEG * env;
        }
    }

    /** Idle 6 (拂发听风 — Wuthering Waves maiden idle): Raises hand gracefully to tuck stray hair behind her ear in the breeze! */
    private void animIdleHairBreeze(float t, float env) {
        if (t < 0.35f) {
            float lift = easeOutCubic(t / 0.35f);
            blendRightArm(MathHelper.lerp(lift, -18f, -118f) * DEG, MathHelper.lerp(lift, 0f, 22f) * DEG, MathHelper.lerp(lift, 6f, 20f) * DEG, env);
            blendLeftArm(-14f * lift * DEG, -8f * DEG, -10f * DEG, env * 0.8f);
            this.head.roll  += 11f * lift * DEG * env;
            this.head.yaw   -= 8f * lift * DEG * env;
        } else if (t < 0.72f) {
            float brush = MathHelper.sin(((t - 0.35f) / 0.37f) * (float) Math.PI);
            blendRightArm((-118f - brush * 8f) * DEG, (22f - brush * 14f) * DEG, (20f + brush * 10f) * DEG, env);
            blendLeftArm(-14f * DEG, -8f * DEG, -10f * DEG, env * 0.8f);
            this.head.roll  += (11f + brush * 5f) * DEG * env;
            this.head.yaw   -= (8f - brush * 6f) * DEG * env;
        } else {
            float rel = easeOutCubic((t - 0.72f) / 0.28f);
            blendRightArm(MathHelper.lerp(rel, -118f, -18f) * DEG, MathHelper.lerp(rel, 22f, 0f) * DEG, MathHelper.lerp(rel, 20f, 6f) * DEG, env);
            this.head.roll  += MathHelper.lerp(rel, 11f, 0f) * DEG * env;
        }
    }

    /** Idle 7 (轻哼摇曳): Soft rhythmic swaying melody idle with gentle head-bobs &amp; relaxed clasped wrists! */
    private void animIdleHumSway(float env, float age) {
        float sway = MathHelper.sin(age * 0.13f);
        float bob = Math.abs(MathHelper.sin(age * 0.26f));
        blendRightArm((-34f - bob * 4f) * DEG, 22f * DEG, (10f + sway * 5f) * DEG, env);
        blendLeftArm((-34f - bob * 4f) * DEG, -22f * DEG, (-10f + sway * 5f) * DEG, env);
        this.body.roll  += sway * 5.0f * DEG * env;
        this.head.roll  -= sway * 9.0f * DEG * env;
        this.head.pitch += (bob * 4.5f - 2f) * DEG * env;
    }

    /** Idle 8 (二形态·星穹静浮 — Form 2 Floating Sovereign Meditation): Weightless asymmetric hover with poised open palms! */
    private void animIdleF2Meditate(float env, float age) {
        float breath = MathHelper.sin(age * 0.09f);
        float sway = MathHelper.sin(age * 0.06f);
        blendRightArm((-36f + breath * 5f) * DEG, -14f * DEG, (44f + sway * 5f) * DEG, env);
        blendLeftArm((-36f - breath * 5f) * DEG, 14f * DEG, (-44f + sway * 5f) * DEG, env);
        this.body.pitch -= (4f + breath * 1.5f) * DEG * env;
        this.body.roll  += sway * 3.2f * DEG * env;
        this.head.pitch += (-6f + breath * 2f) * DEG * env;
        this.head.roll  += sway * 5f * DEG * env;
        blendLegs((-22f + breath * 3f) * DEG, (24f - breath * 3f) * DEG, env * 0.85f);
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
