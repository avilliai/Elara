package xyz.apollodorus.elara.entity;

import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BedPart;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.ai.MemoryStore;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.combat.ElaraCombatEngine;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.work.WorkUtil;
import xyz.apollodorus.elara.net.CinematicPayload;
import xyz.apollodorus.elara.net.InteractPromptPayload;
import xyz.apollodorus.elara.platform.ElaraPlatform;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Immersion &amp; Galgame-Style Intimate Companion Interaction Director (always active, zero combat interference!):
 * <ul>
 *   <li><b>Underwater Oxygen Rescue Kiss (ZERO CD!)</b>: swims face-to-face when owner's air drops low underwater,
 *       triggers smooth 2077-style first-person close-up + embrace/kiss animation, refills 100% air + Water Breathing!</li>
 *   <li><b>Goodnight Kiss + Side-by-Side Bed Cuddle + Morning Random Breakfast</b>: when owner lies in bed, leans over
 *       for a tender goodnight kiss, curls up peacefully beside you visible in 1st person, then wakes up stretching and
 *       hands you a random cozy breakfast!</li>
 *   <li><b>Nighttime Home Bedtime Hand-Hold Invitation</b>: small organic chance at night near Home to walk up, extend
 *       her hand shyly, and lead you hand-in-hand straight to bed when you take her hand!</li>
 *   <li><b>Treasure / Chest Discovery Hand-Hold Lead</b>: when noticing an unopened chest away from home, runs back in
 *       front of you extending her hand; right-click to hold hands and let her lead you excitedly right to the chest!</li>
 *   <li><b>Living Galgame Micro-Animations</b>: affectionate stare-back head-tilt, thunderstorm startle lean-in, crafting
 *       tiptoe peek, reunion wave, Form 1 floating Grimoire reading, hands-behind-back sway, and happy gift clasp!</li>
 * </ul>
 */
public final class CompanionImmersionManager {
    private CompanionImmersionManager() {}

    public enum Scene {
        NONE,
        UNDERWATER_KISS,
        GOODNIGHT_KISS,
        BED_CUDDLE,
        OFFER_HAND_BED,
        OFFER_HAND_CHEST,
        HOLD_HAND_BED,
        HOLD_HAND_CHEST,
        // Mutual Eye-Contact Galgame Scenes (require BOTH player looking at Elara AND player inside Elara's facing FOV!)
        GAZE_PULL_KISS,
        GAZE_POUT_SCOLD,
        GAZE_EMBRACE_HUG,
        GAZE_HEADPAT_ASK,
        GAZE_HEADPAT_HAPPY,
        GAZE_SHY_PEEK,
        GAZE_PLAYFUL_TWIRL,
        GAZE_DUST_BRUSH
    }

    /** Built-in cooldown between mutual-gaze reactions (24s — lively &amp; varied, never loops on continuous staring!). */
    private static final long GAZE_INTERACTION_COOLDOWN_TICKS = 480L;
    /** Temporary smooth 1-block auto-step modifier while Elara leads the player hand-in-hand (hands-free walking!). */
    private static final Identifier HAND_HOLD_STEP_ID = Identifier.of(ElaraMod.MOD_ID, "hand_hold_step");

    public static void applyHandHoldStepBoost(ServerPlayerEntity owner) {
        if (owner == null) return;
        EntityAttributeInstance step = owner.getAttributeInstance(EntityAttributes.STEP_HEIGHT);
        if (step != null && !step.hasModifier(HAND_HOLD_STEP_ID)) {
            step.addTemporaryModifier(new EntityAttributeModifier(
                HAND_HOLD_STEP_ID, 0.55, EntityAttributeModifier.Operation.ADD_VALUE));
        }
    }

    public static void removeHandHoldStepBoost(ServerPlayerEntity owner) {
        if (owner == null) return;
        EntityAttributeInstance step = owner.getAttributeInstance(EntityAttributes.STEP_HEIGHT);
        if (step != null) {
            step.removeModifier(HAND_HOLD_STEP_ID);
        }
    }

    private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();

    private static final class State {
        Scene scene = Scene.NONE;
        long sceneStartTick = 0L;
        int sceneDuration = 0;
        BlockPos targetPos = null;
        Vec3d kissDir = null;
        float cuddleYaw = 0.0f;
        boolean kissDelivered = false;
        boolean sleptTogether = false;
        boolean ownerWasSleeping = false;
        long lastBedtimeInviteDay = -1L;
        long lastBedtimeCheckTick = 0L;
        long lastChestOfferTick = Long.MIN_VALUE / 2;
        long lastIdleMicroTick = 0L;
        long lastGazeInteractionTick = Long.MIN_VALUE / 2;
        long lastThunderStartleTick = Long.MIN_VALUE / 2;
        long lastSunsetTick = Long.MIN_VALUE / 2;
        long lastPeekTick = Long.MIN_VALUE / 2;
        int ownerStareTicks = 0;
        int lookAwayTicks = 20;
        boolean requireLookAwayBeforeNextGaze = false;
        int holdHandStuckTicks = 0;
        int holdHandBridgeBlocks = 0;
        Vec3d lastHoldHandPos = null;
        final List<Scene> gazeDeck = new ArrayList<>();
        Scene lastGazeScene = Scene.NONE;
        boolean wasFarApart = false;
        boolean wasThundering = false;
        int idleCycleIndex = 0;
    }

    private static final String[] UNDERWATER_KISS_LINES = {
        "呼…憋不住了就早点说嘛，笨蛋…快继续看海底吧",
        "给、给你渡完气啦！在水下别乱逞强哦…不准一直盯着我看啦",
        "唔…还好赶上了，氧气补满咯，下次气泡快没了就喊我呀"
    };

    private static final String[] GOODNIGHT_LINES = {
        "晚安啦，今天跑了一整天辛苦咯，好好睡吧~",
        "盖好被子别踢了哦，我就睡在旁边，晚安~",
        "唔…终于能歇会儿啦，晚安，明天见~"
    };

    private static final String[] NIGHT_INVITE_LINES = {
        "天这么黑啦，我都困得睁不开眼了…牵着我，一起回屋睡觉去嘛~",
        "喂，别忙活啦，都半夜了…来，手给我，回床上去躺着嘛~"
    };

    private static final String[] CHEST_OFFER_LINES = {
        "喂喂！我刚在那边瞅见一个箱子，拉住我的手，带你过去开盲盒~",
        "发现好东西啦！那边藏了个箱子，牵着我走，我带你过去看看~"
    };

    private static final String[] GAZE_PULL_KISS_LINES = {
        "哼…谁让你一直这么盯着我看的，手给我，不准躲哦…",
        "看得这么入神…那我就主动一点咯，闭眼~"
    };

    private static final String[] GAZE_POUT_LINES = {
        "喂！别光站在那儿盯着我看呀，活儿还干不干啦？再偷懒今晚没晚饭吃哦！",
        "真是的…你这人怎么老爱发呆看我，快干正事去啦，怪让人不好意思的…",
        "哼，站着摸鱼被我抓到了吧！光看我能变出钻石来吗，笨蛋~"
    };

    private static final String[] GAZE_HUG_LINES = {
        "怎么突然这样看着我呀…是不是累了？来，抱一下充充电~",
        "好啦好啦，知道你想贴贴了，就抱一会儿哦~",
        "嗯…靠着你感觉好安心，今天也辛苦啦~"
    };

    private static final String[] GAZE_HEADPAT_ASK_LINES = {
        "唔…一直看我干嘛呀，是不是想摸摸我的头了？给、给你摸一下也不是不行啦~",
        "嘿嘿，看你盯这么久…快点摸摸我的头嘛，不然我就不起来咯~"
    };

    private static final String[] GAZE_HEADPAT_HAPPY_LINES = {
        "嘿嘿…再多摸两下嘛，你手心暖呼呼的~",
        "唔…好舒服呀，被你摸头最开心了~",
        "嗯嗯~ 奖励你今天表现很好，下次还给你摸~"
    };

    private static final String[] GAZE_SHY_PEEK_LINES = {
        "干、干嘛这么认真盯着我啊…脸都要烫起来了…",
        "别看啦别看啦！我哪有那么好看嘛…唔，偷看一眼也行…"
    };

    private static final String[] GAZE_TWIRL_LINES = {
        "嘿嘿，看我看这么久，今天的样子是不是超可爱？",
        "嗯哼？怎么一直盯着我呀，被我迷住咯？"
    };

    private static final String[] GAZE_DUST_BRUSH_LINES = {
        "别动哦，脸颊上沾了点矿洞的灰，我帮你擦掉~",
        "站好别乱晃，衣领歪啦，我给你理理平~"
    };

    private static final String[] THUNDER_LINES = {
        "呜哇！好响的雷…离你近点走可以吧",
        "吓我一跳！这雷声也太大了，靠着你走稳当点…"
    };

    private static final String[] SUNSET_LINES = {
        "今天的晚霞好好看哦，稍微歇一会儿看会儿风景嘛~",
        "太阳快落山啦，和你这样并肩站着吹吹风真舒服~"
    };

    public static void cleanup(UUID elaraUuid) {
        STATES.remove(elaraUuid);
    }

    /** True while Elara is actively running an intimate or hand-holding sequence (other mundane goals should yield!). */
    public static boolean isImmersionBusy(ElaraEntity elara) {
        if (elara == null) return false;
        State s = STATES.get(elara.getUuid());
        return s != null && s.scene != Scene.NONE;
    }

    /** True while Elara is holding the owner's hand walking toward a chest or bed. */
    public static boolean isHoldingHands(ElaraEntity elara) {
        if (elara == null) return false;
        State s = STATES.get(elara.getUuid());
        return s != null && (s.scene == Scene.HOLD_HAND_BED || s.scene == Scene.HOLD_HAND_CHEST);
    }

    /**
     * Called when the owner right-clicks Elara (non-sneaking).
     * Returns {@code true} if the right-click accepted her outstretched hand (or released an active hand-hold),
     * suppressing the backpack GUI so the interaction feels seamless! (Shift+Right-Click ALWAYS opens backpack!)
     */
    public static boolean tryHandleOwnerInteract(ServerPlayerEntity owner, ElaraEntity elara) {
        if (owner == null || elara == null || owner.isSneaking()) return false;
        State s = STATES.get(elara.getUuid());
        if (s == null) return false;
        long now = elara.getEntityWorld().getTime();

        if (s.scene == Scene.OFFER_HAND_CHEST && s.targetPos != null) {
            s.scene = Scene.HOLD_HAND_CHEST;
            s.sceneStartTick = now;
            s.sceneDuration = 400; // up to 20s to walk effortlessly hands-free to the chest
            s.holdHandStuckTicks = 0;
            s.holdHandBridgeBlocks = 0;
            s.lastHoldHandPos = elara.getEntityPos();
            elara.setLeadingChest(true);
            elara.playAnim(ElaraEntity.ANIM_HOLD_HAND_WALK, 400);
            elara.setActivity("牵着你的手去看宝箱");
            applyHandHoldStepBoost(owner);
            ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), "牵手中 · 可松开键盘跟她走（潜行松手）", 400));
            // Free-look 2077 warm cinema letterbox + hands-free client autopilot for the entire walk!
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_HAND_HOLD_WALK, 400, 1.44f, -2.4f, 0.0f, true));
            ElaraCombatEngine.playSfx((ServerWorld) elara.getEntityWorld(), elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.65f);
            SpeechBus.speak(elara, "嘿嘿，抓稳咯，放手交给我就好，就在前面不远！");
            return true;
        }

        if (s.scene == Scene.OFFER_HAND_BED && s.targetPos != null) {
            s.scene = Scene.HOLD_HAND_BED;
            s.sceneStartTick = now;
            s.sceneDuration = 400;
            s.holdHandStuckTicks = 0;
            s.holdHandBridgeBlocks = 0;
            s.lastHoldHandPos = elara.getEntityPos();
            elara.playAnim(ElaraEntity.ANIM_HOLD_HAND_WALK, 400);
            elara.setActivity("牵着你的手一起去睡");
            applyHandHoldStepBoost(owner);
            ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), "牵手中 · 可松开键盘跟她回屋（潜行松手）", 400));
            // Free-look 2077 cozy cinema letterbox + hands-free client autopilot while walking home to bed!
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_HAND_HOLD_WALK, 400, 1.44f, -2.4f, 0.0f, true));
            ElaraCombatEngine.playSfx((ServerWorld) elara.getEntityWorld(), elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.55f);
            SpeechBus.speak(elara, "走吧走吧，跟着我就行，好困呀~");
            return true;
        }

        if (s.scene == Scene.HOLD_HAND_CHEST || s.scene == Scene.HOLD_HAND_BED) {
            endScene(elara, owner, s);
            SpeechBus.speak(elara, "好呀先松开手，有需要随时叫我~");
            return true;
        }

        // Interactive Headpat! When Elara nestles in asking for headpats, normal right-click pats her head!
        if (s.scene == Scene.GAZE_HEADPAT_ASK) {
            s.scene = Scene.GAZE_HEADPAT_HAPPY;
            s.sceneStartTick = now;
            s.sceneDuration = 46;
            owner.swingHand(Hand.MAIN_HAND, true);
            elara.playAnim(ElaraEntity.ANIM_HEADPAT_HAPPY, 46);
            elara.setActivity("开心地被摸头中");
            elara.addAffection(2);
            ElaraPlatform.sendToPlayer(owner, InteractPromptPayload.clear());
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_GAZE_HEADPAT, 44, 1.44f, -8.5f, 2.2f, true));
            if (elara.getEntityWorld() instanceof ServerWorld sw) {
                sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.88, elara.getZ(), 7, 0.32, 0.18, 0.32, 0.03);
                sw.spawnParticles(new DustParticleEffect(0xFFE082, 1.0f), elara.getX(), elara.getY() + 1.75, elara.getZ(), 10, 0.35, 0.2, 0.35, 0.02);
                ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.4, elara.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.75f, 1.72f);
            }
            SpeechBus.speak(elara, pick(elara, GAZE_HEADPAT_HAPPY_LINES));
            return true;
        }
        return false;
    }

    /** Triggered when Elara notices an interesting unopened chest away from home! */
    public static boolean offerHandForChest(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, BlockPos chestPos) {
        if (sw == null || elara == null || owner == null || chestPos == null) return false;
        if (elara.getTarget() != null || elara.isFormTwo() || elara.isSleeping() || owner.isSleeping()) return false;
        if (owner.isSubmergedInWater() || elara.isFreeSwimming() || elara.squaredDistanceTo(owner) > 22.0 * 22.0) return false;
        if (chestPos.getSquaredDistance(owner.getBlockPos()) < 25.0) return false; // already standing right next to it

        // Verify the chest is genuinely walkable / reachable together WITHOUT needing vertical pillaring under feet!
        var path = elara.getNavigation().findPathTo(chestPos, 2);
        boolean directlyWalkable = path != null && path.reachesTarget();
        int dy = Math.abs(chestPos.getY() - owner.getBlockY());
        if (!directlyWalkable && dy > 3) {
            // Chest is buried deep underground or on an unreachable upper floor -> don't trap player in a broken hand-hold!
            SpeechBus.speak(elara, "诶，我感觉这附近墙里面或者上下层藏了个箱子，不过过不去，你自己留意下哦~");
            return true; // handled cleanly without triggering PerceviveChestGoal pillaring!
        }

        State s = STATES.computeIfAbsent(elara.getUuid(), k -> new State());
        long now = sw.getTime();
        if (s.scene != Scene.NONE || now - s.lastChestOfferTick < 900L) return false; // 45s cooldown between treasure hand offers

        s.lastChestOfferTick = now;
        s.scene = Scene.OFFER_HAND_CHEST;
        s.sceneStartTick = now;
        s.sceneDuration = 320; // 16s window to take her hand
        s.targetPos = chestPos.toImmutable();
        elara.setLeadingChest(true);
        elara.setActivity("发现宝箱，等你牵手");
        SpeechBus.speak(elara, pick(elara, CHEST_OFFER_LINES));
        return true;
    }

    /** Triggered from UseBlockCallback when owner opens a Crafting Table / Furnace / Chest nearby! */
    public static void onOwnerUseWorkBlock(ServerPlayerEntity owner, ElaraEntity elara, BlockPos pos) {
        if (owner == null || elara == null || elara.getTarget() != null || elara.isFormTwo() || elara.isSleeping()) return;
        State s = STATES.computeIfAbsent(elara.getUuid(), k -> new State());
        if (s.scene != Scene.NONE) return;
        long now = elara.getEntityWorld().getTime();
        if (now - s.lastPeekTick < 240L) return;
        if (elara.squaredDistanceTo(owner) > 64.0) return;

        s.lastPeekTick = now;
        elara.getLookControl().lookAt(pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5);
        elara.playAnim(ElaraEntity.ANIM_IDLE_TIPTOE_PEEK, 44);
    }

    /** Triggered when Elara receives/picks up a nice item from the world or player! */
    public static void onNiceGiftReceived(ServerWorld sw, ElaraEntity elara) {
        if (sw == null || elara == null || elara.getTarget() != null || elara.isFormTwo() || elara.isSleeping()) return;
        State s = STATES.computeIfAbsent(elara.getUuid(), k -> new State());
        if (s.scene != Scene.NONE) return;
        elara.playAnim(ElaraEntity.ANIM_GIFT_CLASP, 32);
        sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.85, elara.getZ(), 4, 0.3, 0.2, 0.3, 0.02);
    }

    /** Main per-tick immersion director called from {@link ElaraEntity#tick()}. */
    public static void tick(ServerWorld sw, ElaraEntity elara) {
        if (sw == null || elara == null || !elara.isAlive() || elara.isRemoved()) return;
        PlayerEntity ownerObj = elara.getOwner();
        if (!(ownerObj instanceof ServerPlayerEntity owner) || !owner.isAlive() || owner.isSpectator()) return;
        if (owner.getEntityWorld() != sw) return;

        long now = sw.getTime();
        State s = STATES.computeIfAbsent(elara.getUuid(), k -> new State());

        // Combat / danger safety abort: never interfere with fighting or let player get stuck in a camera!
        boolean inDanger = elara.getTarget() != null || owner.hurtTime > 0 || elara.isFormTwo();
        if (inDanger && s.scene != Scene.NONE && s.scene != Scene.UNDERWATER_KISS) {
            endScene(elara, owner, s);
        }

        // 1. PRIORITY #1: Underwater Oxygen Rescue Kiss (ZERO COOLDOWN!)
        if (s.scene == Scene.NONE && !elara.isFormTwo()
                && owner.isSubmergedInWater() && !owner.isCreative()
                && owner.getAir() <= (int) (owner.getMaxAir() * 0.36f)
                && elara.squaredDistanceTo(owner) <= 28.0 * 28.0) {
            startUnderwaterKiss(sw, elara, owner, s, now);
            return;
        }

        // 2. Owner Sleep Detection -> Goodnight Kiss + Side-by-Side Bed Cuddle + Morning Wake & Breakfast!
        boolean sleepingNow = owner.isSleeping();
        if (sleepingNow && !s.ownerWasSleeping && !inDanger && elara.squaredDistanceTo(owner) <= 28.0 * 28.0) {
            startGoodnightKiss(sw, elara, owner, s, now);
        } else if (!sleepingNow && s.ownerWasSleeping) {
            if (s.sleptTogether || s.scene == Scene.GOODNIGHT_KISS || s.scene == Scene.BED_CUDDLE) {
                onOwnerWakeUpWithElara(sw, elara, owner, s);
            }
        }
        s.ownerWasSleeping = sleepingNow;

        // 3. Tick active scene state machine
        if (s.scene != Scene.NONE) {
            tickActiveScene(sw, elara, owner, s, now);
            return;
        }

        // 4. Nighttime Home Bedtime Hand-Hold Invitation (small organic probability at night near Home!)
        if (!inDanger && !sleepingNow && !owner.isSubmergedInWater() && elara.getTask() == null) {
            maybeTriggerNightBedtimeInvite(sw, elara, owner, s, now);
        }

        // 5. Daily Galgame Micro-Animations & Intimate Companion Moments (zero combat interference!)
        if (!inDanger && !sleepingNow && elara.getTask() == null && !elara.isSleeping()) {
            tickDailyGalgameMoments(sw, elara, owner, s, now);
        }
    }

    // ==================== SCENE 1: UNDERWATER OXYGEN RESCUE KISS (ZERO CD) ====================

    private static void startUnderwaterKiss(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        s.scene = Scene.UNDERWATER_KISS;
        s.sceneStartTick = now;
        s.sceneDuration = 58;
        s.kissDelivered = false;
        elara.getNavigation().stop();
        // CRITICAL: clear horizontal dive tilt IMMEDIATELY so she hovers upright eye-to-eye right in front of your camera!
        elara.setSwimmingDive(false);
        elara.setSwimPitch(0.0f);
        elara.setSwimSpeed(0.0f);
        elara.setNoGravity(true);
        elara.noClip = true;

        Vec3d look = owner.getRotationVector();
        Vec3d flatLook = new Vec3d(look.x, 0.0, look.z);
        if (flatLook.lengthSquared() < 1e-4) flatLook = new Vec3d(0.0, 0.0, 1.0);
        Vec3d dir = flatLook.normalize();
        s.kissDir = dir;

        // Align Elara's face (footY + 1.48) EXACTLY to owner's live eye camera height (whether swimming at +0.4m or standing at +1.62m!)
        Vec3d playerEye = owner.getEyePos();
        Vec3d startPos = new Vec3d(playerEye.x + dir.x * 1.38, playerEye.y - 1.48, playerEye.z + dir.z * 1.38);

        elara.setPosition(startPos.x, startPos.y, startPos.z);
        elara.setVelocity(Vec3d.ZERO);
        facePoint(elara, playerEye);
        elara.playAnim(ElaraEntity.ANIM_UNDERWATER_KISS, 58);
        elara.setActivity("水下给你渡气");

        // Silky Cyberpunk 2077-style underwater close-up camera locked cleanly on her eyes (1.48m above her feet)!
        ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
            elara.getId(), CinematicPayload.SCENE_UNDERWATER_KISS, 56, 1.48f, -11.5f, 3.0f, true));
        ElaraCombatEngine.playSfx(sw, startPos.x, startPos.y + 1.3, startPos.z,
            SoundEvents.ENTITY_DOLPHIN_SWIM, SoundCategory.PLAYERS, 0.7f, 1.35f);
    }

    private static void tickUnderwaterKiss(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (!owner.isSubmergedInWater() || age >= s.sceneDuration) {
            elara.noClip = false;
            // Ensure Elara isn't stuck inside seafloor after temporary noClip
            if (elara.isInsideWall()) {
                elara.setPosition(elara.getX(), owner.getY(), elara.getZ());
            }
            endScene(elara, owner, s);
            if (s.kissDelivered) {
                elara.playAnim(ElaraEntity.ANIM_SHY_BLUSH, 32);
                SpeechBus.speak(elara, pick(elara, UNDERWATER_KISS_LINES));
            }
            return;
        }

        // Keep her strictly upright, eye-to-eye, and dead-center in the 2077 close-up frame (never clips near-plane!)
        elara.setSwimmingDive(false);
        elara.setNoGravity(true);
        elara.noClip = true;
        Vec3d dir = s.kissDir;
        if (dir == null || dir.lengthSquared() < 1e-4) {
            dir = owner.getRotationVector().multiply(1.0, 0.0, 1.0);
            dir = dir.lengthSquared() < 1e-4 ? new Vec3d(0.0, 0.0, 1.0) : dir.normalize();
            s.kissDir = dir;
        }

        // Approach (0..12): 1.38 -> 0.84m; Intimate Kiss Peak (12..38): 0.84 -> 0.74m (outside MC near-clip!); Shy release (38..58): 0.74 -> 1.18m
        double desiredDist;
        if (age < 12) {
            double u = age / 12.0;
            desiredDist = 1.38 - u * 0.54;
        } else if (age <= 38) {
            double u = Math.sin(((age - 12) / 26.0) * Math.PI);
            desiredDist = 0.84 - u * 0.10;
        } else {
            double u = (age - 38) / 20.0;
            desiredDist = 0.84 + u * 0.34;
        }

        Vec3d playerEye = owner.getEyePos();
        Vec3d targetPos = new Vec3d(
            playerEye.x + dir.x * desiredDist,
            playerEye.y - 1.48 + Math.sin(age * 0.18) * 0.025,
            playerEye.z + dir.z * desiredDist
        );
        Vec3d smoothed = elara.getEntityPos().lerp(targetPos, 0.45);
        elara.setPosition(smoothed.x, smoothed.y, smoothed.z);
        elara.setVelocity(Vec3d.ZERO);
        elara.velocityDirty = true;
        facePoint(elara, playerEye);

        // Bubbles + gentle aqua shimmer around both of them
        if (age % 2 == 0) {
            Vec3d mid = playerEye.lerp(elara.getEyePos(), 0.5);
            sw.spawnParticles(ParticleTypes.BUBBLE, mid.x, mid.y - 0.08, mid.z, 3, 0.25, 0.22, 0.25, 0.05);
            if (age >= 16 && age <= 40 && age % 4 == 0) {
                sw.spawnParticles(ParticleTypes.HEART, mid.x, mid.y + 0.16, mid.z, 1, 0.16, 0.10, 0.16, 0.02);
                sw.spawnParticles(new DustParticleEffect(0xA8ECFF, 1.0f), mid.x, mid.y, mid.z, 3, 0.25, 0.18, 0.25, 0.01);
            }
        }

        // Peak kiss moment (tick +24): full oxygen refill + Water Breathing + Dolphin's Grace!
        if (!s.kissDelivered && age >= 24) {
            s.kissDelivered = true;
            owner.setAir(owner.getMaxAir());
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.WATER_BREATHING, 220, 0, false, false, true));
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.DOLPHINS_GRACE, 180, 0, false, false, true));
            elara.addAffection(1);
            Vec3d mid = playerEye.lerp(elara.getEyePos(), 0.5);
            sw.spawnParticles(ParticleTypes.HEART, mid.x, mid.y + 0.22, mid.z, 5, 0.28, 0.18, 0.28, 0.03);
            sw.spawnParticles(ParticleTypes.BUBBLE_POP, mid.x, mid.y, mid.z, 10, 0.35, 0.25, 0.35, 0.05);
            ElaraCombatEngine.playSfx(sw, mid.x, mid.y, mid.z,
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.75f, 1.65f);
        }
    }

    // ==================== SCENE 2: GOODNIGHT KISS + BED CUDDLE + MORNING BREAKFAST ====================

    private static void startGoodnightKiss(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        if (elara.isSleeping()) elara.wakeUp();
        s.scene = Scene.GOODNIGHT_KISS;
        s.sceneStartTick = now;
        s.sceneDuration = 46;
        s.sleptTogether = true;
        s.kissDelivered = false;
        elara.getNavigation().stop();
        elara.setCuddleSleeping(false);

        BlockPos bedPos = owner.getSleepingPosition().orElse(owner.getBlockPos());
        s.targetPos = bedPos.toImmutable();

        // Find the cleanest side right beside the player's pillow
        Vec3d sidePos = findBestBedsideSpot(sw, bedPos, owner);
        elara.requestTeleport(sidePos.x, sidePos.y, sidePos.z);
        elara.setVelocity(Vec3d.ZERO);
        facePoint(elara, owner.getEyePos());
        elara.playAnim(ElaraEntity.ANIM_GOODNIGHT_KISS, 46);
        elara.setActivity("跟你说晚安");

        // Smooth 2077-style first-person gaze up at Elara leaning in over your pillow!
        ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
            elara.getId(), CinematicPayload.SCENE_GOODNIGHT_KISS, 44, 1.38f, -9.0f, -2.6f, true));
        SpeechBus.speak(elara, pick(elara, GOODNIGHT_LINES));
    }

    private static void tickGoodnightKiss(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        if (!owner.isSleeping()) {
            onOwnerWakeUpWithElara(sw, elara, owner, s);
            return;
        }
        long age = now - s.sceneStartTick;
        elara.getNavigation().stop();
        facePoint(elara, owner.getEyePos());

        if (!s.kissDelivered && age >= 22) {
            s.kissDelivered = true;
            Vec3d mid = owner.getEyePos().lerp(elara.getEyePos(), 0.5);
            sw.spawnParticles(ParticleTypes.HEART, mid.x, mid.y + 0.25, mid.z, 5, 0.25, 0.15, 0.25, 0.02);
            sw.spawnParticles(new DustParticleEffect(0xFFE0A8, 1.0f), mid.x, mid.y + 0.1, mid.z, 8, 0.3, 0.2, 0.3, 0.01);
            ElaraCombatEngine.playSfx(sw, mid.x, mid.y, mid.z,
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.55f, 1.75f);
            elara.addAffection(1);
        }

        if (age >= s.sceneDuration) {
            // Transition smoothly into Side-by-Side Sleeping parallel to the player's bed (head right beside your pillow!)
            s.scene = Scene.BED_CUDDLE;
            s.sceneStartTick = now;
            s.sceneDuration = 600;
            BlockPos bedPos = s.targetPos != null ? s.targetPos : owner.getBlockPos();
            CuddlePlacement placement = findBestCuddlePlacement(sw, bedPos, owner);
            s.cuddleYaw = placement.yaw();
            elara.requestTeleport(placement.pos().x, placement.pos().y, placement.pos().z);
            elara.setVelocity(Vec3d.ZERO);
            elara.setNoGravity(true);
            elara.setYaw(placement.yaw());
            elara.setBodyYaw(placement.yaw());
            elara.setHeadYaw(placement.yaw());
            elara.setCuddleSide(placement.sideSign());
            elara.setCuddleSleeping(true);
            elara.playAnim(ElaraEntity.ANIM_SLEEP_CUDDLE, 240);
            elara.setActivity("靠在你身边睡着了");

            // Smooth silk handoff from Goodnight Kiss -> turning your head gently sideways to see her sleeping face beside you!
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_BED_CUDDLE, 240, 0.36f, -4.5f, placement.sideSign() * 3.5f, true));
        }
    }

    private static void tickBedCuddle(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        if (!owner.isSleeping()) {
            onOwnerWakeUpWithElara(sw, elara, owner, s);
            return;
        }
        elara.getNavigation().stop();
        elara.setVelocity(Vec3d.ZERO);
        elara.setYaw(s.cuddleYaw);
        elara.setBodyYaw(s.cuddleYaw);
        elara.setHeadYaw(s.cuddleYaw);
        if (elara.getAnimId() != ElaraEntity.ANIM_SLEEP_CUDDLE) {
            elara.playAnim(ElaraEntity.ANIM_SLEEP_CUDDLE, 240);
        }
    }

    private static void onOwnerWakeUpWithElara(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s) {
        boolean giveBreakfast = s.sleptTogether;
        s.sleptTogether = false;
        elara.setCuddleSleeping(false);
        elara.setNoGravity(false);
        endScene(elara, owner, s);

        // Stand up cleanly beside the bed facing the player
        Vec3d standSpot = findBestBedsideSpot(sw, owner.getBlockPos(), owner);
        elara.requestTeleport(standSpot.x, standSpot.y, standSpot.z);
        facePoint(elara, owner.getEyePos());
        elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 38);

        // Brief warm morning wake-up camera glance with golden cinema letterbox (1.9s, smoothly hands full control back!)
        ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
            elara.getId(), CinematicPayload.SCENE_MORNING_WAKE, 38, 1.46f, -5.5f, 1.4f, true));

        if (giveBreakfast) {
            String mealName = grantRandomBreakfast(elara, owner);
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.85, elara.getZ(), 4, 0.3, 0.2, 0.3, 0.02);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.7f, 1.45f);
            SpeechBus.speak(elara, "早安呀~ 刚睡醒吗？我顺手给你准备了「" + mealName + "」，趁热吃吧~");
            MemoryStore.record(elara, "早上一起醒来，给他准备了「" + mealName + "」当早餐。");
        }
    }

    private static String grantRandomBreakfast(ElaraEntity elara, ServerPlayerEntity owner) {
        int roll = elara.getRandom().nextInt(8);
        return switch (roll) {
            case 0 -> {
                owner.giveItemStack(new ItemStack(Items.BREAD, 2));
                owner.giveItemStack(new ItemStack(Items.HONEY_BOTTLE, 1));
                yield "蜂蜜烤面包";
            }
            case 1 -> {
                owner.giveItemStack(new ItemStack(Items.COOKIE, 4));
                owner.giveItemStack(new ItemStack(Items.MILK_BUCKET, 1));
                yield "热牛奶配曲奇";
            }
            case 2 -> {
                owner.giveItemStack(new ItemStack(Items.COOKED_SALMON, 2));
                owner.giveItemStack(new ItemStack(Items.SWEET_BERRIES, 4));
                yield "香煎三文鱼配浆果";
            }
            case 3 -> {
                owner.giveItemStack(new ItemStack(Items.GOLDEN_CARROT, 3));
                yield "金胡萝卜元气早点";
            }
            case 4 -> {
                owner.giveItemStack(new ItemStack(Items.PUMPKIN_PIE, 1));
                owner.giveItemStack(new ItemStack(Items.SWEET_BERRIES, 3));
                yield "南瓜派甜点早茶";
            }
            case 5 -> {
                owner.giveItemStack(new ItemStack(Items.COOKED_BEEF, 2));
                owner.giveItemStack(new ItemStack(Items.BAKED_POTATO, 2));
                yield "炭烤牛排配烤土豆";
            }
            case 6 -> {
                owner.giveItemStack(new ItemStack(Items.COOKED_PORKCHOP, 2));
                owner.giveItemStack(new ItemStack(Items.APPLE, 2));
                yield "香烤猪排配苹果";
            }
            default -> {
                owner.giveItemStack(new ItemStack(Items.COOKIE, 3));
                owner.giveItemStack(new ItemStack(Items.GLOW_BERRIES, 3));
                yield "发光浆果小饼干";
            }
        };
    }

    // ==================== SCENE 3 & 4: HAND-HOLDING (NIGHTTIME BEDTIME & CHEST DISCOVERY) ====================

    private static void maybeTriggerNightBedtimeInvite(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        if (now - s.lastBedtimeCheckTick < 400L) return; // check once every ~20s
        s.lastBedtimeCheckTick = now;

        long dayTime = sw.getTimeOfDay();
        long tod = dayTime % 24000L;
        if (tod < 12800L || tod > 22400L) return; // nighttime only!
        long dayNum = dayTime / 24000L;
        if (s.lastBedtimeInviteDay == dayNum) return; // max once per night

        BlockPos home = elara.getHomePos();
        if (home == null) return;
        if (home.getSquaredDistance(owner.getBlockPos()) > 26.0 * 26.0) return;
        if (elara.squaredDistanceTo(owner) > 18.0 * 18.0) return;

        // Small organic probability (~18% per 20s window at home during nighttime)
        if (elara.getRandom().nextDouble() > 0.18) return;

        BlockPos bed = WorkUtil.findNearestBlock(sw, home, 18, st -> st.isIn(BlockTags.BEDS), Collections.emptySet());
        if (bed == null) return;

        s.lastBedtimeInviteDay = dayNum;
        s.scene = Scene.OFFER_HAND_BED;
        s.sceneStartTick = now;
        s.sceneDuration = 340; // 17s to accept her hand
        s.targetPos = bed.toImmutable();
        elara.setActivity("想牵你回屋睡觉");
        SpeechBus.speak(elara, pick(elara, NIGHT_INVITE_LINES));
    }

    private static void tickOfferHand(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration || elara.squaredDistanceTo(owner) > 26.0 * 26.0) {
            endScene(elara, owner, s);
            return;
        }

        double distSq = elara.squaredDistanceTo(owner);
        if (distSq > 2.3 * 2.3) {
            // Run excitedly up right in front of the player before offering her hand!
            if (age % 6 == 0) {
                Vec3d look = owner.getRotationVector().multiply(1.0, 0.0, 1.0);
                Vec3d front = look.lengthSquared() > 1e-4
                    ? owner.getEntityPos().add(look.normalize().multiply(1.65))
                    : owner.getEntityPos();
                elara.getNavigation().startMovingTo(front.x, owner.getY(), front.z, ConfigManager.get().behavior.moveSpeed * 1.25);
            }
            elara.getLookControl().lookAt(owner, 35f, 35f);
            return;
        }

        // Arrived right in front of player -> extend hand & show delicate HUD prompt!
        elara.getNavigation().stop();
        facePoint(elara, owner.getEyePos());
        if (elara.getAnimId() != ElaraEntity.ANIM_OFFER_HAND) {
            elara.playAnim(ElaraEntity.ANIM_OFFER_HAND, (int) Math.max(40, s.sceneDuration - age));
            boolean isBed = s.scene == Scene.OFFER_HAND_BED;
            String prompt = isBed ? "右键拉住她的手 · 一起回屋睡觉" : "右键拉住她的手 · 去看发现的宝箱";
            ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), prompt, (int) Math.max(40, s.sceneDuration - age)));
            // Ultra-brief 1.3s gentle cinema-letterbox glance toward her outstretched hand (immediately gives full control back!)
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_HAND_OFFER_GLANCE, 26, 1.30f, -4.5f, isBed ? 1.4f : -1.4f, true));
        }

        if (age % 8 == 0) {
            Vec3d handPt = elara.getEntityPos().add(0, 1.05, 0).add(elara.getRotationVector().multiply(0.55));
            sw.spawnParticles(new DustParticleEffect(0xFFE082, 0.9f), handPt.x, handPt.y, handPt.z, 2, 0.12, 0.12, 0.12, 0.01);
        }
    }

    private static void tickHoldHandWalk(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (owner.isSneaking() || s.targetPos == null || age >= s.sceneDuration) {
            endScene(elara, owner, s);
            return;
        }

        Vec3d dest = Vec3d.ofCenter(s.targetPos);
        boolean isBed = s.scene == Scene.HOLD_HAND_BED;

        // Check arrival at destination (chest or bed!)
        if (elara.squaredDistanceTo(dest) <= 2.6 * 2.6 && owner.squaredDistanceTo(dest) <= 4.0 * 4.0) {
            endScene(elara, owner, s);
            elara.playAnim(ElaraEntity.ANIM_HAPPY_HOP, 30);
            facePoint(elara, owner.getEyePos());
            // Warm 1.5s arrival cinema shot glancing at her happy smile beside the chest/bed!
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_HAND_ARRIVE, 30, 1.46f, -5.5f, isBed ? 1.5f : -1.5f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.85, elara.getZ(), 5, 0.35, 0.2, 0.35, 0.03);
            if (isBed) {
                SpeechBus.speak(elara, "到床边啦，快躺上去吧，我就在旁边陪着你~");
            } else {
                SpeechBus.speak(elara, "就是这个箱子啦！快打开看看里面有什么好东西~");
            }
            return;
        }

        // Wait gently only if player temporarily falls behind a tight corner; client autopilot + STEP_HEIGHT=1.15 handles smooth hands-free walking!
        double pairDist = elara.distanceTo(owner);
        if (pairDist > 10.0) {
            endScene(elara, owner, s);
            return;
        }
        // Protect both from sudden fall damage if stepping off a small ruin ledge hand-in-hand
        if (owner.fallDistance >= 2.2f && !owner.hasStatusEffect(StatusEffects.SLOW_FALLING)) {
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 40, 0, false, false, false));
        }

        if (pairDist > 3.6) {
            // Pause briefly & glance back affectionately while client autopilot brings player around the corner
            elara.getNavigation().stop();
            elara.getLookControl().lookAt(owner, 30f, 30f);
            if (pairDist > 4.6) {
                Vec3d toElara = elara.getEntityPos().subtract(owner.getEntityPos()).multiply(1.0, 0.0, 1.0);
                if (toElara.lengthSquared() > 1e-4) {
                    Vec3d pull = toElara.normalize().multiply(0.20);
                    double vy = owner.getVelocity().y;
                    if (elara.getY() > owner.getY() + 0.5 && owner.isOnGround()) vy = 0.42;
                    owner.setVelocity(pull.x, vy, pull.z);
                    owner.velocityDirty = true;
                    owner.networkHandler.sendPacket(new net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket(owner));
                }
            }
        } else {
            // Track horizontal progress so we ONLY place a shared horizontal bridge / forward diagonal step if truly stuck
            // — NEVER vertical pillaring straight under her feet!
            Vec3d curPos = elara.getEntityPos();
            double movedSq = s.lastHoldHandPos == null ? 1.0 : curPos.squaredDistanceTo(s.lastHoldHandPos);
            if (age % 5 == 0) s.lastHoldHandPos = curPos;

            if (age % 6 == 0) {
                elara.getNavigation().startMovingTo(dest.x, dest.y, dest.z, ConfigManager.get().behavior.moveSpeed * 0.94);
            }

            if (movedSq < 0.015 && elara.getNavigation().isIdle()) {
                s.holdHandStuckTicks++;
                // Try a single shared horizontal bridge block across a gap (NEVER straight under her own feet!)
                if (s.holdHandStuckTicks == 16 && s.holdHandBridgeBlocks < 6) {
                    if (tryPlaceSharedHandHoldBridge(sw, elara, s.targetPos)) {
                        s.holdHandBridgeBlocks++;
                        s.holdHandStuckTicks = 0;
                    }
                } else if (s.holdHandStuckTicks >= 42) {
                    // Truly walled off -> gracefully release hand & point player right to the chest/bed instead of pillaring!
                    BlockPos blockedTarget = s.targetPos;
                    endScene(elara, owner, s);
                    facePoint(elara, Vec3d.ofCenter(blockedTarget));
                    sw.spawnParticles(new DustParticleEffect(0xFFE082, 1.4f),
                        blockedTarget.getX() + 0.5, blockedTarget.getY() + 1.2, blockedTarget.getZ() + 0.5, 16, 0.4, 0.4, 0.4, 0.03);
                    SpeechBus.speak(elara, isBed
                        ? "哎呀这边被挡住啦，床就在前面不远，我们绕一下或者敲开走过去吧~"
                        : "前面被地形挡住走不过去啦，箱子就在我指的这个方向不远处，你挖开看看吧~");
                    return;
                }
            } else if (movedSq >= 0.02) {
                s.holdHandStuckTicks = 0;
            }
        }

        if (elara.getAnimId() != ElaraEntity.ANIM_HOLD_HAND_WALK) {
            elara.playAnim(ElaraEntity.ANIM_HOLD_HAND_WALK, 120);
        }

        // Delicate warm golden-white sparkle thread visibly linking Elara's hand and the player's hand!
        if (age % 2 == 0) {
            Vec3d eHand = elara.getEntityPos().add(0.0, 0.96, 0.0);
            Vec3d oHand = owner.getEntityPos().add(0.0, 0.96, 0.0);
            for (int i = 1; i <= 3; i++) {
                Vec3d pt = eHand.lerp(oHand, i / 4.0);
                sw.spawnParticles(new DustParticleEffect(i == 2 ? 0xFFF3C4 : 0xFFE082, 0.7f),
                    pt.x, pt.y, pt.z, 1, 0.02, 0.02, 0.02, 0.0);
            }
        }
    }

    private static void tickActiveScene(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        switch (s.scene) {
            case UNDERWATER_KISS -> tickUnderwaterKiss(sw, elara, owner, s, now);
            case GOODNIGHT_KISS -> tickGoodnightKiss(sw, elara, owner, s, now);
            case BED_CUDDLE -> tickBedCuddle(sw, elara, owner, s, now);
            case OFFER_HAND_BED, OFFER_HAND_CHEST -> tickOfferHand(sw, elara, owner, s, now);
            case HOLD_HAND_BED, HOLD_HAND_CHEST -> tickHoldHandWalk(sw, elara, owner, s, now);
            case GAZE_PULL_KISS -> tickGazePullKiss(sw, elara, owner, s, now);
            case GAZE_EMBRACE_HUG -> tickGazeEmbraceHug(sw, elara, owner, s, now);
            case GAZE_HEADPAT_ASK, GAZE_HEADPAT_HAPPY -> tickGazeHeadpat(sw, elara, owner, s, now);
            case GAZE_DUST_BRUSH -> tickGazeDustBrush(sw, elara, owner, s, now);
            case GAZE_POUT_SCOLD, GAZE_SHY_PEEK, GAZE_PLAYFUL_TWIRL -> tickGazeStandingReaction(sw, elara, owner, s, now);
            default -> {}
        }
    }

    // ==================== MUTUAL EYE-CONTACT GALGAME INTERACTION SCENES ====================

    /**
     * Checks true MUTUAL eye contact:
     * 1) Player is looking directly at Elara (within ~20 deg cone) &amp; has clear line-of-sight;
     * 2) Player is inside Elara's OWN forward-facing field of view (head cone &amp; front body hemisphere) —
     *    so she NEVER blushes or pouts at empty air when her back is turned!
     */
    private static boolean hasMutualEyeContact(ElaraEntity elara, ServerPlayerEntity owner) {
        if (elara.isTouchingWater() || owner.isSubmergedInWater() || !elara.canSee(owner)) return false;
        Vec3d ownerEye = owner.getEyePos();
        Vec3d elaraEye = elara.getEyePos();
        Vec3d ownerToElara = elaraEye.subtract(ownerEye);
        double distSq = ownerToElara.lengthSquared();
        if (distSq < 0.36 || distSq > 5.5 * 5.5) return false;

        // 1. Player looking directly at Elara
        Vec3d ownerToElaraDir = ownerToElara.normalize();
        double ownerDot = owner.getRotationVector().normalize().dotProduct(ownerToElaraDir);
        if (ownerDot < 0.94) return false;

        // 2. Player MUST be inside Elara's facing field-of-view (head gaze cone + front body hemisphere!)
        Vec3d elaraToOwnerDir = ownerToElaraDir.negate();
        Vec3d elaraHeadFwd = Vec3d.fromPolar(elara.getPitch(), elara.getHeadYaw()).normalize();
        if (elaraHeadFwd.dotProduct(elaraToOwnerDir) < 0.45) return false;

        Vec3d horizToOwner = new Vec3d(elaraToOwnerDir.x, 0.0, elaraToOwnerDir.z);
        if (horizToOwner.lengthSquared() > 1e-4) {
            Vec3d elaraBodyFwd = Vec3d.fromPolar(0.0f, elara.bodyYaw).normalize();
            if (elaraBodyFwd.dotProduct(horizToOwner.normalize()) < 0.15) return false;
        }
        return true;
    }

    /** Picks the next varied gaze interaction from a shuffled bag so consecutive gazes never repeat! */
    private static Scene nextShuffledGazeScene(ElaraEntity elara, State s) {
        if (s.gazeDeck.isEmpty()) {
            s.gazeDeck.add(Scene.GAZE_PULL_KISS);
            s.gazeDeck.add(Scene.GAZE_POUT_SCOLD);
            s.gazeDeck.add(Scene.GAZE_EMBRACE_HUG);
            s.gazeDeck.add(Scene.GAZE_HEADPAT_ASK);
            s.gazeDeck.add(Scene.GAZE_SHY_PEEK);
            s.gazeDeck.add(Scene.GAZE_PLAYFUL_TWIRL);
            s.gazeDeck.add(Scene.GAZE_DUST_BRUSH);
            // Fisher-Yates shuffle using entity RNG
            for (int i = s.gazeDeck.size() - 1; i > 0; i--) {
                int j = elara.getRandom().nextInt(i + 1);
                Scene tmp = s.gazeDeck.get(i);
                s.gazeDeck.set(i, s.gazeDeck.get(j));
                s.gazeDeck.set(j, tmp);
            }
            // Avoid repeating the very last scene across deck reshuffle
            if (s.gazeDeck.size() > 1 && s.gazeDeck.get(0) == s.lastGazeScene) {
                Scene first = s.gazeDeck.remove(0);
                s.gazeDeck.add(first);
            }
        }
        Scene picked = s.gazeDeck.remove(0);
        s.lastGazeScene = picked;
        return picked;
    }

    private static void startMutualGazeReaction(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        Scene picked = nextShuffledGazeScene(elara, s);
        s.scene = picked;
        s.sceneStartTick = now;
        s.kissDelivered = false;
        s.lastGazeInteractionTick = now;
        s.ownerStareTicks = 0;
        s.lookAwayTicks = 0;
        s.requireLookAwayBeforeNextGaze = true; // Must look away before re-triggering — never loops if AFK staring!

        elara.getNavigation().stop();
        facePoint(elara, owner.getEyePos());

        Vec3d dir = elara.getEntityPos().subtract(owner.getEntityPos()).multiply(1.0, 0.0, 1.0);
        if (dir.lengthSquared() < 1e-4) dir = owner.getRotationVector().multiply(1.0, 0.0, 1.0);
        if (dir.lengthSquared() < 1e-4) dir = new Vec3d(0.0, 0.0, 1.0);
        s.kissDir = dir.normalize();

        switch (picked) {
            case GAZE_PULL_KISS -> {
                s.sceneDuration = 60;
                elara.playAnim(ElaraEntity.ANIM_GAZE_PULL_KISS, 60);
                elara.setActivity("拉着你的手凑近亲吻");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_PULL_KISS, 56, 1.48f, -11.5f, 3.2f, true));
                ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.2, elara.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.55f);
                SpeechBus.speak(elara, pick(elara, GAZE_PULL_KISS_LINES));
            }
            case GAZE_POUT_SCOLD -> {
                s.sceneDuration = 54;
                elara.playAnim(ElaraEntity.ANIM_GAZE_POUT_SCOLD, 54);
                elara.setActivity("鼓起脸埋怨你摸鱼");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_INTIMATE, 48, 1.46f, -5.8f, -2.0f, true));
                SpeechBus.speak(elara, pick(elara, GAZE_POUT_LINES));
            }
            case GAZE_EMBRACE_HUG -> {
                s.sceneDuration = 62;
                elara.playAnim(ElaraEntity.ANIM_GAZE_HUG, 62);
                elara.setActivity("暖暖地抱住你");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_HUG, 58, 1.46f, -10.2f, -3.0f, true));
                ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.2, elara.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.6f, 1.42f);
                SpeechBus.speak(elara, pick(elara, GAZE_HUG_LINES));
            }
            case GAZE_HEADPAT_ASK -> {
                s.sceneDuration = 115; // ~5.7s window to right-click and pat her head!
                elara.playAnim(ElaraEntity.ANIM_GAZE_HEADPAT_ASK, 115);
                elara.setActivity("扑进怀里等你摸头");
                ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), "右键摸摸她的头", 110));
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_HEADPAT, 44, 1.42f, -6.5f, 1.8f, true));
                ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.2, elara.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.7f);
                SpeechBus.speak(elara, pick(elara, GAZE_HEADPAT_ASK_LINES));
            }
            case GAZE_SHY_PEEK -> {
                s.sceneDuration = 50;
                elara.playAnim(ElaraEntity.ANIM_GAZE_SHY_PEEK, 50);
                elara.setActivity("害羞捂脸偷看你");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_INTIMATE, 44, 1.46f, -6.0f, 1.8f, true));
                sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.85, elara.getZ(), 2, 0.25, 0.15, 0.25, 0.02);
                SpeechBus.speak(elara, pick(elara, GAZE_SHY_PEEK_LINES));
            }
            case GAZE_PLAYFUL_TWIRL -> {
                s.sceneDuration = 52;
                elara.playAnim(ElaraEntity.ANIM_GAZE_TWIRL_POSE, 52);
                elara.setActivity("俏皮转圈给你看");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_INTIMATE, 46, 1.38f, -4.8f, -1.5f, true));
                sw.spawnParticles(new DustParticleEffect(0xFFE082, 0.95f), elara.getX(), elara.getY() + 1.1, elara.getZ(), 10, 0.45, 0.4, 0.45, 0.02);
                ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.2, elara.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.6f, 1.65f);
                SpeechBus.speak(elara, pick(elara, GAZE_TWIRL_LINES));
            }
            case GAZE_DUST_BRUSH -> {
                s.sceneDuration = 54;
                elara.playAnim(ElaraEntity.ANIM_GAZE_DUST_BRUSH, 54);
                elara.setActivity("凑近帮你掸灰理衣领");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_HUG, 48, 1.46f, -8.2f, 1.8f, true));
                SpeechBus.speak(elara, pick(elara, GAZE_DUST_BRUSH_LINES));
            }
            default -> endScene(elara, owner, s);
        }
    }

    /** Gaze Scene 1: Takes your hand, gently pulls you slightly closer, presses forward into a tender kiss, then steps back shyly! */
    private static void tickGazePullKiss(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration || elara.squaredDistanceTo(owner) > 25.0) {
            endScene(elara, owner, s);
            if (s.kissDelivered) elara.playAnim(ElaraEntity.ANIM_SHY_BLUSH, 28);
            return;
        }
        elara.getNavigation().stop();
        Vec3d dir = safeGazeDir(elara, owner, s);

        // Smooth choreography: step in & tug hand (0..16: -> 1.10m), lean-in kiss peak (16..44: 0.76m, outside near-clip!), shy recoil (44..60: -> 1.18m)
        double desiredDist;
        if (age < 16) {
            double u = age / 16.0;
            desiredDist = 1.48 - u * 0.38;
            // Subtle warm golden thread between her hand and yours as she tugs you gently!
            if (age % 2 == 0) {
                Vec3d mid = elara.getEntityPos().add(0, 0.98, 0).lerp(owner.getEntityPos().add(0, 0.98, 0), 0.5);
                sw.spawnParticles(new DustParticleEffect(0xFFE082, 0.8f), mid.x, mid.y, mid.z, 2, 0.08, 0.06, 0.08, 0.0);
            }
            if (age == 8 && elara.distanceTo(owner) > 1.35) {
                Vec3d pull = elara.getEntityPos().subtract(owner.getEntityPos()).multiply(1.0, 0.0, 1.0);
                if (pull.lengthSquared() > 1e-4) {
                    Vec3d tug = pull.normalize().multiply(0.14);
                    owner.setVelocity(tug.x, owner.getVelocity().y, tug.z);
                    owner.velocityDirty = true;
                    owner.networkHandler.sendPacket(new net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket(owner));
                }
            }
        } else if (age <= 44) {
            double u = Math.sin(((age - 16) / 28.0) * Math.PI);
            desiredDist = 0.92 - u * 0.16; // 0.76m at kiss peak!
        } else {
            double u = (age - 44) / 16.0;
            desiredDist = 0.92 + u * 0.26;
        }

        glideSafelyInFront(sw, elara, owner, dir, desiredDist, 0.38);
        facePoint(elara, owner.getEyePos());

        if (!s.kissDelivered && age >= 28) {
            s.kissDelivered = true;
            elara.addAffection(2);
            Vec3d mid = owner.getEyePos().lerp(elara.getEyePos(), 0.5);
            sw.spawnParticles(ParticleTypes.HEART, mid.x, mid.y + 0.24, mid.z, 6, 0.28, 0.18, 0.28, 0.03);
            sw.spawnParticles(new DustParticleEffect(0xFFB6C8, 1.0f), mid.x, mid.y + 0.08, mid.z, 8, 0.28, 0.18, 0.28, 0.01);
            ElaraCombatEngine.playSfx(sw, mid.x, mid.y, mid.z,
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.72f, 1.68f);
        }
    }

    /** Gaze Scene 3: Walks right up into a cozy close embrace with floating hearts &amp; warm sway! */
    private static void tickGazeEmbraceHug(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration || elara.squaredDistanceTo(owner) > 25.0) {
            endScene(elara, owner, s);
            return;
        }
        elara.getNavigation().stop();
        Vec3d dir = safeGazeDir(elara, owner, s);

        double desiredDist = (age < 15) ? (1.42 - (age / 15.0) * 0.60)
            : (age <= 48 ? 0.80 : 0.80 + ((age - 48) / 14.0) * 0.36);
        glideSafelyInFront(sw, elara, owner, dir, desiredDist, 0.35);
        facePoint(elara, owner.getEyePos());

        if (age >= 18 && age <= 48 && age % 8 == 0) {
            Vec3d mid = owner.getEyePos().lerp(elara.getEyePos(), 0.5);
            sw.spawnParticles(ParticleTypes.HEART, mid.x, mid.y + 0.22, mid.z, 1, 0.22, 0.12, 0.22, 0.02);
        }
        if (!s.kissDelivered && age >= 26) {
            s.kissDelivered = true;
            elara.addAffection(1);
        }
    }

    /** Gaze Scene 4: Pounces/nestles right up to your chest asking for headpats -> right-click triggers blissful headpat response! */
    private static void tickGazeHeadpat(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration || elara.squaredDistanceTo(owner) > 25.0) {
            endScene(elara, owner, s);
            return;
        }
        elara.getNavigation().stop();
        Vec3d dir = safeGazeDir(elara, owner, s);

        double desiredDist = (s.scene == Scene.GAZE_HEADPAT_HAPPY) ? 0.86 : 0.92;
        glideSafelyInFront(sw, elara, owner, dir, desiredDist, 0.34);
        facePoint(elara, owner.getEyePos());

        if (s.scene == Scene.GAZE_HEADPAT_HAPPY && age % 6 == 0) {
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.88, elara.getZ(), 1, 0.25, 0.12, 0.25, 0.02);
            sw.spawnParticles(new DustParticleEffect(0xFFE082, 0.85f), elara.getX(), elara.getY() + 1.75, elara.getZ(), 2, 0.25, 0.12, 0.25, 0.01);
        } else if (s.scene == Scene.GAZE_HEADPAT_ASK && age % 12 == 0) {
            sw.spawnParticles(new DustParticleEffect(0xFFE082, 0.75f), elara.getX(), elara.getY() + 1.82, elara.getZ(), 2, 0.18, 0.08, 0.18, 0.01);
        }
    }

    /** Gaze Scene 7: Steps neatly right in front of you and brushes imaginary cave dust off your cheek/collar! */
    private static void tickGazeDustBrush(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration || elara.squaredDistanceTo(owner) > 25.0) {
            endScene(elara, owner, s);
            return;
        }
        elara.getNavigation().stop();
        Vec3d dir = safeGazeDir(elara, owner, s);
        glideSafelyInFront(sw, elara, owner, dir, 1.02, 0.32);
        facePoint(elara, owner.getEyePos());
        if (age >= 12 && age <= 42 && age % 6 == 0) {
            Vec3d mid = owner.getEyePos().lerp(elara.getEyePos(), 0.38);
            sw.spawnParticles(new DustParticleEffect(0xFFF0C2, 0.75f), mid.x, mid.y - 0.15, mid.z, 2, 0.12, 0.12, 0.12, 0.01);
        }
        if (!s.kissDelivered && age >= 28) {
            s.kissDelivered = true;
            elara.addAffection(1);
        }
    }

    /** Standing expressive gaze reactions (Pout Scold, Shy Cover-Face Peek, Playful Outfit Twirl). */
    private static void tickGazeStandingReaction(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration || elara.squaredDistanceTo(owner) > 36.0) {
            endScene(elara, owner, s);
            return;
        }
        elara.getNavigation().stop();
        facePoint(elara, owner.getEyePos());
    }

    private static Vec3d safeGazeDir(ElaraEntity elara, ServerPlayerEntity owner, State s) {
        Vec3d dir = s.kissDir;
        if (dir == null || dir.lengthSquared() < 1e-4) {
            dir = elara.getEntityPos().subtract(owner.getEntityPos()).multiply(1.0, 0.0, 1.0);
            if (dir.lengthSquared() < 1e-4) dir = owner.getRotationVector().multiply(1.0, 0.0, 1.0);
            if (dir.lengthSquared() < 1e-4) dir = new Vec3d(0.0, 0.0, 1.0);
            dir = dir.normalize();
            s.kissDir = dir;
        }
        return dir;
    }

    /** Smoothly glides Elara to {@code desiredDist} directly in front of the player without ever clipping into solid blocks! */
    private static void glideSafelyInFront(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner,
                                           Vec3d dir, double desiredDist, double lerpFactor) {
        Vec3d target = new Vec3d(owner.getX() + dir.x * desiredDist, owner.getY(), owner.getZ() + dir.z * desiredDist);
        Vec3d next = elara.getEntityPos().lerp(target, lerpFactor);
        if (sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(next))) {
            elara.setPosition(next.x, next.y, next.z);
        } else {
            // Gently walk velocity toward spot if a block sits behind
            Vec3d d = target.subtract(elara.getEntityPos());
            elara.setVelocity(d.x * 0.25, elara.getVelocity().y, d.z * 0.25);
        }
        elara.velocityDirty = true;
    }

    /**
     * Places ONE clean shared horizontal bridge block ahead across a dry gap (or a gentle 1-block forward step ahead
     * with full headroom) so BOTH Elara AND the hand-held player can walk smoothly across together — NEVER pillars
     * vertically underneath her own feet!
     */
    private static boolean tryPlaceSharedHandHoldBridge(ServerWorld sw, ElaraEntity elara, BlockPos target) {
        if (elara.isTouchingWater() || elara.isSubmergedInWater()) return false;
        BlockPos foot = elara.getBlockPos();
        int dx = target.getX() - foot.getX();
        int dz = target.getZ() - foot.getZ();
        if (dx == 0 && dz == 0) return false;
        Direction dir = Math.abs(dx) >= Math.abs(dz)
            ? (dx >= 0 ? Direction.EAST : Direction.WEST)
            : (dz >= 0 ? Direction.SOUTH : Direction.NORTH);

        BlockPos aheadFoot = foot.offset(dir);
        BlockPos aheadGround = aheadFoot.down();
        BlockPos aheadHead = aheadFoot.up();

        // Case 1: Horizontal gap ahead -> place a clean walkable stepping stone ahead (both walk smoothly across!)
        if (!sw.getBlockState(aheadGround).isSolidBlock(sw, aheadGround)
                && sw.getFluidState(aheadGround).isEmpty()
                && sw.getBlockState(aheadFoot).isReplaceable()
                && sw.getBlockState(aheadHead).isReplaceable()) {
            xyz.apollodorus.elara.combat.AbilityManager.blocks().place(sw, aheadGround, sw.getTime() + 1200L, null);
            elara.swingHand(Hand.MAIN_HAND);
            return true;
        }
        // Case 2: Target is slightly higher (1..3 blocks) & ahead is open -> place a gentle FORWARD diagonal stair step
        // (NEVER directly under her own feet!), leaving full 2-block headroom for both of you to step smoothly up!
        if (target.getY() > foot.getY() && target.getY() - foot.getY() <= 3
                && sw.getFluidState(aheadFoot).isEmpty()
                && sw.getBlockState(aheadFoot).isReplaceable()
                && sw.getBlockState(aheadHead).isReplaceable()
                && sw.getBlockState(aheadHead.up()).isReplaceable()) {
            xyz.apollodorus.elara.combat.AbilityManager.blocks().place(sw, aheadFoot, sw.getTime() + 1200L, null);
            elara.swingHand(Hand.MAIN_HAND);
            return true;
        }
        return false;
    }

    private static void endScene(ElaraEntity elara, ServerPlayerEntity owner, State s) {
        s.scene = Scene.NONE;
        s.targetPos = null;
        s.kissDir = null;
        elara.noClip = false;
        elara.setLeadingChest(false);
        elara.setCuddleSleeping(false);
        if (!elara.isFormTwo() && !elara.isFreeSwimming()) elara.setNoGravity(false);
        if (owner != null) {
            removeHandHoldStepBoost(owner);
            ElaraPlatform.sendToPlayer(owner, CinematicPayload.clear());
            ElaraPlatform.sendToPlayer(owner, InteractPromptPayload.clear());
        }
        if (elara.getTask() == null && !elara.isSleeping()) {
            elara.setActivity("闲着");
        }
    }

    // ==================== DAILY GALGAME CUTE MICRO-ANIMATIONS & MOMENTS ====================

    private static void tickDailyGalgameMoments(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        double distSq = elara.squaredDistanceTo(owner);

        // A. Reunion Cheerful Wave when catching up after being >18 blocks apart!
        if (distSq > 18.0 * 18.0) {
            s.wasFarApart = true;
        } else if (s.wasFarApart && distSq < 5.5 * 5.5) {
            s.wasFarApart = false;
            if (elara.getAnimId() == ElaraEntity.ANIM_NONE) {
                facePoint(elara, owner.getEyePos());
                elara.playAnim(ElaraEntity.ANIM_IDLE_WAVE, 32);
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_REUNION_WAVE, 36, 1.46f, -2.0f, 0.0f, true));
            }
        }

        // B. Thunderstorm Startle & Lean-In (scoot closer beside the player!)
        boolean thunderNow = sw.isThundering() && sw.isSkyVisible(elara.getBlockPos());
        if (thunderNow && !s.wasThundering && distSq <= 14.0 * 14.0 && now - s.lastThunderStartleTick > 1800L) {
            s.lastThunderStartleTick = now;
            elara.playAnim(ElaraEntity.ANIM_THUNDER_STARTLE, 38);
            elara.getNavigation().startMovingTo(owner, ConfigManager.get().behavior.moveSpeed * 1.15);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_THUNDER_CLING, 48, 1.44f, -2.2f, 0.0f, true));
            SpeechBus.speak(elara, pick(elara, THUNDER_LINES));
        }
        s.wasThundering = thunderNow;

        // C. Mutual Eye-Contact Galgame Reactions (7 varied scenes, 2077 cinema framing, 24s built-in CD + anti-loop!)
        // Triggers ONLY when BOTH player stares at Elara AND player is within Elara's facing field of view!
        if (distSq <= 5.5 * 5.5 && elara.getNavigation().isIdle() && !elara.isFreeSwimming()) {
            if (hasMutualEyeContact(elara, owner)) {
                s.lookAwayTicks = 0;
                if (!s.requireLookAwayBeforeNextGaze && (now - s.lastGazeInteractionTick >= GAZE_INTERACTION_COOLDOWN_TICKS)) {
                    s.ownerStareTicks++;
                    if (s.ownerStareTicks >= 24 && elara.getAnimId() == ElaraEntity.ANIM_NONE) {
                        startMutualGazeReaction(sw, elara, owner, s, now);
                        return;
                    }
                }
            } else {
                s.ownerStareTicks = 0;
                s.lookAwayTicks++;
                // Require looking away for at least 0.6s before re-arming so AFK staring NEVER loops back-to-back!
                if (s.lookAwayTicks >= 12) {
                    s.requireLookAwayBeforeNextGaze = false;
                }
            }
        } else {
            s.ownerStareTicks = 0;
            s.lookAwayTicks++;
            if (s.lookAwayTicks >= 12) {
                s.requireLookAwayBeforeNextGaze = false;
            }
        }

        // D. Golden-Hour Sunset Side-by-Side Moment (with warm free-look 2077 cinema bars!)
        long tod = sw.getTimeOfDay() % 24000L;
        if (tod >= 12050L && tod <= 12850L && distSq <= 7.0 * 7.0 && elara.isOwnerStationary()
                && sw.isSkyVisible(elara.getBlockPos()) && now - s.lastSunsetTick > 18000L) {
            s.lastSunsetTick = now;
            elara.playAnim(ElaraEntity.ANIM_IDLE_FIDGET_SWAY, 75);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_SUNSET_MOMENT, 90, 1.46f, -2.5f, 0.0f, true));
            SpeechBus.speak(elara, pick(elara, SUNSET_LINES));
        }

        // E. Organic Galgame Idle Animation Cycle (every 8..14s when relaxing beside you!)
        if (elara.getAnimId() == ElaraEntity.ANIM_NONE && elara.getNavigation().isIdle()
                && !elara.isTouchingWater() && distSq <= 12.0 * 12.0 && now - s.lastIdleMicroTick >= 180L) {
            if (elara.getRandom().nextInt(60) == 0) {
                s.lastIdleMicroTick = now;
                int pick = (s.idleCycleIndex++) % 3;
                switch (pick) {
                    case 0 -> elara.playAnim(ElaraEntity.ANIM_IDLE_BOOK_READ, 75);    // Form 1 reads her Floating Grimoire!
                    case 1 -> elara.playAnim(ElaraEntity.ANIM_IDLE_FIDGET_SWAY, 65);  // Hands behind back gentle playful sway
                    default -> elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 42);  // Cute lazy overhead stretch
                }
            }
        }
    }

    // ==================== SPATIAL HELPERS ====================

    private static Vec3d findBestBedsideSpot(ServerWorld sw, BlockPos bedPos, ServerPlayerEntity owner) {
        BlockState st = sw.getBlockState(bedPos);
        Direction bedFacing = (st.isIn(BlockTags.BEDS) && st.contains(BedBlock.FACING)) ? st.get(BedBlock.FACING) : Direction.NORTH;
        Direction[] sides = { bedFacing.rotateYClockwise(), bedFacing.rotateYCounterclockwise(), bedFacing.getOpposite(), bedFacing };
        for (Direction d : sides) {
            BlockPos cand = bedPos.offset(d);
            if (sw.getBlockState(cand).getCollisionShape(sw, cand).isEmpty()
                    && sw.getBlockState(cand.up()).getCollisionShape(sw, cand.up()).isEmpty()) {
                return new Vec3d(cand.getX() + 0.5, cand.getY(), cand.getZ() + 0.5);
            }
        }
        return owner.getEntityPos().add(0.8, 0.0, 0.0);
    }

    private record CuddlePlacement(Vec3d pos, float yaw, int sideSign) {}

    /**
     * Places Elara gently curled parallel to the player's bed (head aligned at the exact pillow end!),
     * with {@code sideSign} rolling her face &amp; shoulders tenderly inward toward the player's pillow!
     */
    private static CuddlePlacement findBestCuddlePlacement(ServerWorld sw, BlockPos bedPos, ServerPlayerEntity owner) {
        BlockState st = sw.getBlockState(bedPos);
        Direction bedFacing = (st.isIn(BlockTags.BEDS) && st.contains(BedBlock.FACING)) ? st.get(BedBlock.FACING) : Direction.NORTH;
        // Entity yaw = bedFacing.getOpposite() so ROT_X(+86°) places her head directly on the bedFacing (pillow) end!
        float parallelYaw = bedFacing.getOpposite().getPositiveHorizontalDegrees();
        Direction cw = bedFacing.rotateYClockwise();
        Direction ccw = bedFacing.rotateYCounterclockwise();

        // 1. Prefer an adjacent second bed if the couple built a double bed!
        if (sw.getBlockState(bedPos.offset(cw)).isIn(BlockTags.BEDS)) {
            BlockPos adj = bedPos.offset(cw);
            return new CuddlePlacement(new Vec3d(adj.getX() + 0.5, adj.getY() + 0.38, adj.getZ() + 0.5), parallelYaw, -1);
        }
        if (sw.getBlockState(bedPos.offset(ccw)).isIn(BlockTags.BEDS)) {
            BlockPos adj = bedPos.offset(ccw);
            return new CuddlePlacement(new Vec3d(adj.getX() + 0.5, adj.getY() + 0.38, adj.getZ() + 0.5), parallelYaw, 1);
        }

        // 2. Single bed: cuddle snugly on whichever side beside the pillow is open!
        if (sw.getBlockState(bedPos.offset(cw)).getCollisionShape(sw, bedPos.offset(cw)).isEmpty()) {
            return new CuddlePlacement(
                new Vec3d(bedPos.getX() + 0.5 + cw.getOffsetX() * 0.82, bedPos.getY() + 0.38, bedPos.getZ() + 0.5 + cw.getOffsetZ() * 0.82),
                parallelYaw, -1);
        }
        if (sw.getBlockState(bedPos.offset(ccw)).getCollisionShape(sw, bedPos.offset(ccw)).isEmpty()) {
            return new CuddlePlacement(
                new Vec3d(bedPos.getX() + 0.5 + ccw.getOffsetX() * 0.82, bedPos.getY() + 0.38, bedPos.getZ() + 0.5 + ccw.getOffsetZ() * 0.82),
                parallelYaw, 1);
        }
        return new CuddlePlacement(new Vec3d(bedPos.getX() + 0.5, bedPos.getY() + 0.42, bedPos.getZ() + 0.5), parallelYaw, 1);
    }

    private static void facePoint(ElaraEntity elara, Vec3d target) {
        double dx = target.x - elara.getX();
        double dz = target.z - elara.getZ();
        if (dx * dx + dz * dz < 1e-5) return;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        elara.setYaw(yaw);
        elara.setBodyYaw(yaw);
        elara.setHeadYaw(yaw);
        elara.getLookControl().lookAt(target.x, target.y, target.z, 45f, 45f);
    }

    private static String pick(ElaraEntity elara, String[] lines) {
        return lines[elara.getRandom().nextInt(lines.length)];
    }
}
