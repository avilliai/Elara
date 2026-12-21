package xyz.apollodorus.elara.entity;

import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BedPart;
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
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ai.MemoryStore;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.combat.ElaraCombatEngine;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.work.WorkUtil;
import xyz.apollodorus.elara.net.CinematicPayload;
import xyz.apollodorus.elara.net.InteractPromptPayload;
import xyz.apollodorus.elara.platform.ElaraPlatform;

import java.util.Collections;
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
        HOLD_HAND_CHEST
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
        long lastStareSpeechTick = Long.MIN_VALUE / 2;
        long lastThunderStartleTick = Long.MIN_VALUE / 2;
        long lastSunsetTick = Long.MIN_VALUE / 2;
        long lastPeekTick = Long.MIN_VALUE / 2;
        int ownerStareTicks = 0;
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

    private static final String[] STARE_LINES = {
        "干嘛一直盯着我看呀…我脸上沾了煤灰吗？",
        "嗯？看我看入神了？再看收费咯~",
        "怎么啦，突然这么认真地看着我，怪不好意思的…"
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
            s.sceneDuration = 360; // up to 18s to walk together to the chest
            elara.setLeadingChest(true);
            elara.playAnim(ElaraEntity.ANIM_HOLD_HAND_WALK, 360);
            elara.setActivity("牵着你的手去看宝箱");
            ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), "牵手中 · 正带你走向宝箱（潜行可松开）", 360));
            // Free-look 2077 warm cinema letterbox for the entire hand-in-hand walk to the chest!
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_HAND_HOLD_WALK, 360, 1.44f, -2.4f, 0.0f, true));
            ElaraCombatEngine.playSfx((ServerWorld) elara.getEntityWorld(), elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.65f);
            SpeechBus.speak(elara, "嘿嘿，抓稳咯，就在前面不远！");
            return true;
        }

        if (s.scene == Scene.OFFER_HAND_BED && s.targetPos != null) {
            s.scene = Scene.HOLD_HAND_BED;
            s.sceneStartTick = now;
            s.sceneDuration = 360;
            elara.playAnim(ElaraEntity.ANIM_HOLD_HAND_WALK, 360);
            elara.setActivity("牵着你的手一起去睡");
            ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), "牵手中 · 正一起回屋睡觉（潜行可松开）", 360));
            // Free-look 2077 cozy cinema letterbox while walking hand-in-hand home to bed!
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_HAND_HOLD_WALK, 360, 1.44f, -2.4f, 0.0f, true));
            ElaraCombatEngine.playSfx((ServerWorld) elara.getEntityWorld(), elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.55f);
            SpeechBus.speak(elara, "走吧走吧，好困呀~");
            return true;
        }

        if (s.scene == Scene.HOLD_HAND_CHEST || s.scene == Scene.HOLD_HAND_BED) {
            endScene(elara, owner, s);
            SpeechBus.speak(elara, "好呀先松开手，有需要随时叫我~");
            return true;
        }
        return false;
    }

    /** Triggered when Elara notices an interesting unopened chest away from home! */
    public static boolean offerHandForChest(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, BlockPos chestPos) {
        if (sw == null || elara == null || owner == null || chestPos == null) return false;
        if (elara.getTarget() != null || elara.isFormTwo() || elara.isSleeping() || owner.isSleeping()) return false;
        if (owner.isSubmergedInWater() || elara.squaredDistanceTo(owner) > 22.0 * 22.0) return false;
        if (chestPos.getSquaredDistance(owner.getBlockPos()) < 25.0) return false; // already standing right next to it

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

        // Wait gently if player falls slightly behind; otherwise lead smoothly at romantic walking pace
        double pairDist = elara.distanceTo(owner);
        if (pairDist > 9.0) {
            endScene(elara, owner, s);
            return;
        }
        if (pairDist > 2.8) {
            // Gently pull player along hand-in-hand so walking together feels cohesive & effortless!
            Vec3d toElara = elara.getEntityPos().subtract(owner.getEntityPos()).multiply(1.0, 0.0, 1.0);
            if (toElara.lengthSquared() > 1e-4) {
                Vec3d pull = toElara.normalize().multiply(0.16);
                Vec3d ov = owner.getVelocity();
                owner.setVelocity(ov.x * 0.55 + pull.x, ov.y, ov.z * 0.55 + pull.z);
                owner.velocityDirty = true;
                owner.networkHandler.sendPacket(new net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket(owner));
            }
            elara.getNavigation().stop();
            elara.getLookControl().lookAt(owner, 30f, 30f);
        } else if (age % 8 == 0) {
            elara.getNavigation().startMovingTo(dest.x, dest.y, dest.z, ConfigManager.get().behavior.moveSpeed * 0.92);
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
            default -> {}
        }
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

        // C. Stare-Back Affectionate Head Tilt when player stares right at Elara from <= 5.5 blocks!
        if (distSq <= 5.5 * 5.5 && elara.getNavigation().isIdle()) {
            Vec3d toElara = elara.getEyePos().subtract(owner.getEyePos());
            if (toElara.lengthSquared() > 0.25) {
                double dot = owner.getRotationVector().normalize().dotProduct(toElara.normalize());
                if (dot > 0.945) {
                    s.ownerStareTicks++;
                    if (s.ownerStareTicks == 28 && elara.getAnimId() == ElaraEntity.ANIM_NONE) {
                        facePoint(elara, owner.getEyePos());
                        elara.playAnim(ElaraEntity.ANIM_IDLE_HEAD_TILT, 48);
                        if (now - s.lastStareSpeechTick > 1800L && elara.getRandom().nextDouble() < 0.45) {
                            s.lastStareSpeechTick = now;
                            SpeechBus.speak(elara, pick(elara, STARE_LINES));
                        }
                    }
                } else {
                    s.ownerStareTicks = 0;
                }
            }
        } else {
            s.ownerStareTicks = 0;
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
