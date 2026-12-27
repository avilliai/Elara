package xyz.apollodorus.elara.entity;

import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CampfireBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.entity.LivingEntity;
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
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.ai.DynamicCompanionLines;
import xyz.apollodorus.elara.ai.MemoryStore;
import xyz.apollodorus.elara.ai.OfflineLineBank;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.combat.AstralAbilities;
import xyz.apollodorus.elara.combat.ElaraCombatEngine;
import xyz.apollodorus.elara.combat.StarlightAbilities;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.work.PathAssist;
import xyz.apollodorus.elara.entity.work.WorkUtil;
import xyz.apollodorus.elara.net.CinematicPayload;
import xyz.apollodorus.elara.net.InteractPromptPayload;
import xyz.apollodorus.elara.net.VfxEventPayload;
import xyz.apollodorus.elara.platform.ElaraPlatform;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cinematic First-Person Immersion &amp; Galgame Companion Interaction Director (always active, zero combat interference!):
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
 *       Startle (turnaround close-up) &amp; Right-Click Hug From Behind!</li>
 *   <li><b>7 Mutual Eye-Contact Galgame Reactions</b> (strictly requires player inside Elara's facing FOV + 24s CD + look-away reset,
 *       with zero early forced no-camera poses!): Pull-Hand Kiss, Pout Scold, Warm Hug, Headpat Ask, Shy Peek, Dust Brush, Ear Whisper!</li>
 *   <li><b>Living Daily Moments</b>: Rain Shelter shake-off, Midnight/Campfire Stargaze, Hunger Care meal handoff,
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
        HUNGER_FEED,
        // Cozy Home & Girlfriend Idle Living Scenes (Bed-Edge Sit, Daytime Nap, Book Reading, Hearth, Window, Flower, Bench!)
        HOME_BED_EDGE_SIT,
        HOME_DAY_NAP,
        IDLE_READ_BOOK,
        HOME_WARM_HANDS,
        HOME_WINDOW_GAZE,
        IDLE_SMELL_FLOWER,
        HOME_BENCH_SIT
    }

    /** Built-in cooldown between mutual-gaze reactions (24s — varied, never loops on continuous staring!). */
    private static final long GAZE_INTERACTION_COOLDOWN_TICKS = 480L;
    /** Built-in cooldown between behind-the-back tease reactions (16s). */
    private static final long BEHIND_TEASE_COOLDOWN_TICKS = 320L;
    /** Built-in cooldown after finishing a cozy home/idle living scene (12s). */
    private static final long COZY_IDLE_COOLDOWN_TICKS = 240L;
    /** Dedicated cooldown after any bed scene (sleep, nap, bed-edge sit, wake-up) so she NEVER bounces on/off a bed (35s). */
    private static final long BED_SCENE_COOLDOWN_TICKS = 700L;
    /** Dedicated cooldown between book-reading sessions so she varies idles naturally instead of reading constantly (80s). */
    private static final long BOOK_READ_COOLDOWN_TICKS = 1600L;
    /** Built-in cooldown between reunion catch-up waves so sprinting around never spams greetings (90s). */
    private static final long REUNION_WAVE_COOLDOWN_TICKS = 1800L;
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
        boolean bedCuddleSitting = false;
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
        long lastReunionWaveTick = Long.MIN_VALUE / 2;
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
        int lastIdleShowpiece = -1;
        long lastBookReadTick = Long.MIN_VALUE / 2;
        long lastForm2IdleTick = Long.MIN_VALUE / 2;
        final List<Integer> idleShowpieceDeck = new ArrayList<>();
        // Cozy Home / Idle Living Scene state
        boolean cozySettled = false;
        boolean cozyReadingOnBed = false;
        boolean cozyRequireHome = true;
        boolean showingCozyPrompt = false;
        Vec3d cozyExitSpot = null;
        Vec3d cozySeatPos = null;
        float cozyFacingYaw = 0.0f;
        long lastCozyIdleEndTick = Long.MIN_VALUE / 2;
        long lastBedSceneEndTick = Long.MIN_VALUE / 2;
        long lastCozyScanTick = 0L;
        long lastCozyPromptTick = 0L;
        long lastCozyInteractTick = Long.MIN_VALUE / 2;
        int cozyWalkTicks = 0;
    }

    private static boolean isCozyIdleScene(Scene sc) {
        return sc == Scene.HOME_BED_EDGE_SIT
            || sc == Scene.HOME_DAY_NAP
            || sc == Scene.IDLE_READ_BOOK
            || sc == Scene.HOME_WARM_HANDS
            || sc == Scene.HOME_WINDOW_GAZE
            || sc == Scene.IDLE_SMELL_FLOWER
            || sc == Scene.HOME_BENCH_SIT;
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
     *       ({@code BEHIND_POKE_STARTLE} + turnaround close-up)!</li>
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

        // 1b. Playful Zero-Damage Tease during Cozy Home / Bed / Nap / Book Reading scenes!
        if (s.scene == Scene.HOME_BED_EDGE_SIT && s.cozySettled) {
            if (now - s.lastCozyInteractTick < 28L) return true;
            s.lastCozyInteractTick = now;
            s.sceneStartTick = now;
            owner.swingHand(Hand.MAIN_HAND, true);
            lookHeadClamped(elara, s.cozyFacingYaw, owner.getEyePos(), 55.0f, 1.0f);
            elara.playAnim(ElaraEntity.ANIM_BED_EDGE_SIT_POKE, 40);
            elara.addAffection(1);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_TEASE_REACTION, 38, 0.94f, -6.5f, -2.0f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.18, elara.getZ(), 3, 0.25, 0.15, 0.25, 0.02);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.82f);
            DynamicCompanionLines.speak(elara, "bed_duck_sit_poke", "你正乖乖坐在床边晃腿发呆，玩家凑过来坏心眼戳你脸蛋，你捂着脸鼓起腮帮子抱怨");
            return true;
        }
        if (s.scene == Scene.HOME_DAY_NAP && s.cozySettled) {
            owner.swingHand(Hand.MAIN_HAND, true);
            endScene(elara, owner, s);
            facePoint(elara, owner.getEyePos());
            elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 40);
            elara.addAffection(1);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_TEASE_REACTION, 42, 1.46f, -6.8f, -2.2f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.85, elara.getZ(), 4, 0.25, 0.18, 0.25, 0.02);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.3, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.50f);
            DynamicCompanionLines.speak(elara, "day_nap_wake_tease", "大白天在床上正睡得迷迷糊糊，被玩家坏心眼捏脸叫醒，你睡眼惺忪伸懒腰撒娇抱怨");
            return true;
        }
        if (s.scene == Scene.IDLE_READ_BOOK) {
            owner.swingHand(Hand.MAIN_HAND, true);
            endScene(elara, owner, s);
            facePoint(elara, owner.getEyePos());
            elara.playAnim(ElaraEntity.ANIM_BEHIND_POKE_STARTLE, 42);
            elara.addAffection(1);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_TEASE_REACTION, 42, 1.46f, -6.5f, -2.0f, true));
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.3, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.68f, 1.78f);
            DynamicCompanionLines.speak(elara, "idle_read_tease", "你正专心看悬浮在面前的魔导书，玩家突然坏心眼拍书吓你一跳，你吓得小跳一下嗔怪他");
            return true;
        }
        if (isCozyIdleScene(s.scene) && s.cozySettled) {
            if (now - s.lastCozyInteractTick < 28L) return true;
            s.lastCozyInteractTick = now;
            owner.swingHand(Hand.MAIN_HAND, true);
            endScene(elara, owner, s);
            facePoint(elara, owner.getEyePos());
            elara.playAnim(ElaraEntity.ANIM_BEHIND_POKE_STARTLE, 38);
            elara.addAffection(1);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_TEASE_REACTION, 38, 1.46f, -6.2f, -2.0f, true));
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.3, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.80f);
            DynamicCompanionLines.speak(elara, "home_cozy_poke", "你在家里悠闲发呆时被玩家轻轻戳了一下逗弄，你吓了一小跳扭头娇嗔抱怨");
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

        // Interactive Cozy Home / Bed-Edge Sit / Daytime Nap / Book Reading Right-Click! (Shift+Right-Click still opens backpack!)
        if (s.scene == Scene.HOME_BED_EDGE_SIT && s.cozySettled) {
            if (now - s.lastCozyInteractTick < 26L) return true;
            s.lastCozyInteractTick = now;
            s.sceneStartTick = now;
            owner.swingHand(Hand.MAIN_HAND, true);
            lookHeadClamped(elara, s.cozyFacingYaw, owner.getEyePos(), 55.0f, 1.0f);
            elara.playAnim(ElaraEntity.ANIM_LAP_HEADPAT, 44);
            elara.addAffection(2);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_GAZE_HEADPAT, 44, 0.92f, -7.8f, 2.2f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.24, elara.getZ(), 6, 0.28, 0.15, 0.28, 0.03);
            sw.spawnParticles(new DustParticleEffect(0xFFE082, 0.95f), elara.getX(), elara.getY() + 1.12, elara.getZ(), 8, 0.28, 0.15, 0.28, 0.02);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.0, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.70f, 1.66f);
            DynamicCompanionLines.speak(elara, "bed_duck_sit_pat", "你正乖乖坐在床边歇脚，玩家走到床边温柔摸你的头陪你，你开心地眯眼蹭他手心");
            return true;
        }
        if (s.scene == Scene.HOME_DAY_NAP && s.cozySettled) {
            if (now - s.lastCozyInteractTick < 28L) return true;
            s.lastCozyInteractTick = now;
            s.sceneStartTick = now;
            owner.swingHand(Hand.MAIN_HAND, true);
            elara.playAnim(ElaraEntity.ANIM_DAY_NAP_TUCK, 44);
            elara.addAffection(2);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_BED_CUDDLE, 46, 0.42f, -6.5f, 1.8f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 0.65, elara.getZ(), 5, 0.28, 0.15, 0.28, 0.02);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 0.6, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.58f, 1.48f);
            DynamicCompanionLines.speak(elara, "day_nap_tuck", "你大白天在床上蜷着午睡，玩家轻轻帮你掖被子摸头，你没醒过来只是舒服地呢喃了一句梦话");
            return true;
        }
        if (s.scene == Scene.IDLE_READ_BOOK) {
            if (now - s.lastCozyInteractTick < 28L) return true;
            s.lastCozyInteractTick = now;
            s.sceneStartTick = now;
            owner.swingHand(Hand.MAIN_HAND, true);
            facePoint(elara, owner.getEyePos());
            elara.addAffection(1);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_GAZE_INTIMATE, 44, 1.44f, -5.8f, 1.6f, true));
            sw.spawnParticles(ParticleTypes.ENCHANT, elara.getX(), elara.getY() + 1.4, elara.getZ(), 8, 0.35, 0.25, 0.35, 0.25);
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.85, elara.getZ(), 3, 0.25, 0.15, 0.25, 0.02);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.3, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.62f);
            DynamicCompanionLines.speak(elara, "idle_read_share", "玩家凑过来好奇看你正在读的悬浮魔导书，你笑眯眯地拉他靠过来一起分享书里好玩的内容");
            return true;
        }
        if (isCozyIdleScene(s.scene) && s.cozySettled) {
            if (now - s.lastCozyInteractTick < 26L) return true;
            s.lastCozyInteractTick = now;
            s.sceneStartTick = now;
            owner.swingHand(Hand.MAIN_HAND, true);
            facePoint(elara, owner.getEyePos());
            elara.addAffection(1);
            float focusY = elara.getIdlePosture() == ElaraEntity.POSTURE_BENCH_SIT ? 1.06f
                : (elara.getIdlePosture() == ElaraEntity.POSTURE_CROUCH_COZY ? 1.24f : 1.44f);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_GAZE_HEADPAT, 42, focusY, -6.5f, 1.8f, true));
            sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + focusY + 0.35, elara.getZ(), 5, 0.28, 0.15, 0.28, 0.02);
            ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.1, elara.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.65f);
            DynamicCompanionLines.speak(elara, "home_cozy_pat", "你正在家里悠闲烤手/看风景/坐台阶晃腿/闻花，玩家走过来温柔摸摸你的头陪你一起发呆");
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

        // Combat / danger / active work safety abort: never interfere with fighting, tasks, or trap the player!
        boolean hasWorkJob = elara.getTask() != null || elara.getActiveBuildJob() != null
            || elara.getActiveSmeltJob() != null || elara.getExpedition() != null || elara.getStationDuty() != null;
        boolean inDanger = elara.getTarget() != null || owner.hurtTime > 0 || elara.isFormTwo();
        if ((inDanger && s.scene != Scene.NONE && s.scene != Scene.UNDERWATER_KISS)
                || (hasWorkJob && isCozyIdleScene(s.scene))) {
            endScene(elara, owner, s);
        }

        // 1. PRIORITY #1: Underwater Oxygen Rescue Kiss (ZERO COOLDOWN!)
        if ((s.scene == Scene.NONE || isCozyIdleScene(s.scene)) && !elara.isFormTwo()
                && owner.isSubmergedInWater() && !owner.isCreative()
                && owner.getAir() <= (int) (owner.getMaxAir() * 0.36f)
                && elara.squaredDistanceTo(owner) <= 28.0 * 28.0) {
            if (s.scene != Scene.NONE) endScene(elara, owner, s);
            startUnderwaterKiss(sw, elara, owner, s, now);
            return;
        }

        // 2. Owner Sleep Detection -> Goodnight Kiss + Side-by-Side Bed Cuddle + Morning Wake & Breakfast!
        boolean sleepingNow = owner.isSleeping();
        if (sleepingNow && !s.ownerWasSleeping && !inDanger && elara.squaredDistanceTo(owner) <= 28.0 * 28.0) {
            if (s.scene != Scene.NONE) endScene(elara, owner, s);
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
        if (!inDanger && !sleepingNow && !owner.isSubmergedInWater() && !hasWorkJob) {
            maybeTriggerNightBedtimeInvite(sw, elara, owner, s, now);
        }

        // 6. Cozy Home & Girlfriend Idle Living Scenes (Bed Duck-Sit, Daytime Bed Nap, Casual Grimoire Reading,
        //    Fireplace Hand-Warming, Window Daydream, Flower Smelling, Bench Leg-Swing!)
        if (s.scene == Scene.NONE && !inDanger && !sleepingNow && !hasWorkJob && !elara.isSleeping()
                && !elara.isFreeSwimming() && !elara.isTouchingWater() && !owner.isSubmergedInWater()) {
            if (maybeStartCozyIdleActivity(sw, elara, owner, s, now)) {
                return;
            }
        }

        // 7. Daily Interactive Moments (Mutual Gaze, Behind-Tease Prompt, Rain Shelter, Stargaze, Hunger Feed!)
        if (!inDanger && !sleepingNow && !hasWorkJob && !elara.isSleeping()) {
            tickDailyGalgameMoments(sw, elara, owner, s, now);
        }

        // 8. Form 2 Serene Floating Sovereign Idle (星穹静浮 — Wuthering Waves aerial meditation idle with 3D Astrolabe Halo!)
        if (elara.isFormTwo() && elara.getTarget() == null && !hasWorkJob && elara.getAnimId() == ElaraEntity.ANIM_NONE
                && elara.getNavigation().isIdle() && now - s.lastForm2IdleTick >= 220L
                && elara.squaredDistanceTo(owner) <= 16.0 * 16.0) {
            if (elara.getRandom().nextInt(38) == 0) {
                s.lastForm2IdleTick = now;
                elara.playAnim(ElaraEntity.ANIM_IDLE_F2_MEDITATE, 96);
                Vec3d p = elara.getEntityPos();
                VfxEventPayload.broadcast(sw, new VfxEventPayload(
                    elara.getId(), VfxEventPayload.VFX_MINI_RING,
                    p.x, p.y - 0.12, p.z, p.x, p.y, p.z,
                    0.95f, elara.getYaw(), AstralAbilities.STAR_GOLD, AstralAbilities.SAPPHIRE,
                    VfxEventPayload.FLAG_FORM_TWO));
            }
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
        if (elara.squaredDistanceTo(sidePos) > 2.6 * 2.6) {
            elara.requestTeleport(sidePos.x, sidePos.y, sidePos.z);
        }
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
            BlockPos rawBedPos = s.targetPos != null ? s.targetPos : owner.getBlockPos();
            BlockPos bedHeadPos = resolveBedHead(sw, rawBedPos);
            if (bedHeadPos == null) bedHeadPos = rawBedPos;
            CuddlePlacement placement = findBestCuddlePlacement(sw, bedHeadPos, owner);
            s.cuddleYaw = placement.yaw();
            s.bedCuddleSitting = placement.bedEdgeSit();
            s.cozySeatPos = placement.pos();
            s.cozyExitSpot = placement.exitSpot();

            elara.getNavigation().stop();
            elara.setVelocity(Vec3d.ZERO);
            elara.velocityDirty = true;
            elara.setAnchorYaw(placement.yaw());
            elara.setYaw(placement.yaw());
            elara.setBodyYaw(placement.yaw());
            elara.setHeadYaw(placement.yaw());
            elara.setPitch(0.0f);

            if (placement.lyingOnAdjBed()) {
                // Double bed: lie cleanly centered on the adjacent real mattress beside the player!
                elara.setNoGravity(true);
                elara.noClip = true;
                elara.setIdlePosture(ElaraEntity.POSTURE_NONE);
                elara.setCuddleSide(placement.sideSign());
                elara.setCuddleSleeping(true);
                elara.requestTeleport(placement.pos().x, placement.pos().y, placement.pos().z);
                elara.playAnim(ElaraEntity.ANIM_SLEEP_CUDDLE, 240);
                elara.setActivity("靠在你身边睡着了");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_BED_CUDDLE, 240, 0.42f, -4.5f, placement.sideSign() * 3.0f, true));
            } else if (placement.bedEdgeSit()) {
                // Single bed: sit tenderly on the open bed edge beside you (ZERO floating in mid-air, ZERO clipping!)
                elara.setNoGravity(true);
                elara.noClip = true;
                elara.setCuddleSleeping(false);
                elara.setIdlePosture(ElaraEntity.POSTURE_BED_EDGE_SIT);
                elara.requestTeleport(placement.pos().x, placement.pos().y, placement.pos().z);
                lookHeadClamped(elara, placement.yaw(), owner.getEyePos(), 55.0f, 1.0f);
                elara.playAnim(ElaraEntity.ANIM_BED_EDGE_SIT, 240);
                elara.setActivity("坐在床边陪你入睡");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_BED_CUDDLE, 240, 1.08f, -4.5f, placement.sideSign() * 2.2f, true));
            } else {
                // Walled-in single bed fallback: stand quietly right beside the pillow keeping watch!
                elara.setNoGravity(false);
                elara.noClip = false;
                elara.setCuddleSleeping(false);
                elara.setIdlePosture(ElaraEntity.POSTURE_NONE);
                elara.requestTeleport(placement.pos().x, placement.pos().y, placement.pos().z);
                facePoint(elara, owner.getEyePos());
                elara.playAnim(ElaraEntity.ANIM_IDLE_HUM_SWAY, 240);
                elara.setActivity("守在床边陪你睡觉");
                ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                    elara.getId(), CinematicPayload.SCENE_BED_CUDDLE, 240, 1.44f, -4.0f, 0.0f, true));
            }
        }
    }

    private static void tickBedCuddle(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        if (!owner.isSleeping()) {
            onOwnerWakeUpWithElara(sw, elara, owner, s);
            return;
        }
        elara.getNavigation().stop();
        elara.setVelocity(Vec3d.ZERO);
        if (elara.isCuddleSleeping()) {
            elara.setNoGravity(true);
            elara.noClip = true;
            if (s.cozySeatPos != null && elara.squaredDistanceTo(s.cozySeatPos) > 1e-4) {
                elara.setPosition(s.cozySeatPos.x, s.cozySeatPos.y, s.cozySeatPos.z);
            }
            elara.setYaw(s.cuddleYaw);
            elara.setBodyYaw(s.cuddleYaw);
            elara.setHeadYaw(s.cuddleYaw);
            elara.setPitch(0.0f);
            if (elara.getAnimId() != ElaraEntity.ANIM_SLEEP_CUDDLE) {
                elara.playAnim(ElaraEntity.ANIM_SLEEP_CUDDLE, 240);
            }
        } else if (s.bedCuddleSitting) {
            elara.setNoGravity(true);
            elara.noClip = true;
            elara.setIdlePosture(ElaraEntity.POSTURE_BED_EDGE_SIT);
            if (s.cozySeatPos != null && elara.squaredDistanceTo(s.cozySeatPos) > 1e-4) {
                elara.setPosition(s.cozySeatPos.x, s.cozySeatPos.y, s.cozySeatPos.z);
            }
            elara.setYaw(s.cuddleYaw);
            elara.setBodyYaw(s.cuddleYaw);
            lookHeadClamped(elara, s.cuddleYaw, owner.getEyePos(), 55.0f, 0.25f);
            if (elara.getAnimId() != ElaraEntity.ANIM_BED_EDGE_SIT) {
                elara.playAnim(ElaraEntity.ANIM_BED_EDGE_SIT, 240);
            }
        } else {
            facePoint(elara, owner.getEyePos());
        }
    }

    private static void onOwnerWakeUpWithElara(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s) {
        boolean giveBreakfast = s.sleptTogether;
        s.sleptTogether = false;
        endScene(elara, owner, s);
        s.lastBedSceneEndTick = sw.getTime();

        if (sw.getBlockState(elara.getBlockPos()).isIn(BlockTags.BEDS) || elara.squaredDistanceTo(owner) > 5.0 * 5.0) {
            Vec3d standSpot = findBestBedsideSpot(sw, owner.getBlockPos(), owner);
            elara.requestTeleport(standSpot.x, standSpot.y, standSpot.z);
        }
        elara.setVelocity(Vec3d.ZERO);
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

        // Seated first-person Camera Drop (-0.44m!) looking warmly down at her curled in your lap!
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
            case HOME_BED_EDGE_SIT -> tickHomeBedEdgeSit(sw, elara, owner, s, now);
            case HOME_DAY_NAP -> tickHomeDayNap(sw, elara, owner, s, now);
            case IDLE_READ_BOOK -> tickIdleReadBook(sw, elara, owner, s, now);
            case HOME_WARM_HANDS, HOME_WINDOW_GAZE, IDLE_SMELL_FLOWER, HOME_BENCH_SIT -> tickCozyFurnitureScene(sw, elara, owner, s, now);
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

    /** 7 curated cinematic mutual-gaze scenes, shuffled without consecutive repeats! */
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
        Scene prevScene = s.scene;
        boolean wasCozy = isCozyIdleScene(prevScene);
        boolean wasBedScene = prevScene == Scene.HOME_BED_EDGE_SIT
            || prevScene == Scene.HOME_DAY_NAP
            || prevScene == Scene.GOODNIGHT_KISS
            || prevScene == Scene.BED_CUDDLE;
        Vec3d exitSpot = s.cozyExitSpot;
        boolean wasElevatedSit = (s.cozySettled && (prevScene == Scene.HOME_BED_EDGE_SIT
            || prevScene == Scene.HOME_DAY_NAP || prevScene == Scene.HOME_BENCH_SIT))
            || prevScene == Scene.BED_CUDDLE;
        s.scene = Scene.NONE;
        s.targetPos = null;
        s.kissDir = null;
        s.lapAnchorOwnerPos = null;
        s.bedCuddleSitting = false;
        s.cozySettled = false;
        s.cozyReadingOnBed = false;
        s.cozyRequireHome = true;
        s.showingCozyPrompt = false;
        s.cozyExitSpot = null;
        s.cozySeatPos = null;
        s.cozyWalkTicks = 0;
        if (elara.getEntityWorld() != null) {
            long nowTick = elara.getEntityWorld().getTime();
            if (wasCozy) s.lastCozyIdleEndTick = nowTick;
            if (wasBedScene) s.lastBedSceneEndTick = nowTick;
        }
        s.holdHandAssist.reset();
        s.holdHandStuckTicks = 0;
        s.showingBehindPrompt = false;
        elara.noClip = false;
        elara.setLeadingChest(false);
        elara.setCuddleSleeping(false);
        elara.setLapSitting(false);
        elara.setIdlePosture(ElaraEntity.POSTURE_NONE);
        elara.clearAnim(); // CRITICAL: immediately clear long-duration sleep/sit animations so she NEVER freezes stiff on wake-up!
        elara.setPitch(0.0f);
        if (elara.getPose() == net.minecraft.entity.EntityPose.SLEEPING) {
            elara.setPose(net.minecraft.entity.EntityPose.STANDING);
            elara.clearSleepingPosition();
        }
        if (!elara.isFormTwo() && !elara.isFreeSwimming()) elara.setNoGravity(false);
        if (wasElevatedSit && exitSpot != null) {
            elara.requestTeleport(exitSpot.x, exitSpot.y, exitSpot.z);
            elara.setVelocity(Vec3d.ZERO);
            elara.velocityDirty = true;
        }
        if (owner != null) {
            removeHandHoldStepBoost(owner);
            ElaraPlatform.sendToPlayer(owner, CinematicPayload.clear());
            ElaraPlatform.sendToPlayer(owner, InteractPromptPayload.clear());
        }
        if (elara.getTask() == null && !elara.isSleeping()) {
            elara.setActivity("闲着");
        }
    }

    // ==================== COZY HOME & GIRLFRIEND IDLE LIVING ENGINE ====================
    // Bed Duck-Sit (鸭子坐 / 床上看书), Daytime Lazy Bed Nap, Casual Grimoire Reading Anywhere,
    // Hearth Hand-Warming, Window Daydream, Flower Smelling & Bench Leg-Swinging!

    private static boolean maybeStartCozyIdleActivity(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        if (now - s.lastCozyScanTick < 20L) return false; // evaluate once per second
        s.lastCozyScanTick = now;
        if (now - s.lastCozyIdleEndTick < COZY_IDLE_COOLDOWN_TICKS) return false;
        if (elara.getAnimId() != ElaraEntity.ANIM_NONE) return false;
        // Wait until owner is paused or loitering nearby (don't start napping while sprinting across biomes!)
        if (elara.isFollowing() && !elara.isOwnerStationary() && elara.squaredDistanceTo(owner) > 8.5 * 8.5) return false;
        if (elara.squaredDistanceTo(owner) > 22.0 * 22.0) return false;

        // STRICT HOME-ONLY BED RULE: ONLY sleep/duck-sit on an UNOCCUPIED bed inside Elara's OWN set home!
        // Never hop into random village beds or beds occupied by villagers/players!
        BlockPos elaraPos = elara.getBlockPos();
        BlockPos home = elara.getHomePos();
        boolean atOwnHome = home != null && home.getSquaredDistance(elaraPos) <= 22.0 * 22.0;
        BlockPos nearBed = atOwnHome ? findUnoccupiedHomeBed(sw, home, elara, 16) : null;

        double bedDistSq = nearBed != null ? elara.squaredDistanceTo(Vec3d.ofCenter(nearBed)) : Double.MAX_VALUE;
        boolean veryCloseToBed = nearBed != null && bedDistSq <= 6.5 * 6.5;
        var rng = elara.getRandom();

        // High trigger rate when standing close to her own home bed so bed duck-sit / daytime nap happen naturally & often!
        double rollChance = veryCloseToBed ? 0.16 : (atOwnHome ? 0.08 : 0.045);
        if (rng.nextDouble() > rollChance) return false;

        boolean canReadBook = (now - s.lastBookReadTick) >= BOOK_READ_COOLDOWN_TICKS;
        boolean canUseBed = nearBed != null && (now - s.lastBedSceneEndTick) >= BED_SCENE_COOLDOWN_TICKS;

        if (atOwnHome) {
            int pick = rng.nextInt(100);
            int duckCut = veryCloseToBed ? 46 : 36;
            int napCut  = veryCloseToBed ? 76 : 60;
            int bookCut = veryCloseToBed ? 84 : 70;

            if (pick < duckCut && canUseBed) {
                return beginHomeBedEdgeSit(sw, elara, owner, s, nearBed, now);
            }
            if (pick < napCut && canUseBed) {
                return beginHomeDayNap(sw, elara, s, nearBed, now);
            }
            if (pick < bookCut && canReadBook) {
                return beginIdleReadBook(sw, elara, s, now);
            }
            // Otherwise pick one of the cozy home furniture / garden living activities nearby!
            if (tryStartNearestCozySpot(sw, elara, s, elaraPos, true, now)) return true;
            // Fallback to rich Wuthering Waves showpiece idle instead of always pulling out the book!
            return triggerShowpieceIdle(sw, elara, s, now, false);
        }

        // Outdoors / away from home: prioritize nearby flowers/campfires & rich showpiece idles; book reading only ~14%!
        if (tryStartNearestCozySpot(sw, elara, s, elaraPos, false, now)) return true;
        if (canReadBook && rng.nextInt(100) < 14) {
            return beginIdleReadBook(sw, elara, s, now);
        }
        return triggerShowpieceIdle(sw, elara, s, now, false);
    }

    /**
     * Unified entry point used by explicit chat commands ({@code sleep_now}) so Elara walks smoothly to the bed
     * (NEVER surprise-teleports across the room!) and uses the exact same zero-clip, zero-twitch mattress sleep.
     */
    public static boolean startExternalBedNap(ServerWorld sw, ElaraEntity elara, BlockPos anyBedPos) {
        if (sw == null || elara == null || anyBedPos == null) return false;
        BlockPos headPos = resolveBedHead(sw, anyBedPos);
        if (headPos == null || !isBedFreeForElara(sw, headPos, elara, false, false)) return false;

        State s = STATES.computeIfAbsent(elara.getUuid(), k -> new State());
        long now = sw.getTime();
        if (s.scene != Scene.NONE) {
            PlayerEntity ownerObj = elara.getOwner();
            endScene(elara, ownerObj instanceof ServerPlayerEntity sp ? sp : null, s);
        }
        s.scene = Scene.HOME_DAY_NAP;
        s.sceneStartTick = now;
        s.sceneDuration = 520 + elara.getRandom().nextInt(380);
        s.targetPos = headPos.toImmutable();
        s.cozySettled = false; // Walk naturally to bedside first — ZERO surprise teleportation!
        s.cozyRequireHome = false;
        s.cozyWalkTicks = 0;
        s.cozyExitSpot = null;
        s.cozySeatPos = null;
        elara.setActivity("准备去床上眯一会儿");
        return true;
    }

    private static boolean beginHomeBedEdgeSit(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, BlockPos bedPos, long now) {
        BlockPos headPos = resolveBedHead(sw, bedPos);
        if (headPos == null || !isHomeBedFreeForElara(sw, headPos, elara)) return false;
        if (findBestBedEdgeSeat(sw, headPos, owner, false) == null) return false;
        s.scene = Scene.HOME_BED_EDGE_SIT;
        s.sceneStartTick = now;
        s.sceneDuration = 520 + elara.getRandom().nextInt(360); // 26~44s
        s.targetPos = headPos.toImmutable();
        s.cozySettled = false;
        s.cozyRequireHome = true;
        s.cozyReadingOnBed = (now - s.lastBookReadTick >= BOOK_READ_COOLDOWN_TICKS) && elara.getRandom().nextInt(4) == 0;
        if (s.cozyReadingOnBed) s.lastBookReadTick = now;
        s.cozyWalkTicks = 0;
        s.cozyExitSpot = null;
        s.cozySeatPos = null;
        elara.setActivity(s.cozyReadingOnBed ? "准备去床边坐着看会儿书" : "准备去床边坐会儿");
        return true;
    }

    private static boolean beginHomeDayNap(ServerWorld sw, ElaraEntity elara, State s, BlockPos bedPos, long now) {
        BlockPos headPos = resolveBedHead(sw, bedPos);
        if (headPos == null || !isHomeBedFreeForElara(sw, headPos, elara)) return false;
        s.scene = Scene.HOME_DAY_NAP;
        s.sceneStartTick = now;
        s.sceneDuration = 640 + elara.getRandom().nextInt(460); // 32~55s cozy daytime nap!
        s.targetPos = headPos.toImmutable();
        s.cozySettled = false;
        s.cozyRequireHome = true;
        s.cozyWalkTicks = 0;
        s.cozyExitSpot = null;
        s.cozySeatPos = null;
        elara.setActivity("犯困了，准备去床上眯一会儿");
        return true;
    }

    private static boolean beginIdleReadBook(ServerWorld sw, ElaraEntity elara, State s, long now) {
        s.lastBookReadTick = now;
        s.scene = Scene.IDLE_READ_BOOK;
        s.sceneStartTick = now;
        s.sceneDuration = 340 + elara.getRandom().nextInt(260); // 17~30s calm reading!
        s.cozySettled = true;
        s.cozyWalkTicks = 0;
        s.cozyExitSpot = null;
        s.cozyFacingYaw = elara.bodyYaw;
        elara.getNavigation().stop();
        elara.setVelocity(0.0, elara.getVelocity().y, 0.0);
        elara.setYaw(s.cozyFacingYaw);
        elara.setBodyYaw(s.cozyFacingYaw);
        elara.setHeadYaw(s.cozyFacingYaw);
        elara.setPitch(24.0f);
        elara.playAnim(ElaraEntity.ANIM_IDLE_READ_TURN, s.sceneDuration);
        elara.setActivity("正安静地翻看魔导书");
        if (elara.getRandom().nextInt(100) < 55) {
            DynamicCompanionLines.speak(elara, "idle_read_start", "空闲无事时你召唤出自己的悬浮魔导书安静翻看，自言自语一句轻松可爱的话");
        }
        return true;
    }

    private static boolean tryStartNearestCozySpot(ServerWorld sw, ElaraEntity elara, State s, BlockPos origin, boolean atOwnHome, long now) {
        List<Scene> candidates = new ArrayList<>();
        BlockPos hearth = findHearthSpot(sw, origin, 9);
        BlockPos window = atOwnHome ? findWindowSpot(sw, origin, 9) : null;
        BlockPos flower = findFlowerSpot(sw, origin, 9);
        BlockPos bench  = atOwnHome ? findBenchSeatSpot(sw, origin, 9) : null;
        if (hearth != null) candidates.add(Scene.HOME_WARM_HANDS);
        if (window != null) candidates.add(Scene.HOME_WINDOW_GAZE);
        if (flower != null) candidates.add(Scene.IDLE_SMELL_FLOWER);
        if (bench  != null) candidates.add(Scene.HOME_BENCH_SIT);
        if (candidates.isEmpty()) return false;

        Scene picked = candidates.get(elara.getRandom().nextInt(candidates.size()));
        BlockPos target = switch (picked) {
            case HOME_WARM_HANDS -> hearth;
            case HOME_WINDOW_GAZE -> window;
            case IDLE_SMELL_FLOWER -> flower;
            case HOME_BENCH_SIT -> bench;
            default -> null;
        };
        if (target == null) return false;

        s.scene = picked;
        s.sceneStartTick = now;
        s.sceneDuration = 300 + elara.getRandom().nextInt(220); // 15~26s
        s.targetPos = target.toImmutable();
        s.cozySettled = false;
        s.cozyWalkTicks = 0;
        s.cozyExitSpot = null;
        elara.setActivity(switch (picked) {
            case HOME_WARM_HANDS -> "过去烤烤手取暖";
            case HOME_WINDOW_GAZE -> "去窗边发会儿呆";
            case IDLE_SMELL_FLOWER -> "过去闻闻花香";
            case HOME_BENCH_SIT -> "找个台阶坐会儿";
            default -> "悠闲放松中";
        });
        return true;
    }

    private static void tickHomeBedEdgeSit(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        if (s.targetPos == null || !sw.getBlockState(s.targetPos).isIn(BlockTags.BEDS)) {
            endScene(elara, owner, s);
            return;
        }
        if ((now % 10L == 0L || !s.cozySettled) && !isBedFreeForElara(sw, s.targetPos, elara, s.cozyRequireHome, s.cozySettled)) {
            endScene(elara, owner, s);
            return;
        }
        if (elara.isFollowing() && elara.squaredDistanceTo(owner) > 16.5 * 16.5) {
            endScene(elara, owner, s);
            elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 26);
            return;
        }

        if (!s.cozySettled) {
            BedEdgeSeat seat = findBestBedEdgeSeat(sw, s.targetPos, owner, false);
            if (seat == null) {
                endScene(elara, owner, s);
                return;
            }
            Vec3d walkGoal = seat.exitSpot();
            if (++s.cozyWalkTicks > 95) {
                endScene(elara, owner, s);
                return;
            }
            if (elara.squaredDistanceTo(walkGoal) > 1.85 * 1.85) {
                if (s.cozyWalkTicks % 8 == 1) {
                    elara.getNavigation().startMovingTo(walkGoal.x, walkGoal.y, walkGoal.z, ConfigManager.get().behavior.moveSpeed * 0.92);
                }
                elara.getLookControl().lookAt(walkGoal);
                return;
            }
            // Sit cleanly right on the open edge of the bed with legs extending naturally into clear bedroom air!
            s.cozySettled = true;
            s.sceneStartTick = now;
            s.cozyExitSpot = seat.exitSpot();
            s.cozySeatPos = seat.seatPos();
            s.cozyFacingYaw = seat.facingYaw();

            elara.getNavigation().stop();
            elara.setNoGravity(true);
            elara.noClip = true;
            elara.setVelocity(Vec3d.ZERO);
            elara.velocityDirty = true;
            elara.setAnchorYaw(s.cozyFacingYaw);
            elara.setIdlePosture(ElaraEntity.POSTURE_BED_EDGE_SIT);
            elara.setYaw(s.cozyFacingYaw);
            elara.setBodyYaw(s.cozyFacingYaw);
            elara.setHeadYaw(s.cozyFacingYaw);
            elara.setPitch(s.cozyReadingOnBed ? 26.0f : 4.0f);
            elara.requestTeleport(seat.seatPos().x, seat.seatPos().y, seat.seatPos().z);

            int anim = s.cozyReadingOnBed ? ElaraEntity.ANIM_BED_EDGE_SIT_READ : ElaraEntity.ANIM_BED_EDGE_SIT;
            elara.playAnim(anim, s.sceneDuration);
            elara.setActivity(s.cozyReadingOnBed ? "坐在床边翻看魔导书" : "坐在床边歇脚发呆");
            sw.spawnParticles(ParticleTypes.HEART, seat.seatPos().x, seat.seatPos().y + 1.15, seat.seatPos().z, 2, 0.25, 0.12, 0.25, 0.01);
            if (s.cozyReadingOnBed) {
                DynamicCompanionLines.speak(elara, "bed_duck_sit_read_start", "你在家坐在床边晃着腿，把魔导书浮在面前悠闲翻看");
            } else {
                DynamicCompanionLines.speak(elara, "bed_duck_sit_start", "你在家坐在软绵绵的床边轻轻晃着双腿歇脚放松");
            }
            return;
        }

        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration) {
            endScene(elara, owner, s);
            elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 30);
            return;
        }

        elara.getNavigation().stop();
        elara.setNoGravity(true);
        elara.noClip = true;
        if (s.cozySeatPos != null && elara.squaredDistanceTo(s.cozySeatPos) > 1e-4) {
            elara.setPosition(s.cozySeatPos.x, s.cozySeatPos.y, s.cozySeatPos.z);
        }
        elara.setVelocity(Vec3d.ZERO);
        elara.setIdlePosture(ElaraEntity.POSTURE_BED_EDGE_SIT);
        // Keep torso/hips strictly locked outward off the bed edge so legs NEVER spin into walls or mattress!
        elara.setYaw(s.cozyFacingYaw);
        elara.setBodyYaw(s.cozyFacingYaw);

        int baseAnim = s.cozyReadingOnBed ? ElaraEntity.ANIM_BED_EDGE_SIT_READ : ElaraEntity.ANIM_BED_EDGE_SIT;
        if (elara.getAnimId() == ElaraEntity.ANIM_NONE) {
            elara.playAnim(baseAnim, (int) Math.max(40, s.sceneDuration - age));
        }

        double distSq = elara.squaredDistanceTo(owner);
        if (s.cozyReadingOnBed) {
            elara.setHeadYaw(s.cozyFacingYaw);
            elara.setPitch(26.0f);
        } else if (distSq <= 6.0 * 6.0) {
            // Smooth clamped head tracking ONLY (ZERO LookControl/BodyControl fighting -> ZERO twitching!)
            lookHeadClamped(elara, s.cozyFacingYaw, owner.getEyePos(), 52.0f, 0.22f);
        } else {
            float curHead = elara.getHeadYaw();
            elara.setHeadYaw(curHead + MathHelper.wrapDegrees(s.cozyFacingYaw - curHead) * 0.14f);
            elara.setPitch(MathHelper.lerp(0.14f, elara.getPitch(), 4.0f));
        }
        updateCozyPrompt(owner, elara, s, now, distSq <= 3.1 * 3.1,
            "右键：摸摸头陪她  ·  左键轻点：戳戳脸蛋捉弄她");
    }

    private static void settleIntoBedNap(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now, boolean speakLine) {
        s.cozySettled = true;
        s.sceneStartTick = now;
        s.cozyExitSpot = findBestBedsideSpot(sw, s.targetPos, owner);
        BlockState bedSt = sw.getBlockState(s.targetPos);
        Direction bedFacing = bedSt.contains(BedBlock.FACING) ? bedSt.get(BedBlock.FACING) : Direction.NORTH;
        float napYaw = bedFacing.getOpposite().getPositiveHorizontalDegrees();
        s.cozyFacingYaw = napYaw;
        // Exact mattress top surface (0.5625) anchored cleanly with zero gravity & noClip -> ZERO sinking, ZERO twitching!
        s.cozySeatPos = new Vec3d(s.targetPos.getX() + 0.5, s.targetPos.getY() + 0.5625, s.targetPos.getZ() + 0.5);

        elara.getNavigation().stop();
        elara.setNoGravity(true);
        elara.noClip = true;
        elara.setVelocity(Vec3d.ZERO);
        elara.velocityDirty = true;
        elara.setAnchorYaw(napYaw);
        elara.setIdlePosture(ElaraEntity.POSTURE_NONE);
        elara.setYaw(napYaw);
        elara.setBodyYaw(napYaw);
        elara.setHeadYaw(napYaw);
        elara.setPitch(0.0f);
        elara.setCuddleSide(1);
        elara.setCuddleSleeping(true);
        elara.requestTeleport(s.cozySeatPos.x, s.cozySeatPos.y, s.cozySeatPos.z);
        elara.playAnim(ElaraEntity.ANIM_SLEEP_CUDDLE, s.sceneDuration);
        elara.setActivity("在床上睡午觉打盹");
        if (speakLine) {
            DynamicCompanionLines.speak(elara, "day_nap_start", "在家里犯困了，躺到床上盖好被子舒舒服服眯一会儿");
        }
    }

    private static void tickHomeDayNap(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        if (s.targetPos == null || !sw.getBlockState(s.targetPos).isIn(BlockTags.BEDS)) {
            endScene(elara, owner, s);
            return;
        }
        if ((now % 10L == 0L || !s.cozySettled) && !isBedFreeForElara(sw, s.targetPos, elara, s.cozyRequireHome, s.cozySettled)) {
            endScene(elara, owner, s);
            return;
        }
        if (elara.isFollowing() && elara.squaredDistanceTo(owner) > 22.0 * 22.0) {
            endScene(elara, owner, s);
            elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 32);
            return;
        }

        if (!s.cozySettled) {
            Vec3d walkTarget = findBestBedsideSpot(sw, s.targetPos, owner);
            if (++s.cozyWalkTicks > 95) {
                endScene(elara, owner, s);
                return;
            }
            if (elara.squaredDistanceTo(walkTarget) > 1.85 * 1.85) {
                if (s.cozyWalkTicks % 8 == 1) {
                    elara.getNavigation().startMovingTo(walkTarget.x, walkTarget.y, walkTarget.z, ConfigManager.get().behavior.moveSpeed * 0.88);
                }
                elara.getLookControl().lookAt(walkTarget);
                return;
            }
            settleIntoBedNap(sw, elara, owner, s, now, true);
            return;
        }

        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration) {
            endScene(elara, owner, s);
            elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 36);
            return;
        }

        elara.getNavigation().stop();
        elara.setNoGravity(true);
        elara.noClip = true;
        if (s.cozySeatPos != null && elara.squaredDistanceTo(s.cozySeatPos) > 1e-4) {
            elara.setPosition(s.cozySeatPos.x, s.cozySeatPos.y, s.cozySeatPos.z);
        }
        elara.setVelocity(Vec3d.ZERO);
        elara.setCuddleSleeping(true);
        elara.setYaw(s.cozyFacingYaw);
        elara.setBodyYaw(s.cozyFacingYaw);
        elara.setHeadYaw(s.cozyFacingYaw);
        elara.setPitch(0.0f);
        if (age % 28 == 0) {
            sw.spawnParticles(new DustParticleEffect(0xFFE0B2, 0.72f),
                elara.getX(), elara.getY() + 0.55, elara.getZ(), 2, 0.25, 0.14, 0.25, 0.01);
        }
        double distSq = elara.squaredDistanceTo(owner);
        updateCozyPrompt(owner, elara, s, now, distSq <= 3.1 * 3.1,
            "右键：轻轻盖被子摸头  ·  左键轻点：坏心眼捏脸叫醒");
    }

    private static void tickIdleReadBook(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        long age = now - s.sceneStartTick;
        double distSq = elara.squaredDistanceTo(owner);
        if (age >= s.sceneDuration || (elara.isFollowing() && distSq > 11.5 * 11.5)) {
            endScene(elara, owner, s);
            return;
        }
        elara.getNavigation().stop();
        elara.setVelocity(0.0, elara.getVelocity().y, 0.0);
        // Lock body & head squarely toward the floating Grimoire straight ahead (never fight LookControl -> ZERO twitch!)
        elara.setYaw(s.cozyFacingYaw);
        elara.setBodyYaw(s.cozyFacingYaw);
        elara.setHeadYaw(s.cozyFacingYaw);
        elara.setPitch(28.0f);

        if (elara.getAnimId() == ElaraEntity.ANIM_NONE) {
            elara.playAnim(ElaraEntity.ANIM_IDLE_READ_TURN, (int) Math.max(40, s.sceneDuration - age));
        }
        updateCozyPrompt(owner, elara, s, now, distSq <= 2.85 * 2.85,
            "右键：凑过去一起看书  ·  左键轻点：坏心眼合上书吓她");
    }

    private static void tickCozyFurnitureScene(ServerWorld sw, ElaraEntity elara, ServerPlayerEntity owner, State s, long now) {
        if (s.targetPos == null) {
            endScene(elara, owner, s);
            return;
        }
        double ownerDistSq = elara.squaredDistanceTo(owner);
        double abandonDist = (s.scene == Scene.HOME_BENCH_SIT) ? 15.5 : 11.5;
        if (elara.isFollowing() && ownerDistSq > abandonDist * abandonDist) {
            endScene(elara, owner, s);
            return;
        }

        if (!s.cozySettled) {
            Vec3d spotCenter = Vec3d.ofCenter(s.targetPos);
            if (++s.cozyWalkTicks > 90) {
                endScene(elara, owner, s);
                return;
            }
            double arriveR = (s.scene == Scene.HOME_BENCH_SIT) ? 1.9 : 1.75;
            if (elara.squaredDistanceTo(spotCenter) > arriveR * arriveR) {
                if (s.cozyWalkTicks % 8 == 1) {
                    elara.getNavigation().startMovingTo(spotCenter.x, spotCenter.y, spotCenter.z, ConfigManager.get().behavior.moveSpeed * 0.92);
                }
                elara.getLookControl().lookAt(spotCenter);
                return;
            }
            s.cozySettled = true;
            s.sceneStartTick = now;
            elara.getNavigation().stop();

            switch (s.scene) {
                case HOME_WARM_HANDS -> {
                    facePoint(elara, spotCenter);
                    elara.setIdlePosture(ElaraEntity.POSTURE_CROUCH_COZY);
                    elara.playAnim(ElaraEntity.ANIM_WARM_HANDS, s.sceneDuration);
                    elara.setActivity("在炉火旁暖呼呼地烤手");
                    DynamicCompanionLines.speak(elara, "home_warm_hands", "你在营火或点亮的熔炉旁蹲下来伸手烤火取暖，舒服地轻叹一句");
                }
                case HOME_WINDOW_GAZE -> {
                    facePoint(elara, spotCenter);
                    elara.setIdlePosture(ElaraEntity.POSTURE_NONE);
                    elara.playAnim(ElaraEntity.ANIM_WINDOW_GAZE, s.sceneDuration);
                    elara.setActivity("站在窗边看外面的风景");
                    DynamicCompanionLines.speak(elara, "home_window_gaze", "你走到家里的玻璃窗边向外张望发呆，随口聊聊窗外的天气或风景");
                }
                case IDLE_SMELL_FLOWER -> {
                    facePoint(elara, spotCenter);
                    elara.setIdlePosture(ElaraEntity.POSTURE_CROUCH_COZY);
                    elara.playAnim(ElaraEntity.ANIM_SMELL_FLOWER, s.sceneDuration);
                    elara.setActivity("蹲下来闻路边的小花");
                    sw.spawnParticles(ParticleTypes.HAPPY_VILLAGER, spotCenter.x, spotCenter.y + 0.35, spotCenter.z, 4, 0.25, 0.2, 0.25, 0.02);
                    DynamicCompanionLines.speak(elara, "idle_smell_flower", "你看到好看的花朵蹲下来轻轻凑近闻花香，开心地跟玩家分享");
                }
                case HOME_BENCH_SIT -> {
                    s.cozyExitSpot = elara.getEntityPos();
                    BlockState st = sw.getBlockState(s.targetPos);
                    Direction seatOut = (st.getBlock() instanceof StairsBlock && st.contains(Properties.HORIZONTAL_FACING))
                        ? st.get(Properties.HORIZONTAL_FACING).getOpposite()
                        : Direction.fromHorizontalDegrees(elara.getYaw());
                    s.cozyFacingYaw = seatOut.getPositiveHorizontalDegrees();
                    s.cozySeatPos = new Vec3d(s.targetPos.getX() + 0.5 + seatOut.getOffsetX() * 0.14, s.targetPos.getY() + 0.50, s.targetPos.getZ() + 0.5 + seatOut.getOffsetZ() * 0.14);
                    elara.setNoGravity(true);
                    elara.noClip = true;
                    elara.setVelocity(Vec3d.ZERO);
                    elara.velocityDirty = true;
                    elara.setAnchorYaw(s.cozyFacingYaw);
                    elara.setYaw(s.cozyFacingYaw);
                    elara.setBodyYaw(s.cozyFacingYaw);
                    elara.setHeadYaw(s.cozyFacingYaw);
                    elara.setPitch(0.0f);
                    elara.setIdlePosture(ElaraEntity.POSTURE_BENCH_SIT);
                    elara.requestTeleport(s.cozySeatPos.x, s.cozySeatPos.y, s.cozySeatPos.z);
                    elara.playAnim(ElaraEntity.ANIM_BENCH_SWING, s.sceneDuration);
                    elara.setActivity("坐在台阶上晃腿发呆");
                    DynamicCompanionLines.speak(elara, "home_bench_sit", "你在家找了个木台阶当沙发坐上去轻轻晃着双腿哼歌放松");
                }
                default -> {}
            }
            return;
        }

        long age = now - s.sceneStartTick;
        if (age >= s.sceneDuration) {
            endScene(elara, owner, s);
            return;
        }

        elara.getNavigation().stop();
        if (s.scene == Scene.HOME_BENCH_SIT) {
            elara.setNoGravity(true);
            elara.noClip = true;
            if (s.cozySeatPos != null && elara.squaredDistanceTo(s.cozySeatPos) > 1e-4) {
                elara.setPosition(s.cozySeatPos.x, s.cozySeatPos.y, s.cozySeatPos.z);
            }
            elara.setVelocity(Vec3d.ZERO);
            elara.setIdlePosture(ElaraEntity.POSTURE_BENCH_SIT);
            elara.setYaw(s.cozyFacingYaw);
            elara.setBodyYaw(s.cozyFacingYaw);
        } else if (s.scene == Scene.HOME_WARM_HANDS || s.scene == Scene.IDLE_SMELL_FLOWER) {
            elara.setIdlePosture(ElaraEntity.POSTURE_CROUCH_COZY);
        }

        if (s.scene == Scene.HOME_WARM_HANDS && age % 18 == 0) {
            sw.spawnParticles(new DustParticleEffect(0xFFB74D, 0.75f),
                elara.getX(), elara.getY() + 0.95, elara.getZ(), 2, 0.25, 0.15, 0.25, 0.01);
        }
        updateCozyPrompt(owner, elara, s, now, ownerDistSq <= 2.9 * 2.9,
            "右键：摸摸头陪她  ·  左键轻点：轻轻戳一下逗她");
    }

    private static void updateCozyPrompt(ServerPlayerEntity owner, ElaraEntity elara, State s, long now, boolean show, String text) {
        if (show) {
            if (!s.showingCozyPrompt || now - s.lastCozyPromptTick >= 30L) {
                s.showingCozyPrompt = true;
                s.lastCozyPromptTick = now;
                ElaraPlatform.sendToPlayer(owner, new InteractPromptPayload(elara.getId(), text, 45));
            }
        } else if (s.showingCozyPrompt) {
            s.showingCozyPrompt = false;
            ElaraPlatform.sendToPlayer(owner, InteractPromptPayload.clear());
        }
    }

    /**
     * Strict home-bed ownership &amp; occupancy check shared with {@link xyz.apollodorus.elara.entity.goal.SleepAtHomeGoal}:
     * <ul>
     *   <li>Requires {@code elara.getHomePos() != null} and the bed to be inside her own home radius (&le;18 blocks);</li>
     *   <li>Checks BOTH HEAD and FOOT halves have {@code BedBlock.OCCUPIED == false};</li>
     *   <li>Checks ZERO other living entities (Villagers, Players, mobs) are sleeping on or standing on either bed half;</li>
     *   <li>Checks clear headroom above both halves so she never clips into a ceiling!</li>
     * </ul>
     */
    public static boolean isHomeBedFreeForElara(ServerWorld sw, BlockPos anyBedPos, ElaraEntity elara) {
        return isBedFreeForElara(sw, anyBedPos, elara, true, false);
    }

    /**
     * Bed availability check:
     * <ul>
     *   <li>When {@code requireHome} is true, enforces home-radius ownership (&le;18 blocks);</li>
     *   <li>Always rejects beds where HEAD or FOOT has {@code BedBlock.OCCUPIED == true} or blocked headroom;</li>
     *   <li>Always rejects if another entity (Villager/Player/mob) is {@code isSleeping()} on this bed;</li>
     *   <li>Before settling ({@code alreadySettled == false}), only checks entities standing ON TOP of the mattress itself
     *       (strictly inset inside the bed footprint, NEVER expanding into the bedside walking aisle where the player stands!).</li>
     * </ul>
     */
    private static boolean isBedFreeForElara(ServerWorld sw, BlockPos anyBedPos, ElaraEntity elara,
                                             boolean requireHome, boolean alreadySettled) {
        if (sw == null || anyBedPos == null || elara == null) return false;
        if (requireHome) {
            BlockPos home = elara.getHomePos();
            if (home == null || home.getSquaredDistance(anyBedPos) > 18.0 * 18.0) return false;
        }
        BlockPos headPos = resolveBedHead(sw, anyBedPos);
        if (headPos == null) return false;
        BlockState headSt = sw.getBlockState(headPos);
        if (!headSt.isIn(BlockTags.BEDS) || !headSt.contains(BedBlock.FACING)) return false;
        if (headSt.contains(BedBlock.OCCUPIED) && headSt.get(BedBlock.OCCUPIED)) return false;

        Direction facing = headSt.get(BedBlock.FACING);
        BlockPos footPos = headPos.offset(facing.getOpposite());
        BlockState footSt = sw.getBlockState(footPos);
        if (footSt.isIn(BlockTags.BEDS) && footSt.contains(BedBlock.OCCUPIED) && footSt.get(BedBlock.OCCUPIED)) {
            return false;
        }

        // Verify clear headroom above the bed so she never clips into ceilings/bunks
        if (!sw.getBlockState(headPos.up()).getCollisionShape(sw, headPos.up()).isEmpty()
                || !sw.getBlockState(footPos.up()).getCollisionShape(sw, footPos.up()).isEmpty()) {
            return false;
        }

        // Check for any sleeping occupant on this bed (villager/player)
        Box sleepCheckBox = new Box(
            Math.min(headPos.getX(), footPos.getX()),
            headPos.getY(),
            Math.min(headPos.getZ(), footPos.getZ()),
            Math.max(headPos.getX(), footPos.getX()) + 1.0,
            headPos.getY() + 1.5,
            Math.max(headPos.getZ(), footPos.getZ()) + 1.0
        );
        if (!sw.getEntitiesByClass(LivingEntity.class, sleepCheckBox,
                e -> e != elara && e.isAlive() && e.isSleeping()).isEmpty()) {
            return false;
        }

        // Once Elara is already settled on the bed, the player standing beside the bed to watch or pat her head MUST NEVER kick her off!
        if (alreadySettled) return true;

        // Before settling, reject only if another mob/player is literally standing ON TOP of the mattress (strictly inset inside bed!)
        Box mattressTop = new Box(
            Math.min(headPos.getX(), footPos.getX()) + 0.15,
            headPos.getY() + 0.45,
            Math.min(headPos.getZ(), footPos.getZ()) + 0.15,
            Math.max(headPos.getX(), footPos.getX()) + 0.85,
            headPos.getY() + 1.50,
            Math.max(headPos.getZ(), footPos.getZ()) + 0.85
        );
        return sw.getEntitiesByClass(LivingEntity.class, mattressTop,
            e -> e != elara && e.isAlive() && e.getBoundingBox().intersects(mattressTop)).isEmpty();
    }

    /** Finds the nearest UNOCCUPIED bed strictly inside Elara's own home radius! */
    public static BlockPos findUnoccupiedHomeBed(ServerWorld sw, BlockPos home, ElaraEntity elara, int radius) {
        if (sw == null || home == null || elara == null) return null;
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -4; dy <= 5; dy++) {
                    BlockPos p = home.add(dx, dy, dz);
                    BlockState st = sw.getBlockState(p);
                    if (!st.isIn(BlockTags.BEDS)) continue;
                    if (st.contains(BedBlock.PART) && st.get(BedBlock.PART) != BedPart.HEAD) continue;
                    if (!isHomeBedFreeForElara(sw, p, elara)) continue;
                    double d = elara.squaredDistanceTo(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
                    if (d < bestDist) {
                        bestDist = d;
                        best = p.toImmutable();
                    }
                }
            }
        }
        return best;
    }

    private static BlockPos resolveBedHead(ServerWorld sw, BlockPos pos) {
        BlockState st = sw.getBlockState(pos);
        if (!st.isIn(BlockTags.BEDS)) return null;
        if (st.contains(BedBlock.PART) && st.get(BedBlock.PART) == BedPart.FOOT && st.contains(BedBlock.FACING)) {
            BlockPos head = pos.offset(st.get(BedBlock.FACING));
            if (sw.getBlockState(head).isIn(BlockTags.BEDS)) return head;
        }
        return pos;
    }

    private static BlockPos findHearthSpot(ServerWorld sw, BlockPos origin, int radius) {
        return WorkUtil.findNearestBlock(sw, origin, radius, st ->
            (st.getBlock() instanceof CampfireBlock && st.contains(Properties.LIT) && st.get(Properties.LIT))
                || (st.getBlock() instanceof AbstractFurnaceBlock && st.contains(Properties.LIT) && st.get(Properties.LIT)),
            Collections.emptySet());
    }

    private static BlockPos findWindowSpot(ServerWorld sw, BlockPos origin, int radius) {
        return WorkUtil.findNearestBlock(sw, origin, radius, st -> {
            String path = Registries.BLOCK.getId(st.getBlock()).getPath();
            return path.contains("glass") && !path.contains("tinted");
        }, Collections.emptySet());
    }

    private static BlockPos findFlowerSpot(ServerWorld sw, BlockPos origin, int radius) {
        return WorkUtil.findNearestBlock(sw, origin, radius, st -> {
            if (st.isIn(BlockTags.FLOWERS)) return true;
            String path = Registries.BLOCK.getId(st.getBlock()).getPath();
            return path.startsWith("potted_") || path.contains("azalea") || path.equals("sweet_berry_bush");
        }, Collections.emptySet());
    }

    private static BlockPos findBenchSeatSpot(ServerWorld sw, BlockPos origin, int radius) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos p = origin.add(dx, dy, dz);
                    BlockState st = sw.getBlockState(p);
                    if (!st.isIn(BlockTags.WOODEN_STAIRS) || !st.contains(Properties.BLOCK_HALF)
                            || st.get(Properties.BLOCK_HALF) != BlockHalf.BOTTOM) continue;
                    if (!sw.getBlockState(p.up()).getCollisionShape(sw, p.up()).isEmpty()
                            || !sw.getBlockState(p.up(2)).getCollisionShape(sw, p.up(2)).isEmpty()) continue;
                    // Avoid actual multi-step staircase steps (only sit when there isn't another stair right behind going up!)
                    if (st.contains(Properties.HORIZONTAL_FACING)) {
                        BlockPos behindUp = p.offset(st.get(Properties.HORIZONTAL_FACING)).up();
                        if (sw.getBlockState(behindUp).isIn(BlockTags.STAIRS)) continue;
                    }
                    double d = p.getSquaredDistance(origin);
                    if (d < bestDist) { bestDist = d; best = p.toImmutable(); }
                }
            }
        }
        return best;
    }

    // ==================== DAILY COMPANION MOMENTS ====================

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

        // A. Reunion Cheerful Wave when catching up after being >18 blocks apart (90s CD, out of combat, NO cinema bars!)
        if (distSq > 18.0 * 18.0) {
            s.wasFarApart = true;
        } else if (s.wasFarApart && distSq < 5.5 * 5.5) {
            s.wasFarApart = false;
            if (elara.getAnimId() == ElaraEntity.ANIM_NONE && elara.getTarget() == null
                    && now - s.lastReunionWaveTick >= REUNION_WAVE_COOLDOWN_TICKS) {
                s.lastReunionWaveTick = now;
                facePoint(elara, owner.getEyePos());
                elara.playAnim(ElaraEntity.ANIM_IDLE_WAVE, 32);
                DynamicCompanionLines.speak(elara, "reunion_wave", "隔了一段距离终于重新追上玩家汇合，开心地挥手打招呼");
            }
        }

        // B. Thunderstorm Startle & Lean-In (keep cute animation & line, NO disruptive cinema bars in storms/boss lightning!)
        boolean thunderNow = sw.isThundering() && sw.isSkyVisible(elara.getBlockPos());
        if (thunderNow && !s.wasThundering && distSq <= 14.0 * 14.0 && now - s.lastThunderStartleTick > 1800L) {
            s.lastThunderStartleTick = now;
            elara.playAnim(ElaraEntity.ANIM_THUNDER_STARTLE, 38);
            elara.getNavigation().startMovingTo(owner, ConfigManager.get().behavior.moveSpeed * 1.15);
            DynamicCompanionLines.speak(elara, "thunder_cling", "天上突然打雷，你吓得捂耳朵往玩家身边靠");
        }
        s.wasThundering = thunderNow;

        // B2. Rain Shelter Cozy Shake-Off (keep cute animation & splash, NO sudden cinema bars!)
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
            sw.spawnParticles(ParticleTypes.SPLASH, elara.getX(), elara.getY() + 1.1, elara.getZ(), 10, 0.35, 0.35, 0.35, 0.05);
            DynamicCompanionLines.speak(elara, "rain_shelter", "外面下着大雨，你们刚一起躲进屋檐或山洞避雨，你甩掉袖子上的水珠往他身边凑");
        } else if (!rainingWorld) {
            s.wasInRain = false;
        }

        // B3. Caring Meal Handoff when player is hungry (<= 10) out of combat (NO sudden camera/letterbox interrupt!)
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
                sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.82, elara.getZ(), 4, 0.3, 0.18, 0.3, 0.02);
                ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY() + 1.2, elara.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, 1.55f);
                DynamicCompanionLines.speak(elara, "hunger_care_feed", "发现玩家肚子很饿，你赶紧从包里拿出热乎食物双手递给他督促他吃");
                return;
            }
        }

        // C. Mutual Eye-Contact Galgame Reactions (7 varied cinematic scenes, strict mutual FOV, 24s CD + look-away anti-loop!)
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

        // D. Golden-Hour Sunset Side-by-Side Moment (natural serene posture + warm amber cinema bars!)
        long tod = sw.getTimeOfDay() % 24000L;
        if (tod >= 12050L && tod <= 12850L && distSq <= 7.0 * 7.0 && elara.isOwnerStationary()
                && sw.isSkyVisible(elara.getBlockPos()) && now - s.lastSunsetTick > 18000L) {
            s.lastSunsetTick = now;
            elara.playAnim(ElaraEntity.ANIM_STARGAZE_POINT, 72);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_SUNSET_MOMENT, 90, 1.46f, -2.5f, 0.0f, true));
            DynamicCompanionLines.speak(elara, "sunset_watch", "傍晚晚霞染红天空，你和玩家并肩站着安静看夕阳");
        }

        // D2. Midnight / Campfire Stargaze Moment (serene indigo free-look cinema bars!)
        boolean clearStarryNight = tod >= 14500L && tod <= 21500L && !sw.isRaining() && sw.isSkyVisible(elara.getBlockPos());
        if (clearStarryNight && distSq <= 6.5 * 6.5 && elara.isOwnerStationary()
                && now - s.lastStargazeTick > 18000L && elara.getAnimId() == ElaraEntity.ANIM_NONE) {
            s.lastStargazeTick = now;
            elara.playAnim(ElaraEntity.ANIM_STARGAZE_POINT, 80);
            ElaraPlatform.sendToPlayer(owner, new CinematicPayload(
                elara.getId(), CinematicPayload.SCENE_STARGAZE, 92, 1.46f, -2.5f, 0.0f, true));
            DynamicCompanionLines.speak(elara, "stargaze_moment", "晴朗的深夜满天繁星，你抬头指着星星和身旁的玩家轻声聊天");
        }

        // E. Rich Wuthering Waves-Inspired Standing Idle Showcase Rotation (anti-repeat shuffled deck, book reading strictly rate-limited!)
        if (elara.getAnimId() == ElaraEntity.ANIM_NONE && elara.getNavigation().isIdle()
                && !elara.isTouchingWater() && distSq <= 12.0 * 12.0 && now - s.lastIdleMicroTick >= 150L) {
            if (elara.getRandom().nextInt(42) == 0) {
                triggerShowpieceIdle(sw, elara, s, now, true);
            }
        }
    }

    /**
     * Triggers one of 9 varied Wuthering Waves-inspired idle animations (shuffled anti-repeat deck with live 3D VFX
     * — Shorekeeper fingertip butterflies &amp; air starlight piano, Phoebe prism mirror play, palm astrolabe weave,
     * starlight catch, breeze hair-tuck, gentle hum sway, lazy stretch, and rare rate-limited Grimoire reading!).
     */
    private static boolean triggerShowpieceIdle(ServerWorld sw, ElaraEntity elara, State s, long now, boolean allowRareBook) {
        s.lastIdleMicroTick = now;
        // Rare book-reading roll (~10%, strictly respecting 80s BOOK_READ_COOLDOWN_TICKS)
        if (allowRareBook && (now - s.lastBookReadTick) >= BOOK_READ_COOLDOWN_TICKS
                && elara.getRandom().nextInt(10) == 0) {
            return beginIdleReadBook(sw, elara, s, now);
        }
        if (s.idleShowpieceDeck.isEmpty()) {
            Collections.addAll(s.idleShowpieceDeck,
                ElaraEntity.ANIM_IDLE_BUTTERFLY_PERCH,
                ElaraEntity.ANIM_IDLE_ASTROLABE_WEAVE,
                ElaraEntity.ANIM_IDLE_PIANO_AIR,
                ElaraEntity.ANIM_IDLE_PRISM_PLAY,
                ElaraEntity.ANIM_IDLE_STAR_CATCH,
                ElaraEntity.ANIM_IDLE_HAIR_BREEZE,
                ElaraEntity.ANIM_IDLE_HUM_SWAY,
                ElaraEntity.ANIM_MORNING_STRETCH
            );
            Collections.shuffle(s.idleShowpieceDeck);
            if (s.idleShowpieceDeck.get(0) == s.lastIdleShowpiece && s.idleShowpieceDeck.size() > 1) {
                Collections.swap(s.idleShowpieceDeck, 0, s.idleShowpieceDeck.size() - 1);
            }
        }
        int chosen = s.idleShowpieceDeck.remove(0);
        s.lastIdleShowpiece = chosen;
        Vec3d pos = elara.getEntityPos();
        Vec3d fwd = elara.getRotationVector().multiply(1.0, 0.0, 1.0);
        if (fwd.lengthSquared() < 1e-4) fwd = new Vec3d(0, 0, 1);
        fwd = fwd.normalize();
        Vec3d handFront = pos.add(fwd.multiply(0.68)).add(0, 1.28, 0);

        switch (chosen) {
            case ElaraEntity.ANIM_IDLE_BUTTERFLY_PERCH -> {
                elara.playAnim(ElaraEntity.ANIM_IDLE_BUTTERFLY_PERCH, 86);
                VfxEventPayload.broadcast(sw, new VfxEventPayload(
                    elara.getId(), VfxEventPayload.VFX_STAR_BUTTERFLIES,
                    pos.x, pos.y + 1.15, pos.z,
                    handFront.x, handFront.y + 0.25, handFront.z,
                    0.55f, elara.getYaw(), StarlightAbilities.ICE_BLUE, StarlightAbilities.STAR_GOLD, 0));
                ElaraCombatEngine.playSfx(sw, handFront.x, handFront.y, handFront.z,
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.45f, 1.85f);
            }
            case ElaraEntity.ANIM_IDLE_ASTROLABE_WEAVE -> {
                elara.playAnim(ElaraEntity.ANIM_IDLE_ASTROLABE_WEAVE, 84);
                VfxEventPayload.broadcast(sw, new VfxEventPayload(
                    elara.getId(), VfxEventPayload.VFX_MINI_RING,
                    handFront.x, handFront.y - 0.10, handFront.z,
                    handFront.x, handFront.y, handFront.z,
                    0.46f, elara.getYaw(), StarlightAbilities.ICE_BLUE, StarlightAbilities.STAR_GOLD, 0));
                ElaraCombatEngine.playSfx(sw, handFront.x, handFront.y, handFront.z,
                    SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.40f, 1.65f);
            }
            case ElaraEntity.ANIM_IDLE_PIANO_AIR -> {
                elara.playAnim(ElaraEntity.ANIM_IDLE_PIANO_AIR, 92);
                // Delicate musical chime triad matching her floating fingertips!
                float[] pitches = { 1.18f, 1.48f, 1.76f, 1.98f };
                for (int i = 0; i < pitches.length; i++) {
                    final float pitch = pitches[i];
                    final int idx = i;
                    xyz.apollodorus.elara.combat.AbilityManager.delay(sw, now + 8L + i * 14L, () -> {
                        if (!elara.isAlive() || elara.getAnimId() != ElaraEntity.ANIM_IDLE_PIANO_AIR) return;
                        Vec3d p = elara.getEntityPos().add(0, 1.25, 0);
                        sw.spawnParticles(ParticleTypes.NOTE, p.x, p.y + 0.3, p.z, 1, 0.35, 0.15, 0.35, (idx * 0.18));
                        sw.spawnParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 2, 0.35, 0.12, 0.35, 0.01);
                        ElaraCombatEngine.playSfx(sw, p.x, p.y, p.z,
                            SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.42f, pitch);
                    });
                }
            }
            case ElaraEntity.ANIM_IDLE_PRISM_PLAY -> {
                elara.playAnim(ElaraEntity.ANIM_IDLE_PRISM_PLAY, 78);
                sw.spawnParticles(ParticleTypes.END_ROD, handFront.x, handFront.y, handFront.z, 5, 0.22, 0.18, 0.22, 0.02);
                ElaraCombatEngine.playSfx(sw, handFront.x, handFront.y, handFront.z,
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.42f, 1.72f);
            }
            case ElaraEntity.ANIM_IDLE_STAR_CATCH -> {
                elara.playAnim(ElaraEntity.ANIM_IDLE_STAR_CATCH, 76);
                sw.spawnParticles(new DustParticleEffect(StarlightAbilities.STAR_GOLD, 0.9f),
                    handFront.x, handFront.y + 0.65, handFront.z, 8, 0.32, 0.35, 0.32, 0.01);
                sw.spawnParticles(ParticleTypes.END_ROD, handFront.x, handFront.y + 0.55, handFront.z, 4, 0.25, 0.25, 0.25, 0.01);
            }
            case ElaraEntity.ANIM_IDLE_HAIR_BREEZE -> elara.playAnim(ElaraEntity.ANIM_IDLE_HAIR_BREEZE, 62);
            case ElaraEntity.ANIM_IDLE_HUM_SWAY -> {
                elara.playAnim(ElaraEntity.ANIM_IDLE_HUM_SWAY, 74);
                sw.spawnParticles(ParticleTypes.NOTE, pos.x, pos.y + 1.9, pos.z, 2, 0.28, 0.12, 0.28, 0.3);
            }
            default -> elara.playAnim(ElaraEntity.ANIM_MORNING_STRETCH, 46);
        }
        return true;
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

    private record BedEdgeSeat(Vec3d seatPos, float facingYaw, Vec3d exitSpot, int sideSign) {}

    /**
     * Finds a verified open edge on the bed (left long side, right long side, or foot edge) with completely clear air
     * in front of her legs and clear headroom above so sitting on the bed edge NEVER clips walls, nightstands, or beds!
     */
    private static BedEdgeSeat findBestBedEdgeSeat(ServerWorld sw, BlockPos anyBedPos, ServerPlayerEntity owner, boolean preferFootHalf) {
        BlockPos headPos = resolveBedHead(sw, anyBedPos);
        if (headPos == null) return null;
        BlockState st = sw.getBlockState(headPos);
        if (!st.isIn(BlockTags.BEDS) || !st.contains(BedBlock.FACING)) return null;
        Direction bedFacing = st.get(BedBlock.FACING); // FOOT -> HEAD
        BlockPos footPos = headPos.offset(bedFacing.getOpposite());
        Direction cw = bedFacing.rotateYClockwise();
        Direction ccw = bedFacing.rotateYCounterclockwise();

        List<BedEdgeSeat> candidates = new ArrayList<>(3);
        Direction[] longSides = { cw, ccw };
        for (int i = 0; i < longSides.length; i++) {
            Direction out = longSides[i];
            int sideSign = (i == 0) ? -1 : 1;
            boolean headClear = isAirClear(sw, headPos.up()) && isAirClear(sw, headPos.offset(out)) && isAirClear(sw, headPos.offset(out).up());
            boolean footClear = isAirClear(sw, footPos.up()) && isAirClear(sw, footPos.offset(out)) && isAirClear(sw, footPos.offset(out).up());
            if (!headClear && !footClear) continue;

            double bx, bz;
            BlockPos exitBlock;
            if (preferFootHalf && footClear) {
                // Sitting beside a sleeping player on a single bed -> sit near the foot half so we never clip their head/camera!
                bx = footPos.getX() + 0.5 + out.getOffsetX() * 0.36;
                bz = footPos.getZ() + 0.5 + out.getOffsetZ() * 0.36;
                exitBlock = footPos.offset(out);
            } else if (headClear && footClear) {
                bx = (headPos.getX() + footPos.getX()) * 0.5 + 0.5 + out.getOffsetX() * 0.36;
                bz = (headPos.getZ() + footPos.getZ()) * 0.5 + 0.5 + out.getOffsetZ() * 0.36;
                exitBlock = footPos.offset(out);
            } else if (footClear) {
                bx = footPos.getX() + 0.5 + out.getOffsetX() * 0.36;
                bz = footPos.getZ() + 0.5 + out.getOffsetZ() * 0.36;
                exitBlock = footPos.offset(out);
            } else {
                bx = headPos.getX() + 0.5 + out.getOffsetX() * 0.36;
                bz = headPos.getZ() + 0.5 + out.getOffsetZ() * 0.36;
                exitBlock = headPos.offset(out);
            }
            Vec3d seatPos = new Vec3d(bx, headPos.getY() + 0.5625, bz);
            Vec3d exitSpot = new Vec3d(exitBlock.getX() + 0.5, exitBlock.getY(), exitBlock.getZ() + 0.5);
            candidates.add(new BedEdgeSeat(seatPos, out.getPositiveHorizontalDegrees(), exitSpot, sideSign));
        }

        // Fallback for alcove beds walled on both long sides: sit on the foot edge facing outward!
        if (candidates.isEmpty()) {
            Direction footOut = bedFacing.getOpposite();
            BlockPos outBlock = footPos.offset(footOut);
            if (isAirClear(sw, footPos.up()) && isAirClear(sw, outBlock) && isAirClear(sw, outBlock.up())) {
                Vec3d seatPos = new Vec3d(
                    footPos.getX() + 0.5 + footOut.getOffsetX() * 0.36,
                    footPos.getY() + 0.5625,
                    footPos.getZ() + 0.5 + footOut.getOffsetZ() * 0.36
                );
                Vec3d exitSpot = new Vec3d(outBlock.getX() + 0.5, outBlock.getY(), outBlock.getZ() + 0.5);
                candidates.add(new BedEdgeSeat(seatPos, footOut.getPositiveHorizontalDegrees(), exitSpot, 1));
            }
        }

        if (candidates.isEmpty()) return null;
        if (candidates.size() == 1 || owner == null) return candidates.get(0);
        // Prefer the open bed edge closest to the owner so she sits facing you!
        BedEdgeSeat best = candidates.get(0);
        double bestDist = best.exitSpot().squaredDistanceTo(owner.getEntityPos());
        for (int i = 1; i < candidates.size(); i++) {
            double d = candidates.get(i).exitSpot().squaredDistanceTo(owner.getEntityPos());
            if (d < bestDist) { bestDist = d; best = candidates.get(i); }
        }
        return best;
    }

    private static boolean isAirClear(ServerWorld sw, BlockPos p) {
        return sw.getBlockState(p).getCollisionShape(sw, p).isEmpty();
    }

    private static Vec3d findBestBedsideSpot(ServerWorld sw, BlockPos bedPos, ServerPlayerEntity owner) {
        BlockPos headPos = resolveBedHead(sw, bedPos);
        if (headPos == null) headPos = bedPos;
        BlockState st = sw.getBlockState(headPos);
        Direction bedFacing = (st.isIn(BlockTags.BEDS) && st.contains(BedBlock.FACING)) ? st.get(BedBlock.FACING) : Direction.NORTH;
        BlockPos footPos = headPos.offset(bedFacing.getOpposite());
        Direction cw = bedFacing.rotateYClockwise();
        Direction ccw = bedFacing.rotateYCounterclockwise();
        BlockPos[] checks = {
            headPos.offset(cw), headPos.offset(ccw),
            footPos.offset(cw), footPos.offset(ccw),
            footPos.offset(bedFacing.getOpposite()),
            headPos.offset(bedFacing)
        };
        for (BlockPos cand : checks) {
            if (isAirClear(sw, cand) && isAirClear(sw, cand.up())) {
                return new Vec3d(cand.getX() + 0.5, cand.getY(), cand.getZ() + 0.5);
            }
        }
        return owner != null ? owner.getEntityPos().add(0.8, 0.0, 0.0) : Vec3d.ofBottomCenter(headPos.up());
    }

    private record CuddlePlacement(Vec3d pos, float yaw, int sideSign, boolean lyingOnAdjBed, boolean bedEdgeSit, Vec3d exitSpot) {}

    private static CuddlePlacement findBestCuddlePlacement(ServerWorld sw, BlockPos bedPos, ServerPlayerEntity owner) {
        BlockPos headPos = resolveBedHead(sw, bedPos);
        if (headPos == null) headPos = bedPos;
        BlockState st = sw.getBlockState(headPos);
        Direction bedFacing = (st.isIn(BlockTags.BEDS) && st.contains(BedBlock.FACING)) ? st.get(BedBlock.FACING) : Direction.NORTH;
        float parallelYaw = bedFacing.getOpposite().getPositiveHorizontalDegrees();
        Direction cw = bedFacing.rotateYClockwise();
        Direction ccw = bedFacing.rotateYCounterclockwise();

        // 1. Double Bed (real adjacent unoccupied bed next to player): lie cleanly centered on the adjacent mattress!
        Direction[] sides = { cw, ccw };
        int[] signs = { -1, 1 };
        for (int i = 0; i < sides.length; i++) {
            BlockPos adj = headPos.offset(sides[i]);
            BlockState adjSt = sw.getBlockState(adj);
            if (adjSt.isIn(BlockTags.BEDS) && (!adjSt.contains(BedBlock.OCCUPIED) || !adjSt.get(BedBlock.OCCUPIED))) {
                BlockPos adjHead = resolveBedHead(sw, adj);
                if (adjHead != null && isAirClear(sw, adjHead.up())) {
                    Vec3d liePos = new Vec3d(adjHead.getX() + 0.5, adjHead.getY() + 0.5625, adjHead.getZ() + 0.5);
                    Vec3d exit = findBestBedsideSpot(sw, adjHead, owner);
                    return new CuddlePlacement(liePos, parallelYaw, signs[i], true, false, exit);
                }
            }
        }

        // 2. Single Bed: NEVER levitate horizontally in empty air! Sit tenderly on the open bed edge beside the player!
        BedEdgeSeat edgeSeat = findBestBedEdgeSeat(sw, headPos, owner, true);
        if (edgeSeat != null) {
            return new CuddlePlacement(edgeSeat.seatPos(), edgeSeat.facingYaw(), edgeSeat.sideSign(), false, true, edgeSeat.exitSpot());
        }

        // 3. Enclosed single bed fallback: stand peacefully right beside the pillow keeping watch!
        Vec3d bedside = findBestBedsideSpot(sw, headPos, owner);
        return new CuddlePlacement(bedside, parallelYaw, 1, false, false, bedside);
    }

    /** Smoothly turns ONLY Elara's head toward {@code target} within ±maxDeltaDeg of {@code bodyYaw} (ZERO body-twist twitch!). */
    private static void lookHeadClamped(ElaraEntity elara, float bodyYaw, Vec3d target, float maxDeltaDeg, float lerpFactor) {
        double dx = target.x - elara.getX();
        double dz = target.z - elara.getZ();
        double horiz = Math.hypot(dx, dz);
        if (horiz < 1e-4) return;
        float rawYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float clampedDelta = MathHelper.clamp(MathHelper.wrapDegrees(rawYaw - bodyYaw), -maxDeltaDeg, maxDeltaDeg);
        float goalHeadYaw = bodyYaw + clampedDelta;
        double eyeY = elara.getY() + (elara.getIdlePosture() == ElaraEntity.POSTURE_BED_EDGE_SIT ? 1.04 : elara.getStandingEyeHeight());
        float goalPitch = MathHelper.clamp((float) -Math.toDegrees(Math.atan2(target.y - eyeY, horiz)), -24.0f, 28.0f);
        float curHead = elara.getHeadYaw();
        elara.setHeadYaw(curHead + MathHelper.wrapDegrees(goalHeadYaw - curHead) * lerpFactor);
        elara.setPitch(MathHelper.lerp(lerpFactor, elara.getPitch(), goalPitch));
    }

    private static void facePoint(ElaraEntity elara, Vec3d target) {
        double dx = target.x - elara.getX();
        double dz = target.z - elara.getZ();
        double horiz = Math.hypot(dx, dz);
        if (horiz < 1e-4) return;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = MathHelper.clamp((float) -Math.toDegrees(Math.atan2(target.y - elara.getEyeY(), horiz)), -45.0f, 45.0f);
        elara.setYaw(yaw);
        elara.setBodyYaw(yaw);
        elara.setHeadYaw(yaw);
        elara.setPitch(pitch);
    }
}
