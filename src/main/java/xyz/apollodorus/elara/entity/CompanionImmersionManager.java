package xyz.apollodorus.elara.entity;

import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FoodComponent;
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
import xyz.apollodorus.elara.ai.DynamicCompanionLines;
import xyz.apollodorus.elara.ai.MemoryStore;
import xyz.apollodorus.elara.ai.OfflineLineBank;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.combat.ElaraCombatEngine;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.work.PathAssist;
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
 * Cyberpunk 2077-Style First-Person Immersion &amp; Galgame Companion Interaction Director (always active, zero combat interference!):
 * <ul>
 *   <li><b>Dynamic AI + 5,900+ Offline Line Bank</b>: every daily &amp; intimate interaction uses {@link DynamicCompanionLines}
 *       so she never repeats canned lines!</li>
 *   <li><b>Underwater Oxygen Rescue Kiss (ZERO CD)</b>: eye-to-eye close-up embrace &amp; kiss refilling 100% air!</li>
 *   <li><b>Goodnight Kiss + Side-by-Side Bed Cuddle + Morning Breakfast</b>.</li>
 *   <li><b>Hands-Free Hand-Holding (Chest &amp; Bedtime)</b> with Dual Starlight Pillar Lift &amp; 2-wide bridges!</li>
 *   <li><b>Seated Lap Cuddle ({@code LAP_CUDDLE})</b>: crouch near her looking at her for 0.8s (or accept her invite) ->
 *       lowers your first-person camera into a cozy seated view with her curled in your lap; Right-Click to pat her head
 *       ({@code ANIM_LAP_HEADPAT}), Left-Click (zero damage!) to tickle &amp; tease her ({@code ANIM_LAP_TICKLE})!</li>
 *   <li><b>Behind-the-Back Tease ({@code BEHIND_TEASE})</b>: walking quietly behind her offers Left-Click Shoulder Poke
 *       Startle (2077 turnaround close-up!) &amp; Right-Click Hug From Behind!</li>
 *   <li><b>7 Mutual Eye-Contact Galgame Reactions</b> (strictly requires player inside Elara's facing FOV + 24s CD + look-away reset,
 *       with zero early forced no-camera poses!): Pull-Hand Kiss, Pout Scold, Warm Hug, Headpat Ask, Shy Peek, Dust Brush, Ear Whisper!</li>
 *   <li><b>Living Daily 2077 Moments</b>: Rain Shelter shake-off, Midnight/Campfire Stargaze, Hunger Care meal handoff,
 *       Sunset Watch, Thunderstorm Lean-in, Reunion Wave, and Form 1 Floating Grimoire reading!</li>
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
        // Mutual Eye-Contact Galgame Scenes (strictly mutual FOV + 24s CD + anti-loop!)
        GAZE_PULL_KISS,
        GAZE_POUT_SCOLD,
        GAZE_EMBRACE_HUG,
        GAZE_HEADPAT_ASK,
        GAZE_HEADPAT_HAPPY,
        GAZE_SHY_PEEK,
        GAZE_DUST_BRUSH,
        GAZE_WHISPER_EAR,
        // Seated Lap Cuddle (Right-Click = Headpat, Left-Click = Tickle, Jump/Move = Stand up!)
        LAP_CUDDLE,
        // Behind-the-Back Tease Reactions
        BEHIND_POKE_STARTLE,
        BEHIND_BACK_HUG,
        // Caring Meal Handoff
        HUNGER_FEED
    }

    /** Built-in cooldown between mutual-gaze reactions (24s — varied, never loops on continuous staring!). */
    private static final long GAZE_INTERACTION_COOLDOWN_TICKS = 480L;
    /** Built-in cooldown between behind-the-back tease reactions (16s). */
    private static final long BEHIND_TEASE_COOLDOWN_TICKS = 320L;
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
        Vec3d lapAnchorOwnerPos = null;
        float cuddleYaw = 0.0f;
        boolean kissDelivered = false;
        boolean sleptTogether = false;
        boolean ownerWasSleeping = false;
        long lastBedtimeInviteDay = -1L;
        long lastBedtimeCheckTick = 0L;
        long lastChestOfferTick = Long.MIN_VALUE / 2;
        long lastIdleMicroTick = 0L;
        long lastGazeInteractionTick = Long.MIN_VALUE / 2;
        long lastBehindTeaseTick = Long.MIN_VALUE / 2;
        long lastLapActionTick = Long.MIN_VALUE / 2;
        long lastThunderStartleTick = Long.MIN_VALUE / 2;
        long lastSunsetTick = Long.MIN_VALUE / 2;
        long lastRainShelterTick = Long.MIN_VALUE / 2;
        long lastStargazeTick = Long.MIN_VALUE / 2;
        long lastHungerFeedTick = Long.MIN_VALUE / 2;
        long lastPeekTick = Long.MIN_VALUE / 2;
        long lastBehindPromptTick = 0L;
        int ownerStareTicks = 0;
        int ownerCrouchSitTicks = 0;
        int lookAwayTicks = 20;
        boolean requireLookAwayBeforeNextGaze = false;
        boolean showingBehindPrompt = false;
        final PathAssist holdHandAssist = new PathAssist();
        int holdHandStuckTicks = 0;
        final List<Scene> gazeDeck = new ArrayList<>();
        Scene lastGazeScene = Scene.NONE;
        boolean wasFarApart = false;
        boolean wasThundering = false;
        boolean wasInRain = false;
        int idleCycleIndex = 0;
    }

    public static void cleanup(UUID elaraUuid) {
        STATES.remove(elaraUuid);
        OfflineLineBank.cleanup(elaraUuid);
    }

    /** True while Elara is actively running an intimate, lap-cuddle, tease, or hand-holding sequence. */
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
     * Zero-damage playful Left-Click interaction handler (called from {@code AttackEntityCallback}!).
     * <ul>
     *   <li>During {@code LAP_CUDDLE}: <b>Tickles her playfully in your lap</b> ({@code ANIM_LAP_TICKLE} + giggling bounce)!</li>
     *   <li>When standing/walking behind her back (&le;2.5m, out of combat): <b>Pokes her shoulder to startle her</b>
     *       ({@code BEHIND_POKE_STARTLE} + 2077 turnaround pouting close-up)!</li>
     * </ul>
     */
    public static boolean tryHandleOwnerLeftClickTease(ServerPlayerEntity owner, ElaraEntity elara) {
        if (owner == null || elara == null || !elara.isAlive() || elara.isFormTwo()) return false;
        if (elara.getTarget() != null || elara.isSleeping() || elara.isFreeSwimming()) return false;
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return false;

        State s = STATES.computeIfAbsent(elara.getUuid(), k -> new State());
        long now = sw.getTime();

        // 1. Tickle her playfully while she's curled in your lap!
        if (s.scene == Scene.LAP_CUDDLE) {
            if (now - s.lastLapActionTick < 24L) return true; // always swallow damage in lap cuddle!
            s.lastLapActionTick = now;
            s.sceneStartTick = now; // extend cozy lap session while actively playing!
            owner.swingHand(Hand.MAIN_HAND, true);
            elara.playAnim(ElaraEntity.ANIM_LAP_TICKLE, 40);
            elara.setActivity("在怀里被挠痒痒笑个不停");
            elara.addAffection(1);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_LAP_TICKLE, 38, 0.90f, -9.0f, 3.2f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.25, elara.getZ(), 4, 0.35, 0.2, 0.35, 0.04);
            sw.spawnParticles(new DustParticleEffect(0xFFE082, 1.0f), elara.getX(), elara.getY() + 0.95, elara.getZ(), 10, 0.35, 0.25, 0.35, 0.03);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 0.9, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.72f, 1.92f);
            DynamicCompanionLines.speak(elara, "lap_tickle", "她正乖乖躺在你怀里，你突然坏心眼地挠她腰窝痒痒，她笑得缩成一团求饶");
            return true;
        }

        // 2. Behind-the-Back Shoulder Poke Startle (only when owner is unarmed or light-tapping behind her back!)
        if (s.scene == Scene.NONE && isOwnerBehindElara(elara, owner) && now - s.lastBehindTeaseTick >= BEHIND_TEASE_COOLDOWN_TICKS) {
            s.lastBehindTeaseTick = now;
            s.scene = Scene.BEHIND_POKE_STARTLE;
            s.sceneStartTick = now;
            s.sceneDuration = 54;
            s.showingBehindPrompt = false;
            owner.swingHand(Hand.MAIN_HAND, true);
            elara.getNavigation().stop();
            elara.setVelocity(0.0, 0.22, 0.0); // Cute tiny startled hop!
            elara.velocityDirty = true;
            facePoint(elara, owner.getEyePos());
            elara.playAnim(ElaraEntity.ANIM_BEHIND_POKE_STARTLE, 54);
            elara.setActivity("被你从背后吓了一跳");
            ElaraPlatform.sendToPlayer(owner, InteractPromptPayload.clear());
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_TEASE_REACTION, 48, 1.46f, -7.2f, -2.4f, true));
            sw.spawnParticles(new DustParticleEffect(0xFFE082, 1.1f), elara.getX(), elara.getY() + 1.85, elara.getZ(), 8, 0.3, 0.2, 0.3, 0.04);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.4, elara.getZ(),
                SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.PLAYERS, 0.55f, 1.65f);
            DynamicCompanionLines.speak(elara, "behind_poke_startle", "玩家悄咪咪走到你身后突然戳你肩膀吓唬你，你吓得小跳一下回头鼓起脸埋怨");
            return true;
        }
        return false;
    }

    /**
     * Called when the owner right-clicks Elara (non-sneaking).
     * Returns {@code true} if the right-click triggered an immersion action (accept hand / headpat / lap headpat / behind hug),
     * suppressing the backpack GUI so interactions feel seamless! (Shift+Right-Click ALWAYS opens backpack!)
     */
    public static boolean tryHandleOwnerInteract(ServerPlayerEntity owner, ElaraEntity elara) {
        if (owner == null || elara == null) return false;
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return false;
        State s = STATES.computeIfAbsent(elara.getUuid(), k -> new State());
        long now = sw.getTime();

        // Interactive Lap Cuddle Right-Click -> Tender Headpat (works whether player still holds Shift or released it!)
        if (s.scene == Scene.LAP_CUDDLE) {
            if (now - s.lastLapActionTick < 22L) return true;
            s.lastLapActionTick = now;
            s.sceneStartTick = now; // extend cozy lap session!
            owner.swingHand(Hand.MAIN_HAND, true);
            elara.playAnim(ElaraEntity.ANIM_LAP_HEADPAT, 44);
            elara.setActivity("窝在你怀里享受摸头");
            elara.addAffection(2);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_LAP_CUDDLE, 260, 0.92f, -8.5f, 2.2f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.28, elara.getZ(), 6, 0.30, 0.16, 0.30, 0.03);
            sw.spawnParticles(new DustParticleEffect(0xFFE082, 0.95f), elara.getX(), elara.getY() + 1.15, elara.getZ(), 8, 0.3, 0.16, 0.3, 0.02);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.7f, 1.68f);
            DynamicCompanionLines.speak(elara, "lap_headpat", "她正蜷在你怀里，你温柔地抚摸她的头发，她舒服得像小猫一样蹭你的手心");
            return true;
        }

        if (owner.isSneaking()) return false;

        if (s.scene == Scene.OFFER_HAND_CHEST && s.targetPos != null) {
            s.scene = Scene.HOLD_HAND_CHEST;
            s.sceneStartTick = now;
            s.sceneDuration = 460;
            s.holdHandStuckTicks = 0;
            s.holdHandAssist.reset();
            elara.setLeadingChest(true);
            elara.playAnim(ElaraEntity.ANIM_HOLD_HAND_WALK, 460);
            elara.setActivity("牵着你的手去看宝箱");
            applyHandHoldStepBoost(owner);
            ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), "牵手中 · 可松开键盘跟她走（潜行松手）", 460));
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_HAND_HOLD_WALK, 460, 1.44f, -2.4f, 0.0f, true));
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.65f);
            DynamicCompanionLines.speak(elara, "hand_walk_start_chest", "玩家拉住你的手，你开心地牵着他带他走向发现的宝箱");
            return true;
        }

        if (s.scene == Scene.OFFER_HAND_BED && s.targetPos != null) {
            s.scene = Scene.HOLD_HAND_BED;
            s.sceneStartTick = now;
            s.sceneDuration = 460;
            s.holdHandStuckTicks = 0;
            s.holdHandAssist.reset();
            elara.playAnim(ElaraEntity.ANIM_HOLD_HAND_WALK, 460);
            elara.setActivity("牵着你的手一起去睡");
            applyHandHoldStepBoost(owner);
            ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), "牵手中 · 可松开键盘跟她回屋（潜行松手）", 460));
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_HAND_HOLD_WALK, 460, 1.44f, -2.4f, 0.0f, true));
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.55f);
            DynamicCompanionLines.speak(elara, "hand_walk_start_bed", "夜深了玩家牵住你的手，你困倦又幸福地领着他一起回屋睡觉");
            return true;
        }

        if (s.scene == Scene.HOLD_HAND_CHEST || s.scene == Scene.HOLD_HAND_BED) {
            endScene(elara, owner, s);
            SpeechBus.speak(elara, "好呀先松开手，有需要随时叫我~");
            return true;
        }

        // Interactive Standing Headpat!
        if (s.scene == Scene.GAZE_HEADPAT_ASK) {
            s.scene = Scene.GAZE_HEADPAT_HAPPY;
            s.sceneStartTick = now;
            s.sceneDuration = 48;
            owner.swingHand(Hand.MAIN_HAND, true);
            elara.playAnim(ElaraEntity.ANIM_HEADPAT_HAPPY, 48);
            elara.setActivity("开心地被摸头中");
            elara.addAffection(2);
            ElaraPlatform.sendToPlayer(owner, InteractPromptPayload.clear());
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_GAZE_HEADPAT, 46, 1.44f, -8.5f, 2.2f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.88, elara.getZ(), 7, 0.32, 0.18, 0.32, 0.03);
            sw.spawnParticles(new DustParticleEffect(0xFFE082, 1.0f), elara.getX(), elara.getY() + 1.75, elara.getZ(), 10, 0.35, 0.2, 0.35, 0.02);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.4, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.75f, 1.72f);
            DynamicCompanionLines.speak(elara, "gaze_headpat_happy", "你伸手摸了摸她的头，她开心地眯起眼蹭你的掌心");
            return true;
        }

        // Interactive Behind-the-Back Surprise Hug (only when right behind her back & not sneaking; Shift+Right-Click ALWAYS opens backpack!)
        if (s.scene == Scene.NONE && !elara.isFormTwo() && elara.getTarget() == null && !elara.isSleeping()
                && !elara.isFreeSwimming() && isOwnerBehindElara(elara, owner)
                && now - s.lastBehindTeaseTick >= BEHIND_TEASE_COOLDOWN_TICKS) {
            s.lastBehindTeaseTick = now;
            s.scene = Scene.BEHIND_BACK_HUG;
            s.sceneStartTick = now;
            s.sceneDuration = 60;
            s.kissDelivered = false;
            s.showingBehindPrompt = false;
            Vec3d dir = elara.getEntityPos().subtract(owner.getEntityPos()).multiply(1.0, 0.0, 1.0);
            s.kissDir = dir.lengthSquared() > 1e-4 ? dir.normalize() : owner.getRotationVector().multiply(1, 0, 1).normalize();
            elara.getNavigation().stop();
            elara.playAnim(ElaraEntity.ANIM_BEHIND_HUG_SHY, 60);
            elara.setActivity("被你从背后轻轻抱住");
            elara.addAffection(2);
            ElaraPlatform.sendToPlayer(owner, InteractPromptPayload.clear());
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_GAZE_HUG, 56, 1.44f, -9.8f, 2.8f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.82, elara.getZ(), 6, 0.3, 0.18, 0.3, 0.03);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.3, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.52f);
            DynamicCompanionLines.speak(elara, "behind_back_hug", "玩家悄咪咪从背后温柔抱住了你，你脸红心跳漏拍却又顺势靠在他胸口");
            return true;
        }
        return false;
    }

    /** Triggered when Elara notices an interesting unopened chest away from home! */
    public static boolean offerHandForChest(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, BlockPos chestPos) {
        if (sw == null || elara == null || owner == null || chestPos == null) return false;
        if (elara.getTarget() != null || elara.isFormTwo() || elara.isSleeping() || owner.isSleeping()) return false;
        if (owner.isSubmergedInWater() || elara.isFreeSwimming() || elara.squaredDistanceTo(owner) > 22.0 * 22.0) return false;
        if (chestPos.getSquaredDistance(owner.getBlockPos()) < 25.0) return false;

        State s = STATES.computeIfAbsent(elara.getUuid(), k -> new State());
        long now = sw.getTime();
        if (s.scene != Scene.NONE || now - s.lastChestOfferTick < 900L) return false;

        s.lastChestOfferTick = now;
        s.scene = Scene.OFFER_HAND_CHEST;
        s.sceneStartTick = now;
        s.sceneDuration = 320;
        s.targetPos = chestPos.toImmutable();
        elara.setLeadingChest(true);
        elara.setActivity("发现宝箱，等你牵手");
        DynamicCompanionLines.speak(elara, "chest_offer", "你在野外遗迹发现了没开过的宝箱，兴奋地跑回玩家面前伸手想牵着他去开盲盒");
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
        elara.playAnim(ElaraEntity.ANIM_IDLE_TIPTOE_PEEK, 38);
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

        // Combat / danger safety abort: never interfere with fighting or trap the player!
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

        // 4. Direct On-Demand Lap Cuddle Trigger: hold Sneak close in front of Elara looking at her for ~0.8s!
        if (!inDanger && !sleepingNow && !owner.isSubmergedInWater() && !elara.isFreeSwimming()
                && !elara.isSleeping() && owner.isOnGround() && elara.isOnGround()) {
            if (owner.isSneaking() && elara.squaredDistanceTo(owner) <= 2.4 * 2.4 && hasMutualEyeContact(elara, owner)) {
                s.ownerCrouchSitTicks++;
                if (s.ownerCrouchSitTicks >= 16) {
                    s.ownerCrouchSitTicks = 0;
                    startLapCuddle(sw, elara, owner, s, now);
                    return;
                }
            } else {
                s.ownerCrouchSitTicks = 0;
            }
        } else {
            s.ownerCrouchSitTicks = 0;
        }

        // 5. Nighttime Home Bedtime Hand-Hold Invitation
        if (!inDanger && !sleepingNow && !owner.isSubmergedInWater() && elara.getTask() == null) {
            maybeTriggerNightBedtimeInvite(sw, elara, owner, s, now);
        }

        // 6. Daily Interactive 2077 Moments (Mutual Gaze, Behind-Tease Prompt, Rain Shelter, Stargaze, Hunger Feed!)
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

        Vec3d playerEye = owner.getEyePos();
        Vec3d startPos = new Vec3d(playerEye.x + dir.x * 1.38, playerEye.y - 1.48, playerEye.z + dir.z * 1.38);

        elara.setPosition(startPos.x, startPos.y, startPos.z);
        elara.setVelocity(Vec3d.ZERO);
        facePoint(elara, playerEye);
        elara.playAnim(ElaraEntity.ANIM_UNDERWATER_KISS, 58);
        elara.setActivity("水下给你渡气");

        ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
            elara.getId(), CinematicPayload.SCENE_UNDERWATER_KISS, 56, 1.48f, -11.5f, 3.0f, true));
        ElaraCombatEngine.playSfx(sw, startPos.x, startPos.y + 1.3, startPos.z,
            SoundEvents.ENTITY_DOLPHIN_SWIM, SoundCategory.PLAYERS, 0.7f, 1.35f);
    }

    private static void tickUnderwaterKiss(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (!owner.isSubmergedInWater() || age >= s.sceneDuration) {
            elara.noClip = false;
            if (elara.isInsideWall()) {
                elara.setPosition(elara.getX(), owner.getY(), elara.getZ());
            }
            endScene(elara, owner, s);
            if (s.kissDelivered) {
                elara.playAnim(ElaraEntity.ANIM_SHY_BLUSH, 32);
                DynamicCompanionLines.speak(elara, "underwater_kiss", "你在水底游过来亲吻玩家帮他渡满了氧气，上浮分开后既害羞又关心他别乱憋气");
            }
            return;
        }

        elara.setSwimmingDive(false);
        elara.setNoGravity(true);
        elara.noClip = true;
        Vec3d dir = safeGazeDir(elara, owner, s);

        double desiredDist;
        if (age < 12) {
            desiredDist = 1.38 - (age / 12.0) * 0.54;
        } else if (age <= 38) {
            double u = Math.sin(((age - 12) / 26.0) * Math.PI);
            desiredDist = 0.84 - u * 0.10;
        } else {
            desiredDist = 0.84 + ((age - 38) / 20.0) * 0.34;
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

        if (age % 2 == 0) {
            Vec3d mid = playerEye.lerp(elara.getEyePos(), 0.5);
            sw.spawnParticles(ParticleTypes.BUBBLE, mid.x, mid.y - 0.08, mid.z, 3, 0.25, 0.22, 0.25, 0.05);
            if (age >= 16 && age <= 40 && age % 4 == 0) {
                sw.spawnParticles(ParticleTypes.HEART, mid.x, mid.y + 0.16, mid.z, 1, 0.16, 0.10, 0.16, 0.02);
                sw.spawnParticles(new DustParticleEffect(0xA8ECFF, 1.0f), mid.x, mid.y, mid.z, 3, 0.25, 0.18, 0.25, 0.01);
            }
        }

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

        Vec3d sidePos = findBestBedsideSpot(sw, bedPos, owner);
        elara.requestTeleport(sidePos.x, sidePos.y, sidePos.z);
        elara.setVelocity(Vec3d.ZERO);
        facePoint(elara, owner.getEyePos());
        elara.playAnim(ElaraEntity.ANIM_GOODNIGHT_KISS, 46);
        elara.setActivity("跟你说晚安");

        ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
            elara.getId(), CinematicPayload.SCENE_GOODNIGHT_KISS, 44, 1.38f, -9.0f, -2.6f, true));
        DynamicCompanionLines.speak(elara, "goodnight_kiss", "玩家刚躺上床，你走到床边俯身亲吻他道晚安，准备躺在他枕头边一起睡");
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

        Vec3d standSpot = findBestBedsideSpot(sw, owner.getBlockPos(), owner);
        elara.requestTeleport(standSpot.x, standSpot.y, standSpot.z);
        facePoint(elara, owner.getEyePos());
        elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 38);

        ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
            elara.getId(), CinematicPayload.SCENE_MORNING_WAKE, 38, 1.46f, -5.5f, 1.4f, true));

        if (giveBreakfast) {
            String mealName = grantRandomBreakfast(elara, owner);
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.85, elara.getZ(), 4, 0.3, 0.2, 0.3, 0.02);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.7f, 1.45f);
            DynamicCompanionLines.speak(elara, "morning_breakfast",
                "早晨刚和玩家一起醒来，你伸了个懒腰并把准备好的热乎早餐递给他",
                Map.of("meal", mealName),
                "早安呀~ 刚睡醒吗？我顺手给你准备了「" + mealName + "」，趁热吃吧~");
            MemoryStore.record(elara, "早上一起醒来，给他准备了「" + mealName + "」当早餐。");
        }
    }

    private static String grantRandomBreakfast(ElaraEntity elara, ServerPlayerEntity owner) {
        int roll = elara.getRandom().nextInt(8);
        return switch (roll) {
            case 0 -> { owner.giveItemStack(new ItemStack(Items.BREAD, 2)); owner.giveItemStack(new ItemStack(Items.HONEY_BOTTLE, 1)); yield "蜂蜜烤面包"; }
            case 1 -> { owner.giveItemStack(new ItemStack(Items.COOKIE, 4)); owner.giveItemStack(new ItemStack(Items.MILK_BUCKET, 1)); yield "热牛奶配曲奇"; }
            case 2 -> { owner.giveItemStack(new ItemStack(Items.COOKED_SALMON, 2)); owner.giveItemStack(new ItemStack(Items.SWEET_BERRIES, 4)); yield "香煎三文鱼配浆果"; }
            case 3 -> { owner.giveItemStack(new ItemStack(Items.GOLDEN_CARROT, 3)); yield "金胡萝卜元气早点"; }
            case 4 -> { owner.giveItemStack(new ItemStack(Items.PUMPKIN_PIE, 1)); owner.giveItemStack(new ItemStack(Items.SWEET_BERRIES, 3)); yield "南瓜派甜点早茶"; }
            case 5 -> { owner.giveItemStack(new ItemStack(Items.COOKED_BEEF, 2)); owner.giveItemStack(new ItemStack(Items.BAKED_POTATO, 2)); yield "炭烤牛排配烤土豆"; }
            case 6 -> { owner.giveItemStack(new ItemStack(Items.COOKED_PORKCHOP, 2)); owner.giveItemStack(new ItemStack(Items.APPLE, 2)); yield "香烤猪排配苹果"; }
            default -> { owner.giveItemStack(new ItemStack(Items.COOKIE, 3)); owner.giveItemStack(new ItemStack(Items.GLOW_BERRIES, 3)); yield "发光浆果小饼干"; }
        };
    }

    // ==================== SCENE 3: SEATED LAP CUDDLE (HEADPAT & TICKLE DUAL INTERACTION!) ====================

    private static void startLapCuddle(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        s.scene = Scene.LAP_CUDDLE;
        s.sceneStartTick = now;
        s.sceneDuration = 360; // refreshes whenever you pat her head or tickle her!
        s.lastLapActionTick = now - 30L;
        s.lapAnchorOwnerPos = owner.getEntityPos();

        Vec3d look = owner.getRotationVector().multiply(1.0, 0.0, 1.0);
        if (look.lengthSquared() < 1e-4) look = new Vec3d(0.0, 0.0, 1.0);
        s.kissDir = look.normalize();

        elara.getNavigation().stop();
        elara.setVelocity(Vec3d.ZERO);
        elara.setLapSitting(true);
        glideSafelyInFront(sw, elara, owner, s.kissDir, 0.78, 0.85);
        facePoint(elara, owner.getEyePos());
        elara.playAnim(ElaraEntity.ANIM_LAP_NESTLE, 260);
        elara.setActivity("窝在你怀里休息");

        // 2077 Seated First-Person Camera Drop (-0.44m!) looking warmly down at her curled in your lap!
        ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
            elara.getId(), CinematicPayload.SCENE_LAP_CUDDLE, 260, 0.90f, -7.8f, 1.8f, true));
        ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(
            elara.getId(), "右键：摸摸头  ·  左键轻点：挠痒痒捉弄她  ·  跳跃/走开：起身", 340));
        sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.25, elara.getZ(), 4, 0.25, 0.15, 0.25, 0.02);
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 0.9, elara.getZ(),
            SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.55f);
        DynamicCompanionLines.speak(elara, "lap_cuddle_start", "玩家蹲坐下来休息，你开心地蜷进他怀里靠着他撒娇");
    }

    private static void tickLapCuddle(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        boolean jumpedUp = !owner.isOnGround() && owner.getVelocity().y > 0.14;
        boolean walkedAway = s.lapAnchorOwnerPos != null && owner.getEntityPos().squaredDistanceTo(s.lapAnchorOwnerPos) > 1.85 * 1.85;
        if (age >= s.sceneDuration || jumpedUp || walkedAway || elara.squaredDistanceTo(owner) > 9.0) {
            elara.setLapSitting(false);
            endScene(elara, owner, s);
            elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 28);
            return;
        }

        elara.getNavigation().stop();
        elara.setLapSitting(true);
        Vec3d dir = safeGazeDir(elara, owner, s);
        glideSafelyInFront(sw, elara, owner, dir, 0.78, 0.35);
        facePoint(elara, owner.getEyePos());

        if (elara.getAnimId() == ElaraEntity.ANIM_NONE) {
            elara.playAnim(ElaraEntity.ANIM_LAP_NESTLE, 200);
        }
        if (age % 35 == 0) {
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.25, elara.getZ(), 1, 0.22, 0.10, 0.22, 0.02);
        }
    }

    // ==================== SCENE 4 & 5: HAND-HOLDING (NIGHTTIME BEDTIME & CHEST DISCOVERY) ====================

    private static void maybeTriggerNightBedtimeInvite(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        if (now - s.lastBedtimeCheckTick < 400L) return;
        s.lastBedtimeCheckTick = now;

        long dayTime = sw.getTimeOfDay();
        long tod = dayTime % 24000L;
        if (tod < 12800L || tod > 22400L) return;
        long dayNum = dayTime / 24000L;
        if (s.lastBedtimeInviteDay == dayNum) return;

        BlockPos home = elara.getHomePos();
        if (home == null) return;
        if (home.getSquaredDistance(owner.getBlockPos()) > 26.0 * 26.0) return;
        if (elara.squaredDistanceTo(owner) > 18.0 * 18.0) return;
        if (elara.getRandom().nextDouble() > 0.18) return;

        BlockPos bed = WorkUtil.findNearestBlock(sw, home, 18, st -> st.isIn(BlockTags.BEDS), Collections.emptySet());
        if (bed == null) return;

        s.lastBedtimeInviteDay = dayNum;
        s.scene = Scene.OFFER_HAND_BED;
        s.sceneStartTick = now;
        s.sceneDuration = 340;
        s.targetPos = bed.toImmutable();
        elara.setActivity("想牵你回屋睡觉");
        DynamicCompanionLines.speak(elara, "night_bed_invite", "夜深了且在家附近，你困得睁不开眼，走过来伸手撒娇邀玩家一起牵手回屋睡觉");
    }

    private static void tickOfferHand(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration || elara.squaredDistanceTo(owner) > 26.0 * 26.0) {
            endScene(elara, owner, s);
            return;
        }

        double distSq = elara.squaredDistanceTo(owner);
        if (distSq > 2.3 * 2.3) {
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

        elara.getNavigation().stop();
        facePoint(elara, owner.getEyePos());
        if (elara.getAnimId() != ElaraEntity.ANIM_OFFER_HAND) {
            elara.playAnim(ElaraEntity.ANIM_OFFER_HAND, (int) Math.max(40, s.sceneDuration - age));
            boolean isBed = s.scene == Scene.OFFER_HAND_BED;
            String prompt = isBed ? "右键拉住她的手 · 一起回屋睡觉" : "右键拉住她的手 · 去看发现的宝箱";
            ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), prompt, (int) Math.max(40, s.sceneDuration - age)));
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

        if (elara.squaredDistanceTo(dest) <= 2.6 * 2.6 && owner.squaredDistanceTo(dest) <= 4.0 * 4.0) {
            endScene(elara, owner, s);
            elara.playAnim(ElaraEntity.ANIM_HAPPY_HOP, 30);
            facePoint(elara, owner.getEyePos());
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_HAND_ARRIVE, 30, 1.46f, -5.5f, isBed ? 1.5f : -1.5f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.85, elara.getZ(), 5, 0.35, 0.2, 0.35, 0.03);
            if (isBed) {
                DynamicCompanionLines.speak(elara, "hand_arrive_bed", "手牵手顺利走到床边，你开心地催玩家快躺上床");
            } else {
                DynamicCompanionLines.speak(elara, "hand_arrive_chest", "手牵手顺利带玩家走到宝箱旁边，兴奋地催他快打开看里面有什么");
            }
            return;
        }

        double pairDist = elara.distanceTo(owner);
        if (pairDist > 10.0) {
            endScene(elara, owner, s);
            return;
        }
        if (owner.fallDistance >= 2.2f && !owner.hasStatusEffect(StatusEffects.SLOW_FALLING)) {
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 40, 0, false, false, false));
        }

        if (pairDist > 3.8) {
            elara.getNavigation().stop();
            elara.getLookControl().lookAt(owner, 30f, 30f);
            if (pairDist > 4.8) {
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
            var b = ConfigManager.get().behavior;
            if (age % 6 == 0) {
                elara.getNavigation().startMovingTo(dest.x, dest.y, dest.z, b.moveSpeed * 0.94);
            }
            var path = elara.getNavigation().getCurrentPath();
            boolean reaches = path != null && path.reachesTarget();
            double dy = s.targetPos.getY() - elara.getY();
            double horizSq = Math.pow(s.targetPos.getX() - elara.getX(), 2) + Math.pow(s.targetPos.getZ() - elara.getZ(), 2);
            boolean needAssist = (elara.getNavigation().isIdle() && !reaches)
                || (dy >= 2.0 && horizSq <= 16.0 && !reaches);
            if (needAssist && elara.squaredDistanceTo(dest) < b.bridgeMaxDistance * b.bridgeMaxDistance) {
                boolean acted = s.holdHandAssist.tickToward(sw, elara, b, s.targetPos);
                if (acted) {
                    s.holdHandStuckTicks = 0;
                } else if (++s.holdHandStuckTicks >= 70) {
                    BlockPos blockedTarget = s.targetPos;
                    endScene(elara, owner, s);
                    facePoint(elara, Vec3d.ofCenter(blockedTarget));
                    SpeechBus.speak(elara, isBed
                        ? "哎呀这边实在绕不过去啦，床就在前面不远~"
                        : "前面实在挖不过去啦，箱子就在我指的方向不远哦~");
                    return;
                }
            } else {
                s.holdHandAssist.reset();
                s.holdHandStuckTicks = 0;
            }
        }

        if (elara.getAnimId() != ElaraEntity.ANIM_HOLD_HAND_WALK) {
            elara.playAnim(ElaraEntity.ANIM_HOLD_HAND_WALK, 120);
        }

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
            case LAP_CUDDLE -> tickLapCuddle(sw, elara, owner, s, now);
            case OFFER_HAND_BED, OFFER_HAND_CHEST -> tickOfferHand(sw, elara, owner, s, now);
            case HOLD_HAND_BED, HOLD_HAND_CHEST -> tickHoldHandWalk(sw, elara, owner, s, now);
            case GAZE_PULL_KISS -> tickGazePullKiss(sw, elara, owner, s, now);
            case GAZE_EMBRACE_HUG -> tickGazeEmbraceHug(sw, elara, owner, s, now);
            case GAZE_HEADPAT_ASK, GAZE_HEADPAT_HAPPY -> tickGazeHeadpat(sw, elara, owner, s, now);
            case GAZE_DUST_BRUSH, GAZE_WHISPER_EAR -> tickGazeCloseStep(sw, elara, owner, s, now);
            case BEHIND_BACK_HUG -> tickBehindBackHug(sw, elara, owner, s, now);
            case GAZE_POUT_SCOLD, GAZE_SHY_PEEK, BEHIND_POKE_STARTLE, HUNGER_FEED -> tickGazeStandingReaction(sw, elara, owner, s, now);
            default -> {}
        }
    }

    // ==================== MUTUAL EYE-CONTACT & BEHIND-BACK INTERACTION ENGINE ====================

    private static boolean hasMutualEyeContact(ElaraEntity elara, ServerPlayerEntity owner) {
        if (elara.isTouchingWater() || owner.isSubmergedInWater() || !elara.canSee(owner)) return false;
        Vec3d ownerEye = owner.getEyePos();
        Vec3d elaraEye = elara.getEyePos();
        Vec3d ownerToElara = elaraEye.subtract(ownerEye);
        double distSq = ownerToElara.lengthSquared();
        if (distSq < 0.36 || distSq > 5.5 * 5.5) return false;

        Vec3d ownerToElaraDir = ownerToElara.normalize();
        double ownerDot = owner.getRotationVector().normalize().dotProduct(ownerToElaraDir);
        if (ownerDot < 0.94) return false;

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

    /** True when the player is standing/walking closely behind Elara's back (rear hemisphere <= 2.55m) facing her! */
    private static boolean isOwnerBehindElara(ElaraEntity elara, ServerPlayerEntity owner) {
        if (elara.squaredDistanceTo(owner) > 2.55 * 2.55) return false;
        Vec3d toElara = elara.getEyePos().subtract(owner.getEyePos());
        if (toElara.lengthSquared() < 0.25) return false;
        // Player is looking toward Elara's back
        if (owner.getRotationVector().normalize().dotProduct(toElara.normalize()) < 0.80) return false;
        // Player is behind Elara's body facing direction
        Vec3d elaraToOwner = owner.getEntityPos().subtract(elara.getEntityPos()).multiply(1.0, 0.0, 1.0);
        if (elaraToOwner.lengthSquared() < 1e-4) return false;
        Vec3d elaraBodyFwd = Vec3d.fromPolar(0.0f, elara.bodyYaw).normalize();
        return elaraBodyFwd.dotProduct(elaraToOwner.normalize()) < -0.20;
    }

    /** 7 curated 2077-framed mutual-gaze scenes (zero early forced/no-camera poses!), shuffled without consecutive repeats! */
    private static Scene nextShuffledGazeScene(ElaraEntity elara, State s) {
        if (s.gazeDeck.isEmpty()) {
            s.gazeDeck.add(Scene.GAZE_PULL_KISS);
            s.gazeDeck.add(Scene.GAZE_POUT_SCOLD);
            s.gazeDeck.add(Scene.GAZE_EMBRACE_HUG);
            s.gazeDeck.add(Scene.GAZE_HEADPAT_ASK);
            s.gazeDeck.add(Scene.GAZE_SHY_PEEK);
            s.gazeDeck.add(Scene.GAZE_DUST_BRUSH);
            s.gazeDeck.add(Scene.GAZE_WHISPER_EAR);
            for (int i = s.gazeDeck.size() - 1; i > 0; i--) {
                int j = elara.getRandom().nextInt(i + 1);
                Scene tmp = s.gazeDeck.get(i);
                s.gazeDeck.set(i, s.gazeDeck.get(j));
                s.gazeDeck.set(j, tmp);
            }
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
        s.requireLookAwayBeforeNextGaze = true;
        s.showingBehindPrompt = false;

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
                DynamicCompanionLines.speak(elara, "gaze_pull_kiss", "和玩家对视久了，你主动拉住他的手往前一拉凑近亲吻过来");
            }
            case GAZE_POUT_SCOLD -> {
                s.sceneDuration = 54;
                elara.playAnim(ElaraEntity.ANIM_GAZE_POUT_SCOLD, 54);
                elara.setActivity("鼓起脸埋怨你摸鱼");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_INTIMATE, 48, 1.46f, -5.8f, -2.0f, true));
                DynamicCompanionLines.speak(elara, "gaze_pout_scold", "玩家一直盯着你不干活，你叉腰有点生气又害羞地埋怨他偷懒摸鱼");
            }
            case GAZE_EMBRACE_HUG -> {
                s.sceneDuration = 62;
                elara.playAnim(ElaraEntity.ANIM_GAZE_HUG, 62);
                elara.setActivity("暖暖地抱住你");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_HUG, 58, 1.46f, -10.2f, -3.0f, true));
                ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.2, elara.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.6f, 1.42f);
                DynamicCompanionLines.speak(elara, "gaze_hug", "和玩家温柔对视后，你主动走上前张开双臂暖暖地抱住他");
            }
            case GAZE_HEADPAT_ASK -> {
                s.sceneDuration = 115;
                elara.playAnim(ElaraEntity.ANIM_GAZE_HEADPAT_ASK, 115);
                elara.setActivity("扑进怀里等你摸头");
                ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), "右键摸摸她的头", 110));
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_HEADPAT, 44, 1.42f, -6.5f, 1.8f, true));
                ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.2, elara.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.7f);
                DynamicCompanionLines.speak(elara, "gaze_headpat_ask", "你扑到玩家身前微微低头撒娇讨摸摸头");
            }
            case GAZE_SHY_PEEK -> {
                s.sceneDuration = 50;
                elara.playAnim(ElaraEntity.ANIM_GAZE_SHY_PEEK, 50);
                elara.setActivity("害羞捂脸偷看你");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_INTIMATE, 44, 1.46f, -6.0f, 1.8f, true));
                sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.85, elara.getZ(), 2, 0.25, 0.15, 0.25, 0.02);
                DynamicCompanionLines.speak(elara, "gaze_shy_peek", "被玩家直勾勾盯着看害羞得捂住发烫的脸颊，又忍不住从指缝偷看");
            }
            case GAZE_DUST_BRUSH -> {
                s.sceneDuration = 54;
                elara.playAnim(ElaraEntity.ANIM_GAZE_DUST_BRUSH, 54);
                elara.setActivity("凑近帮你掸灰理衣领");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_HUG, 48, 1.46f, -8.2f, 1.8f, true));
                DynamicCompanionLines.speak(elara, "gaze_dust_brush", "你温柔凑近帮玩家擦掉脸颊上的灰尘或理平衣领");
            }
            case GAZE_WHISPER_EAR -> {
                s.sceneDuration = 58;
                elara.playAnim(ElaraEntity.ANIM_GAZE_WHISPER, 58);
                elara.setActivity("凑到你耳边说悄悄话");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_GAZE_HUG, 54, 1.48f, -10.5f, 3.0f, true));
                ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.4, elara.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.45f, 1.75f);
                DynamicCompanionLines.speak(elara, "gaze_whisper_ear", "你轻轻凑近玩家耳边，压低声音对他说一句只属于两人的甜甜悄悄话");
            }
            default -> endScene(elara, owner, s);
        }
    }

    private static void tickGazePullKiss(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration || elara.squaredDistanceTo(owner) > 25.0) {
            endScene(elara, owner, s);
            if (s.kissDelivered) elara.playAnim(ElaraEntity.ANIM_SHY_BLUSH, 28);
            return;
        }
        elara.getNavigation().stop();
        Vec3d dir = safeGazeDir(elara, owner, s);

        double desiredDist;
        if (age < 16) {
            desiredDist = 1.48 - (age / 16.0) * 0.38;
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
            desiredDist = 0.92 - u * 0.16;
        } else {
            desiredDist = 0.92 + ((age - 44) / 16.0) * 0.26;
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

    private static void tickGazeCloseStep(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration || elara.squaredDistanceTo(owner) > 25.0) {
            endScene(elara, owner, s);
            return;
        }
        elara.getNavigation().stop();
        Vec3d dir = safeGazeDir(elara, owner, s);
        double dist = (s.scene == Scene.GAZE_WHISPER_EAR) ? 0.84 : 1.02;
        glideSafelyInFront(sw, elara, owner, dir, dist, 0.34);
        facePoint(elara, owner.getEyePos());
        if (age >= 12 && age <= 44 && age % 6 == 0) {
            Vec3d mid = owner.getEyePos().lerp(elara.getEyePos(), 0.42);
            sw.spawnParticles(new DustParticleEffect(s.scene == Scene.GAZE_WHISPER_EAR ? 0xFFB8C8 : 0xFFF0C2, 0.75f),
                mid.x, mid.y - 0.12, mid.z, 2, 0.12, 0.12, 0.12, 0.01);
        }
        if (!s.kissDelivered && age >= 28) {
            s.kissDelivered = true;
            elara.addAffection(1);
        }
    }

    private static void tickBehindBackHug(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration || elara.squaredDistanceTo(owner) > 25.0) {
            endScene(elara, owner, s);
            return;
        }
        elara.getNavigation().stop();
        Vec3d dir = safeGazeDir(elara, owner, s);
        // Snuggles slightly back into your chest at 0.78m while keeping her body facing forward & glancing over her shoulder!
        glideSafelyInFront(sw, elara, owner, dir, 0.78, 0.32);
        if (age % 10 == 0) {
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.82, elara.getZ(), 1, 0.22, 0.12, 0.22, 0.02);
        }
    }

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

    private static void glideSafelyInFront(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner,
                                           Vec3d dir, double desiredDist, double lerpFactor) {
        Vec3d target = new Vec3d(owner.getX() + dir.x * desiredDist, owner.getY(), owner.getZ() + dir.z * desiredDist);
        Vec3d next = elara.getEntityPos().lerp(target, lerpFactor);
        if (sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(next))) {
            elara.setPosition(next.x, next.y, next.z);
        } else {
            Vec3d d = target.subtract(elara.getEntityPos());
            elara.setVelocity(d.x * 0.25, elara.getVelocity().y, d.z * 0.25);
        }
        elara.velocityDirty = true;
    }

    private static void endScene(ElaraEntity elara, ServerPlayerEntity owner, State s) {
        s.scene = Scene.NONE;
        s.targetPos = null;
        s.kissDir = null;
        s.lapAnchorOwnerPos = null;
        s.holdHandAssist.reset();
        s.holdHandStuckTicks = 0;
        s.showingBehindPrompt = false;
        elara.noClip = false;
        elara.setLeadingChest(false);
        elara.setCuddleSleeping(false);
        elara.setLapSitting(false);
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

    // ==================== DAILY 2077 COMPANION MOMENTS (ZERO EARLY FORCED POSES!) ====================

    private static void tickDailyGalgameMoments(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        double distSq = elara.squaredDistanceTo(owner);

        // 0. Live Behind-the-Back Interactive Tease Prompt (disappears cleanly as soon as you step out from behind!)
        boolean behindNow = !elara.isFreeSwimming() && !owner.isSubmergedInWater()
            && now - s.lastBehindTeaseTick >= BEHIND_TEASE_COOLDOWN_TICKS
            && isOwnerBehindElara(elara, owner);
        if (behindNow) {
            if (!s.showingBehindPrompt || now - s.lastBehindPromptTick >= 30L) {
                s.showingBehindPrompt = true;
                s.lastBehindPromptTick = now;
                ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(
                    elara.getId(), "左键轻戳肩膀：吓她一跳  ·  右键：从背后抱住她", 45));
            }
        } else if (s.showingBehindPrompt) {
            s.showingBehindPrompt = false;
            ElaraPlatform.sendToPlayer(owner, InteractPromptPayload.clear());
        }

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
                DynamicCompanionLines.speak(elara, "reunion_wave", "隔了一段距离终于重新追上玩家汇合，开心地挥手打招呼");
            }
        }

        // B. Thunderstorm Startle & Lean-In (with storm-blue 2077 cinema bars!)
        boolean thunderNow = sw.isThundering() && sw.isSkyVisible(elara.getBlockPos());
        if (thunderNow && !s.wasThundering && distSq <= 14.0 * 14.0 && now - s.lastThunderStartleTick > 1800L) {
            s.lastThunderStartleTick = now;
            elara.playAnim(ElaraEntity.ANIM_THUNDER_STARTLE, 38);
            elara.getNavigation().startMovingTo(owner, ConfigManager.get().behavior.moveSpeed * 1.15);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_THUNDER_CLING, 48, 1.44f, -2.2f, 0.0f, true));
            DynamicCompanionLines.speak(elara, "thunder_cling", "天上突然打雷，你吓得捂耳朵往玩家身边靠");
        }
        s.wasThundering = thunderNow;

        // B2. Rain Shelter Cozy Shake-Off: stepped under a roof/porch/cave together while it's raining outside!
        boolean rainingWorld = sw.isRaining();
        boolean exposedRain = rainingWorld && sw.isSkyVisible(elara.getBlockPos());
        if (exposedRain) {
            s.wasInRain = true;
        } else if (s.wasInRain && rainingWorld && !sw.isSkyVisible(owner.getBlockPos()) && distSq <= 6.5 * 6.5
                && now - s.lastRainShelterTick > 2400L && elara.getAnimId() == ElaraEntity.ANIM_NONE) {
            s.wasInRain = false;
            s.lastRainShelterTick = now;
            facePoint(elara, owner.getEyePos());
            elara.playAnim(ElaraEntity.ANIM_RAIN_SHAKE, 40);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_RAIN_SHELTER, 66, 1.44f, -2.4f, 0.0f, true));
            sw.spawnParticles(ParticleTypes.SPLASH, elara.getX(), elara.getY() + 1.1, elara.getZ(), 10, 0.35, 0.35, 0.35, 0.05);
            DynamicCompanionLines.speak(elara, "rain_shelter", "外面下着大雨，你们刚一起躲进屋檐或山洞避雨，你甩掉袖子上的水珠往他身边凑");
        } else if (!rainingWorld) {
            s.wasInRain = false;
        }

        // B3. Caring Meal Handoff when player is hungry (<= 10) out of combat and Elara has food in backpack!
        if (!owner.isCreative() && owner.getHungerManager().getFoodLevel() <= 10 && distSq <= 5.5 * 5.5
                && now - s.lastHungerFeedTick > 2400L && elara.getAnimId() == ElaraEntity.ANIM_NONE) {
            ItemStack meal = takeBestFoodFromBackpack(elara);
            if (!meal.isEmpty()) {
                s.lastHungerFeedTick = now;
                s.scene = Scene.HUNGER_FEED;
                s.sceneStartTick = now;
                s.sceneDuration = 34;
                owner.giveItemStack(meal);
                elara.getNavigation().stop();
                facePoint(elara, owner.getEyePos());
                elara.playAnim(ElaraEntity.ANIM_FEED_CARE, 34);
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_FEED_CARE, 34, 1.44f, -5.8f, 1.5f, true));
                sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.82, elara.getZ(), 4, 0.3, 0.18, 0.3, 0.02);
                ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.2, elara.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.55f);
                DynamicCompanionLines.speak(elara, "hunger_care_feed", "发现玩家肚子很饿，你赶紧从包里拿出热乎食物双手递给他督促他吃");
                return;
            }
        }

        // C. Mutual Eye-Contact Galgame Reactions (7 varied 2077-framed scenes, strict mutual FOV, 24s CD + look-away anti-loop!)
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

        // D. Golden-Hour Sunset Side-by-Side Moment (natural serene posture + warm amber 2077 cinema bars!)
        long tod = sw.getTimeOfDay() % 24000L;
        if (tod >= 12050L && tod <= 12850L && distSq <= 7.0 * 7.0 && elara.isOwnerStationary()
                && sw.isSkyVisible(elara.getBlockPos()) && now - s.lastSunsetTick > 18000L) {
            s.lastSunsetTick = now;
            elara.playAnim(ElaraEntity.ANIM_STARGAZE_POINT, 72);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_SUNSET_MOMENT, 90, 1.46f, -2.5f, 0.0f, true));
            DynamicCompanionLines.speak(elara, "sunset_watch", "傍晚晚霞染红天空，你和玩家并肩站着安静看夕阳");
        }

        // D2. Midnight / Campfire Stargaze Moment (serene indigo 2077 free-look cinema bars!)
        boolean clearStarryNight = tod >= 14500L && tod <= 21500L && !sw.isRaining() && sw.isSkyVisible(elara.getBlockPos());
        if (clearStarryNight && distSq <= 6.5 * 6.5 && elara.isOwnerStationary()
                && now - s.lastStargazeTick > 18000L && elara.getAnimId() == ElaraEntity.ANIM_NONE) {
            s.lastStargazeTick = now;
            elara.playAnim(ElaraEntity.ANIM_STARGAZE_POINT, 80);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_STARGAZE, 92, 1.46f, -2.5f, 0.0f, true));
            DynamicCompanionLines.speak(elara, "stargaze_moment", "晴朗的深夜满天繁星，你抬头指着星星和身旁的玩家轻声聊天");
        }

        // E. Clean Natural Idle Cycle (ONLY natural Form 1 floating-book reading & lazy stretch — retired awkward hands-behind-back!)
        if (elara.getAnimId() == ElaraEntity.ANIM_NONE && elara.getNavigation().isIdle()
                && !elara.isTouchingWater() && distSq <= 12.0 * 12.0 && now - s.lastIdleMicroTick >= 220L) {
            if (elara.getRandom().nextInt(65) == 0) {
                s.lastIdleMicroTick = now;
                if ((s.idleCycleIndex++ & 1) == 0) {
                    elara.playAnim(ElaraEntity.ANIM_IDLE_BOOK_READ, 75);
                } else {
                    elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 42);
                }
            }
        }
    }

    private static ItemStack takeBestFoodFromBackpack(ElaraEntity elara) {
        var inv = elara.getInventory();
        int bestSlot = -1;
        double bestScore = -1.0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (st.isEmpty()) continue;
            FoodComponent f = st.get(DataComponentTypes.FOOD);
            if (f == null || st.isOf(Items.ROTTEN_FLESH) || st.isOf(Items.SPIDER_EYE) || st.isOf(Items.PUFFERFISH)) continue;
            double sc = f.nutrition() + f.saturation();
            if (sc > bestScore) { bestScore = sc; bestSlot = i; }
        }
        return bestSlot >= 0 ? inv.removeStack(bestSlot, 1) : ItemStack.EMPTY;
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

    private static CuddlePlacement findBestCuddlePlacement(ServerWorld sw, BlockPos bedPos, ServerPlayerEntity owner) {
        BlockState st = sw.getBlockState(bedPos);
        Direction bedFacing = (st.isIn(BlockTags.BEDS) && st.contains(BedBlock.FACING)) ? st.get(BedBlock.FACING) : Direction.NORTH;
        float parallelYaw = bedFacing.getOpposite().getPositiveHorizontalDegrees();
        Direction cw = bedFacing.rotateYClockwise();
        Direction ccw = bedFacing.rotateYCounterclockwise();

        if (sw.getBlockState(bedPos.offset(cw)).isIn(BlockTags.BEDS)) {
            BlockPos adj = bedPos.offset(cw);
            return new CuddlePlacement(new Vec3d(adj.getX() + 0.5, adj.getY() + 0.38, adj.getZ() + 0.5), parallelYaw, -1);
        }
        if (sw.getBlockState(bedPos.offset(ccw)).isIn(BlockTags.BEDS)) {
            BlockPos adj = bedPos.offset(ccw);
            return new CuddlePlacement(new Vec3d(adj.getX() + 0.5, adj.getY() + 0.38, adj.getZ() + 0.5), parallelYaw, 1);
        }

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
}
