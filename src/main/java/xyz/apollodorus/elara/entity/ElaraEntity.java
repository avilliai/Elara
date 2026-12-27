package xyz.apollodorus.elara.entity;

import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BedPart;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.control.BodyControl;
import net.minecraft.entity.ai.goal.LookAroundGoal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.ai.pathing.EntityNavigation;
import net.minecraft.entity.ai.pathing.LandPathNodeMaker;
import net.minecraft.entity.ai.pathing.MobNavigation;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Properties;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.ai.MoodManager;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.bridge.EridanusBridge;
import xyz.apollodorus.elara.combat.AbilityManager;
import xyz.apollodorus.elara.combat.ElaraCombatEngine;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.goal.*;
import xyz.apollodorus.elara.entity.work.ItemAppraiser;
import xyz.apollodorus.elara.entity.work.WorkUtil;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.modpack.ModpackIntrospector;
import xyz.apollodorus.elara.screen.ModScreens;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Elara — standalone AI Minecraft Companion companion entity.
 * Supports customizable persona &amp; skins, dual-form original Starlight combat,
 * choreographed skeletal animations, autonomous play-together skills, and Eridanus QQ bridge hooks.
 */
public class ElaraEntity extends PathAwareEntity {

    public static final Set<ElaraEntity> ACTIVE = ConcurrentHashMap.newKeySet();

    private static final TrackedData<Boolean> FORM_TWO =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> ANIM_ID =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> ANIM_START_AGE =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> ANIM_DURATION =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> STAR_SIGILS =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> ULT_ENERGY =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> SKILL_ENERGY =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<String> CUSTOM_DISPLAY_NAME =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.STRING);
    private static final TrackedData<String> SYNCED_SKIN_F1 =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.STRING);
    private static final TrackedData<String> SYNCED_SKIN_F2 =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.STRING);
    private static final TrackedData<Boolean> CUDDLE_SLEEPING =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> SWIMMING_DIVE =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Float> SWIM_PITCH =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Float> SWIM_SPEED =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Integer> CUDDLE_SIDE =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> LAP_SITTING =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> IDLE_POSTURE =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Float> ANCHOR_YAW =
        DataTracker.registerData(ElaraEntity.class, TrackedDataHandlerRegistry.FLOAT);

    public static final int POSTURE_NONE         = 0;
    public static final int POSTURE_BED_EDGE_SIT = 1;
    public static final int POSTURE_BENCH_SIT    = 2;
    public static final int POSTURE_CROUCH_COZY  = 3;

    public static final int ANIM_NONE       = 0;
    public static final int ANIM_F1_1A      = 1;
    public static final int ANIM_F1_2A      = 2;
    public static final int ANIM_F1_3A      = 3;
    public static final int ANIM_F1_4A      = 4;
    public static final int ANIM_F1_SKILL   = 5;
    public static final int ANIM_ULT_AWAKEN = 6;
    public static final int ANIM_F2_1A      = 7;
    public static final int ANIM_F2_2A      = 8;
    public static final int ANIM_F2_3A      = 9;
    public static final int ANIM_F2_4A      = 10;
    public static final int ANIM_F2_SKILL   = 11;
    public static final int ANIM_DODGE_DASH = 12;
    public static final int ANIM_F2_TELEPORT_CAST = 13;
    public static final int ANIM_F1_5A = 14;
    public static final int ANIM_F2_5A = 15;
    public static final int ANIM_F2_6A = 16;
    public static final int ANIM_F2_COUNTER = 17;
    public static final int ANIM_F1_COUNTER_SLAM = 18;
    public static final int ANIM_F1_ZEROG = 19;
    public static final int ANIM_F1_VORTEX = 20;
    public static final int ANIM_F2_WALTZ = 21;
    public static final int ANIM_F2_METEOR_RAIN = 22;
    // Galgame & Immersive Companion Animations
    public static final int ANIM_UNDERWATER_KISS  = 23;
    public static final int ANIM_GOODNIGHT_KISS   = 24;
    public static final int ANIM_SLEEP_CUDDLE     = 25;
    public static final int ANIM_MORNING_STRETCH  = 26;
    public static final int ANIM_OFFER_HAND       = 27;
    public static final int ANIM_HOLD_HAND_WALK   = 28;
    public static final int ANIM_HAPPY_HOP        = 29;
    public static final int ANIM_SHY_BLUSH        = 30;
    public static final int ANIM_IDLE_HEAD_TILT   = 31;
    public static final int ANIM_IDLE_FIDGET_SWAY = 32;
    public static final int ANIM_IDLE_WAVE        = 33;
    public static final int ANIM_IDLE_BOOK_READ   = 34;
    public static final int ANIM_IDLE_TIPTOE_PEEK = 35;
    public static final int ANIM_THUNDER_STARTLE  = 36;
    public static final int ANIM_GIFT_CLASP       = 37;
    public static final int ANIM_RESCUE_CATCH     = 38;
    // Mutual Eye-Contact Galgame Interaction Animations
    public static final int ANIM_GAZE_PULL_KISS   = 39;
    public static final int ANIM_GAZE_POUT_SCOLD  = 40;
    public static final int ANIM_GAZE_HUG         = 41;
    public static final int ANIM_GAZE_HEADPAT_ASK = 42;
    public static final int ANIM_HEADPAT_HAPPY    = 43;
    public static final int ANIM_GAZE_SHY_PEEK    = 44;
    public static final int ANIM_GAZE_TWIRL_POSE  = 45;
    public static final int ANIM_GAZE_DUST_BRUSH  = 46;
    // Interactive Lap Cuddle, Behind Tease & Daily Immersion Animations
    public static final int ANIM_LAP_NESTLE            = 47;
    public static final int ANIM_LAP_HEADPAT           = 48;
    public static final int ANIM_LAP_TICKLE            = 49;
    public static final int ANIM_BEHIND_POKE_STARTLE   = 50;
    public static final int ANIM_BEHIND_HUG_SHY        = 51;
    public static final int ANIM_GAZE_WHISPER          = 52;
    public static final int ANIM_RAIN_SHAKE            = 53;
    public static final int ANIM_STARGAZE_POINT        = 54;
    public static final int ANIM_FEED_CARE             = 55;
    // Cozy Home & Girlfriend Idle Living Animations (Bed-Edge Sit, Daytime Nap, Book Reading, Hearth, Window, Flower, Bench!)
    public static final int ANIM_BED_EDGE_SIT          = 56;
    public static final int ANIM_BED_EDGE_SIT_READ     = 57;
    public static final int ANIM_BED_EDGE_SIT_POKE     = 58;
    public static final int ANIM_DAY_NAP_TUCK          = 59;
    public static final int ANIM_IDLE_READ_TURN        = 60;
    public static final int ANIM_WARM_HANDS            = 61;
    public static final int ANIM_WINDOW_GAZE           = 62;
    public static final int ANIM_SMELL_FLOWER          = 63;
    public static final int ANIM_BENCH_SWING           = 64;
    // Wuthering Waves-Inspired Combat Skills & Showpiece Idles
    public static final int ANIM_INTRO_STARFALL        = 65;
    public static final int ANIM_F1_PRISM_MIRROR       = 66;
    public static final int ANIM_F1_BUTTERFLY_WALTZ    = 67;
    public static final int ANIM_F1_HEAVY_FORTE        = 68;
    public static final int ANIM_F2_DIMENSION_RIFT     = 69;
    public static final int ANIM_F2_STAR_DOMAIN        = 70;
    public static final int ANIM_F2_PLUNGE_BREAKER     = 71;
    public static final int ANIM_IDLE_BUTTERFLY_PERCH  = 72;
    public static final int ANIM_IDLE_ASTROLABE_WEAVE  = 73;
    public static final int ANIM_IDLE_PIANO_AIR        = 74;
    public static final int ANIM_IDLE_PRISM_PLAY       = 75;
    public static final int ANIM_IDLE_STAR_CATCH       = 76;
    public static final int ANIM_IDLE_HAIR_BREEZE      = 77;
    public static final int ANIM_IDLE_HUM_SWAY         = 78;
    public static final int ANIM_IDLE_F2_MEDITATE      = 79;
    public static final int MAX_STAR_SIGILS = 3;

    private UUID ownerUuid;
    private boolean following;
    private boolean combatEnabled;
    private boolean gatherEnabled;
    private BlockPos homePos;
    private BlockPos garrisonPos;

    public static final int BACKPACK_SIZE = 54;
    public static final int ACCESSORY_SIZE = 6;
    private final SimpleInventory inventory = new SimpleInventory(BACKPACK_SIZE);
    private final SimpleInventory accessoryInventory = new SimpleInventory(ACCESSORY_SIZE);
    private final Map<Item, Integer> needs = new LinkedHashMap<>();
    private final Set<Item> gatherBlacklist = new HashSet<>();
    private boolean blacklistInitialized = false;
    private Vec3d lastNavProgressPos = null;
    private int cornerStuckTicks = 0;
    private final List<Task> tasks = new ArrayList<>();
    private Task activeTask;
    private BuildStructureGoal.BuildJob activeBuildJob;
    private OperateStationGoal.StationDuty stationDuty;
    private SmeltInFurnaceGoal.SmeltJob activeSmeltJob;
    private ExpeditionGoal.ExpeditionState expedition;
    private int toolUpgradeEpoch = 0;
    private String activity = "闲着";
    private int affection;
    private int energy;
    private int skillEnergy;
    private boolean inStarShield;

    private Vec3d lastOwnerPos;
    private int ownerStillTicks;
    private Vec3d ownerAnchor;
    private long ownerAnchorTick;
    private long selfBusyUntil;
    private long freeRoamUntil;

    private int regenTimer;
    private int eatCooldown;
    private int gearCooldown;
    private long lastProjectileWallTick = Long.MIN_VALUE / 2;
    private long lastOwnerRescueTick = Long.MIN_VALUE / 2;
    private int taskDispatchCd = 0;

    private final Set<BlockPos> remarkedChests = new HashSet<>();
    private final Set<BlockPos> openedChests = new HashSet<>();
    private int chestScanCd;
    private long lastChestRemarkTick = Long.MIN_VALUE / 2;

    private LivingEntity assistTarget;
    private long assistExpireTime;
    private boolean leadingChest;
    private boolean idleWorking;
    private boolean freeSwimming;
    private long rushUntilTime;
    // Smooth client-side sub-tick interpolation for 3D underwater swimming pose (zero jitter!)
    public float clientSwimPitch = 0.0f;
    public float prevClientSwimPitch = 0.0f;
    public float clientSwimSpeed = 0.0f;
    public float prevClientSwimSpeed = 0.0f;

    private BlockPos guideTarget;
    private boolean guideArrived;
    private long guideLoiterDeadline;

    public ElaraEntity(EntityType<? extends PathAwareEntity> type, World world) {
        super(type, world);
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        this.following = b.followByDefault;
        this.combatEnabled = b.combatByDefault;
        this.gatherEnabled = b.gatherByDefault;
        this.affection = b.affectionDefault;
        this.setCanPickUpLoot(false);
        this.setPathfindingPenalty(net.minecraft.entity.ai.pathing.PathNodeType.DANGER_FIRE, 16.0f);
        this.setPathfindingPenalty(net.minecraft.entity.ai.pathing.PathNodeType.DAMAGE_FIRE, -1.0f);
        this.setPathfindingPenalty(net.minecraft.entity.ai.pathing.PathNodeType.LAVA, -1.0f);
        seedDefaultGatherBlacklist();
    }

    public void seedDefaultGatherBlacklist() {
        List<String> defaults = ConfigManager.get().behavior.defaultGatherBlacklist;
        if (defaults != null) {
            for (String raw : defaults) {
                if (raw == null || raw.isBlank()) continue;
                Identifier id = raw.contains(":") ? Identifier.tryParse(raw.trim()) : Identifier.ofVanilla(raw.trim());
                if (id != null && Registries.ITEM.containsId(id)) {
                    Item it = Registries.ITEM.get(id);
                    if (it != Items.AIR) gatherBlacklist.add(it);
                }
            }
        }
        this.blacklistInitialized = true;
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return PathAwareEntity.createMobAttributes()
            .add(EntityAttributes.MAX_HEALTH, 24.0)
            .add(EntityAttributes.MOVEMENT_SPEED, 0.25)
            .add(EntityAttributes.FOLLOW_RANGE, 48.0)
            .add(EntityAttributes.ATTACK_DAMAGE, 5.0)
            .add(EntityAttributes.ATTACK_SPEED, 4.0)
            .add(EntityAttributes.ARMOR, 0.0)
            .add(EntityAttributes.ARMOR_TOUGHNESS, 0.0)
            .add(EntityAttributes.KNOCKBACK_RESISTANCE, 0.0)
            .add(EntityAttributes.LUCK, 0.0)
            .add(EntityAttributes.SAFE_FALL_DISTANCE, 4.0)
            .add(EntityAttributes.JUMP_STRENGTH, 0.42)
            .add(EntityAttributes.STEP_HEIGHT, 1.05);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(FORM_TWO, false);
        builder.add(ANIM_ID, ANIM_NONE);
        builder.add(ANIM_START_AGE, 0);
        builder.add(ANIM_DURATION, 0);
        builder.add(STAR_SIGILS, 0);
        builder.add(ULT_ENERGY, 0);
        builder.add(SKILL_ENERGY, 0);
        builder.add(CUSTOM_DISPLAY_NAME, "");
        builder.add(SYNCED_SKIN_F1, "");
        builder.add(SYNCED_SKIN_F2, "");
        builder.add(CUDDLE_SLEEPING, false);
        builder.add(SWIMMING_DIVE, false);
        builder.add(SWIM_PITCH, 0.0f);
        builder.add(SWIM_SPEED, 0.0f);
        builder.add(CUDDLE_SIDE, 1);
        builder.add(LAP_SITTING, false);
        builder.add(IDLE_POSTURE, POSTURE_NONE);
        builder.add(ANCHOR_YAW, 0.0f);
    }

    @Override
    protected void initGoals() {
        // Smart swim: yields completely to our smooth 3D free-swimming engine & intimate scenes (never fights buoyancy!)
        this.goalSelector.add(0, new SwimGoal(this) {
            @Override
            public boolean canStart() {
                if (isFormTwo() || isFreeSwimming() || CompanionImmersionManager.isImmersionBusy(ElaraEntity.this)) return false;
                if (isTouchingWater() && !getEntityWorld().getFluidState(getBlockPos().up()).isEmpty()) return false;
                PlayerEntity o = getOwner();
                if (o != null && o.isTouchingWater() && squaredDistanceTo(o) <= 36.0 * 36.0) return false;
                return super.canStart();
            }
        });
        this.goalSelector.add(1, new RushToOwnerGoal(this));
        this.goalSelector.add(2, new StarShieldGoal(this));
        this.goalSelector.add(2, new ElaraAttackGoal(this));
        this.goalSelector.add(3, new GuideToBeaconGoal(this));
        this.goalSelector.add(3, new BuildStructureGoal(this));
        this.goalSelector.add(3, new OperateStationGoal(this));
        this.goalSelector.add(3, new SmeltInFurnaceGoal(this));
        this.goalSelector.add(4, new ExpeditionGoal(this));
        this.goalSelector.add(4, new GarrisonGoal(this));
        this.goalSelector.add(4, new FollowOwnerGoal(this));
        this.goalSelector.add(5, new PerceiveChestGoal(this));
        this.goalSelector.add(6, new WorkGoal(this));
        this.goalSelector.add(7, new AutoStorageGoal(this));
        this.goalSelector.add(7, new PickupItemsGoal(this));
        this.goalSelector.add(7, new AutoLightGoal(this));
        this.goalSelector.add(8, new SleepAtHomeGoal(this));
        this.goalSelector.add(8, new FishingGoal(this));
        this.goalSelector.add(8, new TendFarmGoal(this));
        this.goalSelector.add(9, new WanderNearOwnerGoal(this));
        this.goalSelector.add(10, new LookAtEntityGoal(this, PlayerEntity.class, 8.0f) {
            @Override
            public boolean canStart() {
                return !CompanionImmersionManager.isImmersionBusy(ElaraEntity.this) && super.canStart();
            }
            @Override
            public boolean shouldContinue() {
                return !CompanionImmersionManager.isImmersionBusy(ElaraEntity.this) && super.shouldContinue();
            }
        });
        this.goalSelector.add(11, new LookAroundGoal(this) {
            @Override
            public boolean canStart() {
                return !CompanionImmersionManager.isImmersionBusy(ElaraEntity.this) && super.canStart();
            }
            @Override
            public boolean shouldContinue() {
                return !CompanionImmersionManager.isImmersionBusy(ElaraEntity.this) && super.shouldContinue();
            }
        });
        this.goalSelector.add(12, new QuietIdleGoal(this));

        this.targetSelector.add(1, new ProtectOwnerGoal(this));
    }

    @Override
    protected EntityNavigation createNavigation(World world) {
        MobNavigation nav = new MobNavigation(this, world);
        nav.setCanOpenDoors(true);
        if (nav.getNodeMaker() instanceof LandPathNodeMaker maker) {
            maker.setCanEnterOpenDoors(true);
        }
        return nav;
    }

    @Override
    public void tick() {
        if (isAnchoredPose()) {
            float ay = getAnchorYaw();
            this.setYaw(ay);
            this.setBodyYaw(ay);
            this.lastBodyYaw = ay;
        }
        super.tick();
        this.tickHandSwing();
        if (!(this.getEntityWorld() instanceof ServerWorld sw)) {
            // Silky client-side sub-tick easing for underwater dive pitch & speed!
            this.prevClientSwimPitch = this.clientSwimPitch;
            this.prevClientSwimSpeed = this.clientSwimSpeed;
            this.clientSwimPitch += (getSwimPitch() - this.clientSwimPitch) * 0.25f;
            this.clientSwimSpeed += (getSwimSpeed() - this.clientSwimSpeed) * 0.22f;
            if (isAnchoredPose()) {
                float ay = getAnchorYaw();
                this.setYaw(ay);
                this.setBodyYaw(ay);
                this.lastBodyYaw = ay;
                this.setVelocity(Vec3d.ZERO);
            }
            return;
        }
        ACTIVE.add(this);

        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        enforceAttribute(EntityAttributes.ATTACK_DAMAGE, b.attackDamage);
        enforceAttribute(EntityAttributes.MOVEMENT_SPEED, b.baseSpeed);

        PlayerEntity owner = getOwner();
        if (owner != null) {
            Vec3d p = owner.getEntityPos();
            if (lastOwnerPos != null && p.squaredDistanceTo(lastOwnerPos) < 0.02) {
                if (ownerStillTicks < 6000) ownerStillTicks++;
            } else {
                ownerStillTicks = 0;
            }
            lastOwnerPos = p;

            double roam = b.idleRoamRadius;
            if (ownerAnchor == null || p.squaredDistanceTo(ownerAnchor) > roam * roam) {
                ownerAnchor = p;
                ownerAnchorTick = sw.getTime();
            }
        } else {
            ownerAnchor = null;
        }

        if (--gearCooldown <= 0) {
            gearCooldown = 40;
            gearUp();
            ModpackIntrospector.tickAccessoryBuffs(this);
            if (!isFormTwo() && !isSelfBusy() && getTask() == null && !isIdleWorking()
                    && activeBuildJob == null && stationDuty == null && activeSmeltJob == null) {
                equipBestCombatWeapon();
            }
        }
        ExpeditionGoal.tickCombatAndRadar(sw, this);
        tickTacticalReflexes(sw);
        xyz.apollodorus.elara.combat.MomModeSupport.tick(sw, this);
        CompanionImmersionManager.tick(sw, this);
        tickUnderwaterDiving(sw);
        ArcaneGrimoireEntity.syncFleetFor(sw, this);
        tickTaskQueueCoordinator(sw);
        tickCornerUnstick(sw);
        tickFallClutch(sw);
        survival(sw, b);
        tickChestPerception(sw, b);
        if (isFormTwo() && !AbilityManager.hasDomain(this)) {
            setFormTwo(false);
            setNoGravity(false);
        }
        tickDomainDeploy(sw, b);
        if (combatEnabled && getTarget() != null && sw.getTime() % 20 == 0) {
            gainSkillEnergy(2);
        }
        tickFloat();
        tickStarlightAura(sw);
        tickStarSigilOrbs(sw);
        tickAnimationExpiry();
    }

    private void tickAnimationExpiry() {
        int id = getAnimId();
        if (id != ANIM_NONE && this.age - getAnimStartAge() >= getAnimDuration()) {
            this.getDataTracker().set(ANIM_ID, ANIM_NONE);
            this.getDataTracker().set(ANIM_DURATION, 0);
        }
    }

    public void playAnim(int animId, int durationTicks) {
        this.getDataTracker().set(ANIM_ID, animId);
        this.getDataTracker().set(ANIM_START_AGE, this.age);
        this.getDataTracker().set(ANIM_DURATION, Math.max(4, durationTicks));
    }

    public void clearAnim() {
        this.getDataTracker().set(ANIM_ID, ANIM_NONE);
        this.getDataTracker().set(ANIM_DURATION, 0);
    }

    public int getAnimId()       { return this.getDataTracker().get(ANIM_ID); }
    public int getAnimStartAge() { return this.getDataTracker().get(ANIM_START_AGE); }
    public int getAnimDuration() { return this.getDataTracker().get(ANIM_DURATION); }

    public int getStarSigils() { return this.getDataTracker().get(STAR_SIGILS); }
    public void setStarSigils(int v) {
        this.getDataTracker().set(STAR_SIGILS, MathHelper.clamp(v, 0, MAX_STAR_SIGILS));
    }
    public void addStarSigil(int delta) {
        setStarSigils(getStarSigils() + delta);
    }
    public int consumeAllStarSigils() {
        int held = getStarSigils();
        if (held > 0) this.getDataTracker().set(STAR_SIGILS, 0);
        return held;
    }

    /** Gentle ice-blue & gold celestial aura while in Form 2 (星穹觉醒). */
    private void tickStarlightAura(ServerWorld sw) {
        if (!isFormTwo() || sw.getTime() % 3 != 0) return;
        double cx = getX(), cz = getZ(), baseY = getY() + getHeight() * 0.48;
        double spin = (sw.getTime() % 50) / 50.0 * Math.PI * 2;
        DustParticleEffect ice  = new DustParticleEffect(0x82D4FF, 0.9f);
        DustParticleEffect gold = new DustParticleEffect(0xFFE082, 0.85f);
        for (int i = 0; i < 4; i++) {
            double a = spin + (Math.PI * 2 / 4) * i;
            double px = cx + Math.cos(a) * 0.65;
            double pz = cz + Math.sin(a) * 0.65;
            double py = baseY + Math.sin(a * 1.5 + spin * 2) * (getHeight() * 0.32);
            sw.spawnParticles((i & 1) == 0 ? ice : gold, px, py, pz, 1, 0, 0, 0, 0);
        }
        if (sw.getTime() % 6 == 0) {
            sw.spawnParticles(ParticleTypes.END_ROD, cx, baseY + 0.1, cz, 1, 0.35, 0.35, 0.35, 0.01);
        }
    }

    /** Orbiting golden starlight embers representing held 星辉印记 (Star Sigils). */
    private void tickStarSigilOrbs(ServerWorld sw) {
        int sigils = getStarSigils();
        if (sigils <= 0 || sw.getTime() % 4 != 0) return;
        double base = (sw.getTime() * 0.085) % (Math.PI * 2);
        double cy = getY() + getHeight() * 0.72;
        DustParticleEffect gold = new DustParticleEffect(0xFFE082, 0.85f);
        DustParticleEffect cyan = new DustParticleEffect(0x8CE2FF, 0.65f);
        for (int i = 0; i < sigils; i++) {
            double a = base + (Math.PI * 2 / sigils) * i;
            double ox = getX() + Math.cos(a) * 0.72;
            double oz = getZ() + Math.sin(a) * 0.72;
            double oy = cy + Math.sin(a * 2.0) * 0.14;
            sw.spawnParticles(gold, ox, oy, oz, 1, 0, 0, 0, 0);
            if (sw.getTime() % 8 == 0) sw.spawnParticles(cyan, ox, oy, oz, 1, 0.02, 0.02, 0.02, 0);
        }
    }

    private static final double FLOAT_HOVER = 2.6;

    /**
     * Form 2 Levitation Physics (Cave-Ceiling Safe &amp; Fluid-Surface Aware!):
     * <ul>
     *   <li>Treats water/lava surfaces as support so she hovers ABOVE lakes/oceans instead of sinking to the seabed!</li>
     *   <li>Scans upward for cave ceilings and strictly clamps {@code hoverY} below {@code ceilingBottom - height - 0.25}
     *       so she NEVER pushes her head into blocks in narrow 2–4 block tunnels!</li>
     * </ul>
     */
    private void tickFloat() {
        if (!isFormTwo() || inStarShield) return;
        World w = getEntityWorld();
        BlockPos base = BlockPos.ofFloored(getX(), Math.ceil(getY()), getZ());

        // 1. If currently submerged in fluid, rise up to the fluid surface first!
        double surfaceTop = Double.NaN;
        if (!w.getFluidState(getBlockPos()).isEmpty()) {
            for (int up = 0; up <= 24; up++) {
                BlockPos p = getBlockPos().up(up);
                if (w.getFluidState(p).isEmpty()) {
                    surfaceTop = p.getY();
                    break;
                }
            }
        }
        // 2. Otherwise scan downward for the highest solid block OR fluid surface!
        if (Double.isNaN(surfaceTop)) {
            for (int dy = 0; dy <= 24; dy++) {
                BlockPos p = base.down(dy);
                if (!w.getFluidState(p).isEmpty()) {
                    surfaceTop = p.getY() + 1.0;
                    break;
                }
                if (w.getBlockState(p).isSolidBlock(w, p)) {
                    surfaceTop = p.getY() + 1.0;
                    break;
                }
            }
        }

        double cur = getY();
        double desiredHoverY = Double.isNaN(surfaceTop) ? cur : surfaceTop + FLOAT_HOVER;

        // 3. Scan upward for any ceiling block and clamp hoverY so her 1.8m hitbox NEVER clips into ceilings!
        int scanStartY = (int) Math.floor(Double.isNaN(surfaceTop) ? cur : Math.max(cur, surfaceTop));
        double ceilingBottom = Double.POSITIVE_INFINITY;
        for (int y = scanStartY; y <= scanStartY + 7; y++) {
            BlockPos cp = BlockPos.ofFloored(getX(), y, getZ());
            BlockState st = w.getBlockState(cp);
            if (!st.isAir() && !st.getCollisionShape(w, cp).isEmpty()) {
                ceilingBottom = y;
                break;
            }
        }
        double maxSafeY = ceilingBottom - this.getHeight() - 0.22;
        if (!Double.isNaN(surfaceTop)) {
            maxSafeY = Math.max(surfaceTop, maxSafeY);
        }
        double hoverY = Math.min(desiredHoverY, maxSafeY);

        // Anti-suffocation escape if pushed into a block
        if (this.isInsideWall() && !Double.isNaN(surfaceTop)) {
            this.setPosition(getX(), surfaceTop, getZ());
            this.setVelocity(getVelocity().x, 0.0, getVelocity().z);
            this.fallDistance = 0.0f;
            return;
        }

        Vec3d v = getVelocity();
        double vy;
        if (!Double.isNaN(surfaceTop) && maxSafeY <= surfaceTop + 0.35) {
            // Tight 2-block tunnel: stay cleanly at floor level with zero upward push!
            vy = cur > surfaceTop + 0.08 ? -0.08 : 0.0;
        } else if (cur < hoverY - 0.08) {
            vy = Math.min(0.16, (hoverY - cur) * 0.28 + 0.04);
        } else if (cur > hoverY + 0.35) {
            vy = -0.09;
        } else {
            vy = Math.sin(w.getTime() * 0.14) * 0.010;
        }
        setVelocity(v.x, vy, v.z);
        this.fallDistance = 0.0f;
    }

    /**
     * Active Narrow-Corner Anti-Snag Steering (Piglin Bastions, Tight Corridors &amp; Wall Ledges):
     * Detects when {@link MobNavigation} cuts a tight 90-degree corner and snags on a block edge
     * ({@code horizontalCollision} or near-zero horizontal progress), centering Elara onto the walkable
     * {@link net.minecraft.entity.ai.pathing.PathNode} channel and sliding cleanly past the corner!
     */
    private void tickCornerUnstick(ServerWorld sw) {
        if (isFormTwo() || hasVehicle() || isSleeping()) {
            cornerStuckTicks = 0;
            lastNavProgressPos = null;
            return;
        }
        var nav = this.getNavigation();
        var path = nav.getCurrentPath();
        if (nav.isIdle() || path == null || path.isFinished()) {
            cornerStuckTicks = 0;
            lastNavProgressPos = null;
            return;
        }

        Vec3d cur = getEntityPos();
        double movedSq = lastNavProgressPos == null ? 1.0 : cur.subtract(lastNavProgressPos).horizontalLengthSquared();
        lastNavProgressPos = cur;

        if (!this.horizontalCollision && movedSq > 0.0004) {
            cornerStuckTicks = Math.max(0, cornerStuckTicks - 1);
            return;
        }
        cornerStuckTicks++;

        int idx = path.getCurrentNodeIndex();
        if (idx >= path.getLength()) return;
        var node = path.getNode(idx);
        double nx = node.x + 0.5;
        double nz = node.z + 0.5;
        double dx = nx - cur.x;
        double dz = nz - cur.z;
        double distHoriz = Math.sqrt(dx * dx + dz * dz);

        // Advance node if already standing on its center so tight L-corners don't stall node progression
        if (distHoriz < 0.42 && idx + 1 < path.getLength()) {
            path.setCurrentNodeIndex(idx + 1);
            node = path.getNode(idx + 1);
            nx = node.x + 0.5;
            nz = node.z + 0.5;
            dx = nx - cur.x;
            dz = nz - cur.z;
            distHoriz = Math.sqrt(dx * dx + dz * dz);
        }

        if (cornerStuckTicks >= 4 && distHoriz > 0.05) {
            // Try nudging perpendicular to the obstructed axis toward the open 1-block corridor center!
            double step = 0.14;
            double sx = (dx / distHoriz) * step;
            double sz = (dz / distHoriz) * step;
            Vec3d v = getVelocity();
            if (sw.isSpaceEmpty(this, getBoundingBox().offset(sx, 0.02, 0))) {
                setVelocity(sx * 1.4, v.y, v.z);
                this.velocityDirty = true;
            } else if (sw.isSpaceEmpty(this, getBoundingBox().offset(0, 0.02, sz))) {
                setVelocity(v.x, v.y, sz * 1.4);
                this.velocityDirty = true;
            } else {
                // Probe lateral ±0.28 offsets around protruding Bastion blackstone corners
                double px = -dz / distHoriz * 0.24;
                double pz = dx / distHoriz * 0.24;
                if (sw.isSpaceEmpty(this, getBoundingBox().offset(px, 0.02, pz))) {
                    setPosition(cur.x + px * 0.5, cur.y, cur.z + pz * 0.5);
                } else if (sw.isSpaceEmpty(this, getBoundingBox().offset(-px, 0.02, -pz))) {
                    setPosition(cur.x - px * 0.5, cur.y, cur.z - pz * 0.5);
                }
            }
        }

        // If wedged on a sharp L-turn for >= 24 ticks and the node center is walkable & collision-free, step cleanly onto it
        if (cornerStuckTicks >= 24 && distHoriz <= 2.4 && Math.abs(node.y - cur.y) <= 1.25) {
            Vec3d snap = new Vec3d(nx, node.y + 0.02, nz);
            if (sw.isSpaceEmpty(this, getDimensions(getPose()).getBoxAt(snap))) {
                setPosition(snap.x, snap.y, snap.z);
                cornerStuckTicks = 0;
            }
        }
    }

    /**
     * Universal Mid-Air Fall-Clutch Reflex (Nether Cliffs &amp; Ravines):
     * Whenever Elara falls &gt;= 2.6 blocks in Form 1, she automatically places a transient stepping block
     * directly beneath her feet to arrest her fall with zero fall damage, allowing safe segmented descent!
     */
    private void tickFallClutch(ServerWorld sw) {
        if (isFormTwo() || isOnGround() || isTouchingWater() || isFreeSwimming() || hasVehicle()) return;
        if (this.fallDistance < 2.6f || getVelocity().y > -0.12) return;

        BlockPos padPos = BlockPos.ofFloored(getX(), getY() - 0.85, getZ());
        if (!sw.getFluidState(padPos).isEmpty() || !sw.getFluidState(padPos.down()).isEmpty()) return;
        BlockState padState = sw.getBlockState(padPos);
        if (padState.isAir() || padState.isReplaceable()) {
            AbilityManager.blocks().place(sw, padPos, sw.getTime() + 600L, null);
            this.swingHand(Hand.MAIN_HAND);
            this.setPosition(getX(), padPos.getY() + 1.02, getZ());
            Vec3d v = getVelocity();
            this.setVelocity(v.x * 0.35, 0.0, v.z * 0.35);
            this.velocityDirty = true;
            this.fallDistance = 0.0f;
            // Hand-in-Hand Fall-Clutch Protection: also catch the player smoothly on a twin Starlight pad!
            if (CompanionImmersionManager.isHoldingHands(this)
                    && getOwner() instanceof ServerPlayerEntity owner && owner.isAlive()) {
                BlockPos oPad = BlockPos.ofFloored(owner.getX(), padPos.getY(), owner.getZ());
                if (!oPad.equals(padPos) && sw.getFluidState(oPad).isEmpty()
                        && (sw.getBlockState(oPad).isAir() || sw.getBlockState(oPad).isReplaceable())) {
                    AbilityManager.blocks().place(sw, oPad, sw.getTime() + 600L, null);
                }
                if (owner.getY() < padPos.getY() + 1.5) {
                    owner.requestTeleport(owner.getX(), padPos.getY() + 1.02, owner.getZ());
                    owner.fallDistance = 0.0f;
                }
            }
        }
    }

    private void tickDomainDeploy(ServerWorld sw, ElaraConfig.Behavior b) {
        if (!combatEnabled || !b.domainAutoDeploy) return;
        if (energy < b.domainEnergyCost || AbilityManager.hasDomain(this)) return;
        if (!shouldAutoDeploy(sw, b)) return;
        if (AbilityManager.deployDomain(this)) {
            setEnergy(0);
            announceDomainEnter();
        }
    }

    private boolean shouldAutoDeploy(ServerWorld sw, ElaraConfig.Behavior b) {
        List<Entity> hostiles = sw.getOtherEntities(this, getBoundingBox().expand(12.0),
            e -> e instanceof HostileEntity && e.isAlive());
        if (hostiles.isEmpty()) return false;
        if (hostiles.size() >= b.domainMinHostiles) return true;
        for (Entity e : hostiles) {
            if (e instanceof LivingEntity le && (le.getMaxHealth() > b.domainStrongHostileHealth || isBossThreat(le))) {
                return true;
            }
        }
        PlayerEntity owner = getOwner();
        if (owner != null && owner.getHealth() <= 8.0f) return true;
        return getHealth() <= getMaxHealth() * 0.4f;
    }

    /** Detects vanilla &amp; modded Bosses / Elites so Elara responds with full Form 2 seriousness. */
    public static boolean isBossThreat(LivingEntity le) {
        if (le == null) return false;
        if (le.getMaxHealth() >= 80.0f) return true;
        Identifier eid = Registries.ENTITY_TYPE.getId(le.getType());
        String s = eid.toString().toLowerCase(Locale.ROOT);
        return s.contains("boss") || s.contains("dragon") || s.contains("wither")
            || s.contains("warden") || s.contains("elder_guardian") || s.contains("ignis")
            || s.contains("harbinger") || s.contains("leviathan") || s.contains("monstrosity");
    }

    @Override
    public boolean canBreatheInWater() {
        return true;
    }

    public boolean isCuddleSleeping() { return this.getDataTracker().get(CUDDLE_SLEEPING); }
    public void setCuddleSleeping(boolean v) { this.getDataTracker().set(CUDDLE_SLEEPING, v); }
    public boolean isSwimmingDive() { return this.getDataTracker().get(SWIMMING_DIVE); }
    public void setSwimmingDive(boolean v) { this.getDataTracker().set(SWIMMING_DIVE, v); }
    public float getSwimPitch() { return this.getDataTracker().get(SWIM_PITCH); }
    public void setSwimPitch(float v) { this.getDataTracker().set(SWIM_PITCH, v); }
    public float getSwimSpeed() { return this.getDataTracker().get(SWIM_SPEED); }
    public void setSwimSpeed(float v) { this.getDataTracker().set(SWIM_SPEED, v); }
    public boolean isFreeSwimming() { return freeSwimming; }
    public int getCuddleSide() { return this.getDataTracker().get(CUDDLE_SIDE); }
    public void setCuddleSide(int side) { this.getDataTracker().set(CUDDLE_SIDE, side >= 0 ? 1 : -1); }
    public boolean isLapSitting() { return this.getDataTracker().get(LAP_SITTING); }
    public void setLapSitting(boolean v) { this.getDataTracker().set(LAP_SITTING, v); }
    public int getIdlePosture() { return this.getDataTracker().get(IDLE_POSTURE); }
    public void setIdlePosture(int p) { this.getDataTracker().set(IDLE_POSTURE, p); }
    public float getAnchorYaw() { return this.getDataTracker().get(ANCHOR_YAW); }
    public void setAnchorYaw(float yaw) { this.getDataTracker().set(ANCHOR_YAW, yaw); }

    /**
     * True while Elara is cleanly anchored on a verified bed edge, bench, or mattress sleeping spot.
     * Suppresses entity cramming pushes, gravity/collision drift, and BodyControl yaw-twisting so she NEVER jitters or clips!
     */
    public boolean isAnchoredPose() {
        return isCuddleSleeping()
            || getIdlePosture() == POSTURE_BED_EDGE_SIT
            || getIdlePosture() == POSTURE_BENCH_SIT;
    }

    @Override
    public boolean isPushable() {
        return !isAnchoredPose() && !isSleeping() && super.isPushable();
    }

    @Override
    protected void pushAway(Entity entity) {
        if (isAnchoredPose() || isSleeping()) return;
        super.pushAway(entity);
    }

    @Override
    protected void tickCramming() {
        if (isAnchoredPose() || isSleeping()) return;
        super.tickCramming();
    }

    @Override
    public void travel(Vec3d movementInput) {
        if (isAnchoredPose()) {
            this.setVelocity(Vec3d.ZERO);
            this.fallDistance = 0.0f;
            return;
        }
        super.travel(movementInput);
    }

    @Override
    protected BodyControl createBodyControl() {
        return new BodyControl(this) {
            @Override
            public void tick() {
                if (ElaraEntity.this.isAnchoredPose()) {
                    float ay = ElaraEntity.this.getAnchorYaw();
                    ElaraEntity.this.setBodyYaw(ay);
                    ElaraEntity.this.lastBodyYaw = ay;
                    return;
                }
                if (ElaraEntity.this.isSleeping()) {
                    return;
                }
                super.tick();
            }
        };
    }

    /**
     * Genuine Free 3D Underwater Swimming &amp; Diving Controller:
     * <ul>
     *   <li>Eliminates gravity sink/bobbing jitter and stops land-pathing / block-placing goals completely while swimming!</li>
     *   <li>Steers smoothly in 3D curves around solid walls/reefs/pillars with dynamic dive/climb pitch &amp; graceful figure-8 hover beside you!</li>
     *   <li>Immediately clears dive tilt during {@link CompanionImmersionManager} scenes (e.g. Underwater Kiss) so she stays upright eye-to-eye!</li>
     * </ul>
     */
    private void tickUnderwaterDiving(ServerWorld sw) {
        if (isFormTwo() || isCuddleSleeping()) {
            freeSwimming = false;
            setSwimmingDive(false);
            setSwimPitch(0.0f);
            setSwimSpeed(0.0f);
            return;
        }
        // CRITICAL: yield completely upright during intimate underwater scenes (Oxygen Kiss!)
        if (CompanionImmersionManager.isImmersionBusy(this)) {
            freeSwimming = false;
            setSwimmingDive(false);
            setSwimPitch(0.0f);
            setSwimSpeed(0.0f);
            return;
        }

        boolean inWater = isTouchingWater();
        PlayerEntity owner = getOwner();
        boolean ownerInWorld = owner != null && owner.isAlive() && owner.getEntityWorld() == sw;
        boolean ownerInWater = ownerInWorld && (owner.isTouchingWater() || owner.isSubmergedInWater());

        if (!inWater) {
            if (freeSwimming) {
                freeSwimming = false;
                setSwimmingDive(false);
                setSwimPitch(0.0f);
                setSwimSpeed(0.0f);
                setNoGravity(false);
            }
            return;
        }

        // Shallow 1-block ankle puddle when owner is on dry land -> let her walk normally across it
        boolean deepWater = isSubmergedInWater()
            || !sw.getFluidState(getBlockPos().up()).isEmpty()
            || ownerInWater;
        if (!deepWater) {
            if (freeSwimming) {
                freeSwimming = false;
                setSwimmingDive(false);
                setSwimPitch(0.0f);
                setSwimSpeed(0.0f);
                setNoGravity(false);
            }
            return;
        }

        // True Weightless 3D Free-Swimming Mode!
        freeSwimming = true;
        setNoGravity(true);
        getNavigation().stop();
        this.fallDistance = 0.0f;

        Vec3d desiredVel = Vec3d.ZERO;
        LivingEntity combatTarget = getTarget();

        if (combatTarget != null && combatTarget.isAlive()) {
            // 3D underwater combat kiting (Drowned / Guardians / Elder Guardians)
            double orbitAng = sw.getTime() * 0.055;
            Vec3d combatSpot = new Vec3d(
                combatTarget.getX() + Math.cos(orbitAng) * 5.2,
                combatTarget.getEyeY() + 0.55 + Math.sin(sw.getTime() * 0.08) * 0.45,
                combatTarget.getZ() + Math.sin(orbitAng) * 5.2
            );
            Vec3d d = combatSpot.subtract(getEntityPos());
            double len = d.length();
            if (len > 0.6) {
                desiredVel = steerAroundUnderwaterObstacles(sw, d.normalize()).multiply(Math.min(0.28, 0.09 + len * 0.04));
            }
            getLookControl().lookAt(combatTarget, 35f, 35f);
        } else if (ownerInWorld && !ownerInWater && isFollowing() && !isGarrisoned()) {
            // Owner stepped back onto land -> glide briskly up to the water surface & hop gracefully onto shore!
            Vec3d toShore = owner.getEntityPos().add(0.0, 0.65, 0.0).subtract(getEntityPos());
            double len = toShore.length();
            if (len > 28.0) {
                requestTeleport(owner.getX(), owner.getY(), owner.getZ());
                freeSwimming = false;
                setSwimmingDive(false);
                setNoGravity(false);
                return;
            }
            boolean headAtSurface = sw.getFluidState(getBlockPos().up()).isEmpty();
            if (headAtSurface && this.horizontalCollision) {
                // Clean shore climb-out hop!
                Vec3d hDir = new Vec3d(toShore.x, 0.0, toShore.z);
                if (hDir.lengthSquared() > 1e-4) hDir = hDir.normalize();
                setNoGravity(false);
                freeSwimming = false;
                setSwimmingDive(false);
                setVelocity(hDir.x * 0.24, 0.44, hDir.z * 0.24);
                velocityDirty = true;
                return;
            }
            Vec3d swimDir = len > 0.4 ? steerAroundUnderwaterObstacles(sw, toShore.normalize()) : new Vec3d(0, 0.4, 0);
            desiredVel = swimDir.multiply(Math.min(0.28, 0.12 + len * 0.035));
            if (desiredVel.y < 0.08 && !headAtSurface) {
                desiredVel = new Vec3d(desiredVel.x, 0.14, desiredVel.z);
            }
        } else if (ownerInWorld && isFollowing() && !isGarrisoned()) {
            // Free 3D mermaid/dolphin cruising & gentle hovering right beside the diving owner!
            double distSq = squaredDistanceTo(owner);
            if (distSq > 32.0 * 32.0) {
                requestTeleport(owner.getX(), owner.getY(), owner.getZ());
                return;
            }
            Vec3d oLook = owner.getRotationVector().multiply(1.0, 0.0, 1.0);
            if (oLook.lengthSquared() < 1e-4) oLook = new Vec3d(0.0, 0.0, 1.0);
            oLook = oLook.normalize();
            Vec3d oRight = new Vec3d(-oLook.z, 0.0, oLook.x);

            long t = sw.getTime();
            // Graceful organic drift beside the player so swimming together feels alive & free!
            double sideOff = 2.15 + Math.sin(t * 0.038) * 0.55;
            double fwdOff  = 0.55 + Math.cos(t * 0.030) * 0.70;
            double bobY    = 0.18 + Math.sin(t * 0.062) * 0.28;
            Vec3d escort = owner.getEntityPos()
                .add(oRight.multiply(sideOff))
                .add(oLook.multiply(fwdOff))
                .add(0.0, bobY, 0.0);

            // Don't aim into dry air above surface while swimming
            if (sw.getFluidState(BlockPos.ofFloored(escort.x, escort.y + 0.5, escort.z)).isEmpty()) {
                escort = new Vec3d(escort.x, owner.getY(), escort.z);
            }

            Vec3d diff = escort.subtract(getEntityPos());
            double dist = diff.length();
            if (dist > 0.75) {
                double speed = Math.min(0.32, 0.06 + (dist - 0.75) * 0.055);
                desiredVel = steerAroundUnderwaterObstacles(sw, diff.normalize()).multiply(speed);
            } else {
                // Soft buoyant underwater tread matching owner's depth
                desiredVel = new Vec3d(
                    Math.cos(t * 0.05) * 0.025,
                    MathHelper.clamp((escort.y - getY()) * 0.10, -0.05, 0.05),
                    Math.sin(t * 0.05) * 0.025
                );
            }
            getLookControl().lookAt(owner, 28f, 28f);
        } else {
            // Garrisoned / free-floating gently in water
            desiredVel = new Vec3d(0.0, Math.sin(sw.getTime() * 0.07) * 0.02, 0.0);
        }

        // Silky exponential fluid velocity blend (overcomes vanilla water drag cleanly!)
        Vec3d cur = getVelocity();
        Vec3d nextVel = cur.lerp(desiredVel, 0.28);
        setVelocity(nextVel);
        velocityDirty = true;

        // Smooth 3D body yaw + dynamic dive/climb pitch aligned with actual swimming trajectory!
        double spd = nextVel.length();
        double horiz = Math.hypot(nextVel.x, nextVel.z);
        float normSpd = MathHelper.clamp((float) ((spd - 0.025) / 0.20), 0.0f, 1.0f);
        setSwimSpeed(MathHelper.lerp(0.24f, getSwimSpeed(), normSpd));

        if (horiz > 0.03) {
            float targetYaw = (float) Math.toDegrees(Math.atan2(-nextVel.x, nextVel.z));
            float newYaw = this.getYaw() + MathHelper.wrapDegrees(targetYaw - this.getYaw()) * 0.24f;
            this.setYaw(newYaw);
            this.setBodyYaw(newYaw);
        }
        // Positive swimPitch when swimming UP (less horizontal), negative when diving DOWN!
        float targetPitch = (spd > 0.04)
            ? MathHelper.clamp((float) Math.toDegrees(Math.atan2(nextVel.y, Math.max(0.04, horiz))), -46.0f, 46.0f)
            : 0.0f;
        setSwimPitch(MathHelper.lerp(0.22f, getSwimPitch(), targetPitch));
        setSwimmingDive(true);

        // Delicate mermaid bubble stream while gliding smoothly underwater
        if (normSpd > 0.22f && sw.getTime() % 4 == 0) {
            sw.spawnParticles(ParticleTypes.BUBBLE, getX(), getY() + 0.65, getZ(), 1, 0.22, 0.18, 0.22, 0.03);
        }
    }

    /** Probes 1.2 blocks ahead underwater and smoothly steers up or around reefs, walls, and monument pillars! */
    private Vec3d steerAroundUnderwaterObstacles(ServerWorld sw, Vec3d dir) {
        Vec3d probe = getEntityPos().add(0.0, 0.5, 0.0).add(dir.multiply(1.2));
        BlockPos bp = BlockPos.ofFloored(probe);
        if (sw.getBlockState(bp).getCollisionShape(sw, bp).isEmpty()) {
            return dir;
        }
        // Try gliding upward through open water first
        BlockPos upBp = getBlockPos().up(2);
        if (!sw.getFluidState(upBp).isEmpty() && sw.getBlockState(upBp).getCollisionShape(sw, upBp).isEmpty()) {
            return dir.multiply(0.45).add(0.0, 0.85, 0.0).normalize();
        }
        // Otherwise smoothly bank left or right around the obstacle
        Vec3d side = new Vec3d(-dir.z, 0.0, dir.x);
        if (side.lengthSquared() > 1e-4) {
            side = side.normalize();
            BlockPos leftBp = BlockPos.ofFloored(getEntityPos().add(side.multiply(1.2)).add(0, 0.5, 0));
            if (sw.getBlockState(leftBp).getCollisionShape(sw, leftBp).isEmpty()) {
                return dir.multiply(0.35).add(side.multiply(0.85)).normalize();
            }
            return dir.multiply(0.35).add(side.multiply(-0.85)).normalize();
        }
        return dir;
    }

    /**
     * Zero-Latency Tactical Reflex: knocks any hissing Creeper near Elara or her owner safely away before detonation!
     * (All player healing/purify/slow-fall/sprint/revive support is handled cleanly by {@link xyz.apollodorus.elara.combat.MomModeSupport}.)
     */
    private void tickTacticalReflexes(ServerWorld sw) {
        long now = sw.getTime();
        if (combatEnabled && (now & 3L) == 0L) {
            PlayerEntity owner = getOwner();
            var creepers = sw.getEntitiesByClass(net.minecraft.entity.mob.CreeperEntity.class,
                getBoundingBox().expand(8.5), c -> c.isAlive() && (c.getFuseSpeed() > 0 || c.isIgnited()));
            for (var creeper : creepers) {
                boolean threatensSelf = squaredDistanceTo(creeper) <= 42.25;
                boolean threatensOwner = owner != null && owner.isAlive() && owner.squaredDistanceTo(creeper) <= 42.25;
                if ((threatensSelf || threatensOwner) && canSee(creeper)) {
                    setTarget(creeper);
                    if (ElaraCombatEngine.tryCreeperIntercept(sw, this, creeper)) {
                        break;
                    }
                }
            }
        }
    }

    /**
     * Unified Task Queue Coordinator: seamlessly drains non-WorkGoal queued tasks
     * (BUILD, EXPLORE, SMELT, FISH, FARM, GUARD, FOLLOW) whenever Elara finishes her current task!
     */
    private void tickTaskQueueCoordinator(ServerWorld sw) {
        if (--taskDispatchCd > 0) return;
        taskDispatchCd = 10;
        if (tasks.isEmpty() || getTarget() != null || activeTask != null || activeBuildJob != null
                || expedition != null || activeSmeltJob != null || stationDuty != null) {
            return;
        }
        Task head = tasks.get(0);
        if (head.isWorkGoalKind()) return; // WorkGoal claims MINE / CHOP / HARVEST / OBTAIN

        tasks.remove(0);
        ServerPlayerEntity owner = getOwner() instanceof ServerPlayerEntity sp ? sp : null;
        switch (head.kind) {
            case BUILD -> {
                com.google.gson.JsonObject a = new com.google.gson.JsonObject();
                a.addProperty("blueprint", head.param == null || head.param.isBlank() ? "cabin" : head.param);
                if (head.remaining > 0) a.addProperty("size", head.remaining);
                String res = xyz.apollodorus.elara.ai.Tools.startBuildStructure(this, owner, a);
                if (res.contains("\"ok\":true")) {
                    SpeechBus.speak(this, "队列轮到建造啦，开始搭「" + head.param + "」~");
                }
            }
            case EXPLORE -> {
                com.google.gson.JsonObject a = new com.google.gson.JsonObject();
                String mode = (head.param == null || head.param.isBlank()) ? "scout" : head.param;
                a.addProperty("mode", mode);
                a.addProperty("distance", MathHelper.clamp(head.remaining > 0 ? head.remaining : 72, 24, 140));
                a.addProperty("duration_seconds", 75);
                xyz.apollodorus.elara.ai.Tools.startExpeditionFromQueue(this, owner, a);
                SpeechBus.speak(this, "raid".equalsIgnoreCase(mode) ? "接下来去前面清剿探索咯~"
                    : ("roam".equalsIgnoreCase(mode) ? "我去附近到处逛逛，有事喊我~" : "我去前方探探路，有发现马上告诉你~"));
            }
            case SMELT -> {
                xyz.apollodorus.elara.ai.Tools.smeltNearbyPublic(this);
            }
            case FISH -> {
                int secs = MathHelper.clamp(head.remaining > 0 ? head.remaining : 60, 15, 300);
                xyz.apollodorus.elara.ai.Tools.goFishingPublic(this, secs * 20);
                SpeechBus.speak(this, "去水边钓会儿鱼放松一下~");
            }
            case FARM -> {
                setFreeRoam(1200);
                setActivity("打理菜地中");
                SpeechBus.speak(this, "我去把菜地打理一下~");
            }
            case GUARD -> {
                setGarrison(getBlockPos());
                setFollowing(false);
                getNavigation().stop();
                setActivity("原地驻守中");
                SpeechBus.speak(this, "好呀，我就在这儿守着~");
            }
            case FOLLOW -> {
                clearGarrison();
                clearSelfBusy();
                setFreeRoam(0);
                setFollowing(true);
                setActivity("同行中");
                SpeechBus.speak(this, "任务都忙完啦，我来跟上你咯~");
            }
            default -> {}
        }
    }

    private void announceDomainEnter() {
        MoodManager.tryEventProactive(this, ElaraConfig.pickOne(ConfigManager.get().prompts.domainEnter));
        EridanusBridge.notifyEvent("form_awakened", getOwner(), "Elara 进入了认真作战状态");
    }

    public boolean tryDeployDomain() {
        if (AbilityManager.hasDomain(this)) return false;
        if (AbilityManager.deployDomain(this)) {
            setEnergy(0);
            announceDomainEnter();
            return true;
        }
        return false;
    }

    private static final int CHEST_REMARK_GAP = 600;
    private static final int CHEST_CLUSTER_RADIUS = 10;
    private static final Predicate<BlockState> IS_CONTAINER =
        st -> st.isOf(Blocks.CHEST) || st.isOf(Blocks.TRAPPED_CHEST) || st.isOf(Blocks.BARREL);

    private void tickChestPerception(ServerWorld sw, ElaraConfig.Behavior b) {
        if (!b.autoPerceiveChests || getTarget() != null) return;
        if (--chestScanCd > 0) return;
        chestScanCd = 20;
        long now = sw.getTime();
        if (now - lastChestRemarkTick < CHEST_REMARK_GAP) return;

        BlockPos home = getHomePos();
        double hr2 = b.homePerceiveRadius * b.homePerceiveRadius;
        if (home != null && home.getSquaredDistance(getBlockPos()) <= hr2) return;

        BlockPos found = WorkUtil.findNearestBlock(sw, getBlockPos(), b.perceiveRadius, IS_CONTAINER, remarkedChests);
        if (found == null) return;
        if (home != null && home.getSquaredDistance(found) <= hr2) return;

        remarkedChests.add(found.toImmutable());
        suppressChestCluster(sw, found);
        lastChestRemarkTick = now;
        // Run back in front of the player & extend her hand inviting them to hold hands and open the treasure together!
        if (getOwner() instanceof ServerPlayerEntity sp
                && CompanionImmersionManager.offerHandForChest(sw, this, sp, found)) {
            return;
        }
        if (ElaraMod.BRAIN != null) {
            ElaraMod.BRAIN.proactive(this, ElaraConfig.pickOne(ConfigManager.get().prompts.foundChest));
        }
    }

    private void suppressChestCluster(ServerWorld sw, BlockPos center) {
        int r = CHEST_CLUSTER_RADIUS, ry = Math.min(r, 5);
        for (BlockPos p : BlockPos.iterate(
                center.getX() - r, center.getY() - ry, center.getZ() - r,
                center.getX() + r, center.getY() + ry, center.getZ() + r)) {
            if (IS_CONTAINER.test(sw.getBlockState(p))) remarkedChests.add(p.toImmutable());
        }
    }

    public void ignoreChest(BlockPos pos) {
        if (pos == null) return;
        BlockPos p = pos.toImmutable();
        openedChests.add(p);
        remarkedChests.add(p);
    }

    public boolean isChestIgnored(BlockPos pos) { return openedChests.contains(pos); }

    private void enforceAttribute(RegistryEntry<EntityAttribute> attr, double want) {
        EntityAttributeInstance inst = getAttributeInstance(attr);
        if (inst != null && Math.abs(inst.getBaseValue() - want) > 1e-4) inst.setBaseValue(want);
    }

    private void survival(ServerWorld sw, ElaraConfig.Behavior b) {
        if (getHealth() >= getMaxHealth() && !isOnFire()) { regenTimer = 0; return; }
        boolean fighting = getTarget() != null;
        if (!fighting && getHealth() < getMaxHealth() && ++regenTimer >= Math.max(1, b.naturalRegenSeconds) * 20) {
            regenTimer = 0;
            heal(1.0f);
        }
        if (eatCooldown > 0) { eatCooldown--; return; }
        if ((getHealth() <= getMaxHealth() * b.eatBelowPercent || (isOnFire() && getHealth() < getMaxHealth() * 0.85f))
                && tryEat(sw)) {
            eatCooldown = 50;
        }
    }

    /**
     * Eats or drinks from inventory with FULL vanilla &amp; modded {@link net.minecraft.component.type.ConsumableComponent}
     * effects (Golden Apple Absorption + Regen II, Notch Apple Resistance + FireRes, Suspicious Stew, Potions,
     * Farmers Delight meals, etc.) plus {@link FoodComponent} nutrition/saturation healing!
     */
    private boolean tryEat(ServerWorld sw) {
        boolean urgent = getTarget() != null || getHealth() <= getMaxHealth() * 0.45f || isOnFire();
        int bestSlot = -1;
        double bestScore = -1.0;

        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (s.isEmpty()) continue;
            if (s.isOf(Items.ROTTEN_FLESH) || s.isOf(Items.PUFFERFISH)
                    || s.isOf(Items.SPIDER_EYE) || s.isOf(Items.POISONOUS_POTATO) || s.isOf(Items.CHORUS_FRUIT)) {
                continue;
            }
            FoodComponent food = s.get(DataComponentTypes.FOOD);
            boolean isBuffBottle = s.isOf(Items.POTION) || s.isOf(Items.HONEY_BOTTLE);
            if (food == null && !isBuffBottle) continue;
            if (isBuffBottle && !urgent) continue;

            boolean isGolden = s.isOf(Items.ENCHANTED_GOLDEN_APPLE) || s.isOf(Items.GOLDEN_APPLE);
            double score;
            if (urgent) {
                score = isGolden ? 200.0 : (food != null ? food.nutrition() + food.saturation() : 25.0);
            } else {
                // Save Golden / Enchanted Golden Apples for real fights unless nothing else is available!
                score = isGolden ? 0.5 : (food != null ? 10.0 + food.nutrition() : 1.0);
            }
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        return bestSlot >= 0 && consumeInventorySlot(sw, bestSlot);
    }

    public boolean consumeInventorySlot(ServerWorld sw, int slot) {
        if (slot < 0 || slot >= inventory.size()) return false;
        ItemStack stack = inventory.getStack(slot);
        if (stack.isEmpty()) return false;

        FoodComponent food = stack.get(DataComponentTypes.FOOD);
        var consumable = stack.get(DataComponentTypes.CONSUMABLE);
        if (food == null && consumable == null && !stack.isOf(Items.MILK_BUCKET)) return false;

        ItemStack single = inventory.removeStack(slot, 1);
        if (food != null) {
            float healAmt = Math.max(1.5f, food.nutrition() * 0.65f + food.saturation() * 0.25f);
            heal(healAmt);
            int secs = MathHelper.clamp(food.nutrition() * Math.max(1, ConfigManager.get().behavior.eatRegenSecondsPerNutrition), 3, 12);
            if (!hasStatusEffect(StatusEffects.REGENERATION)) {
                addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, secs * 20, food.nutrition() >= 6 ? 1 : 0));
            }
        }
        if (consumable != null) {
            ItemStack remainder = consumable.finishConsumption(sw, this, single);
            if (remainder != null && !remainder.isEmpty()) {
                ItemStack leftover = inventory.addStack(remainder);
                if (!leftover.isEmpty()) dropStack(sw, leftover);
            }
        } else if (single.isOf(Items.MILK_BUCKET)) {
            clearStatusEffects();
            ElaraCombatEngine.playSfx(sw, getX(), getY(), getZ(), SoundEvents.ENTITY_GENERIC_DRINK.value(), SoundCategory.NEUTRAL, 0.8f, 1.0f);
            inventory.addStack(new ItemStack(Items.BUCKET));
        } else {
            ElaraCombatEngine.playSfx(sw, getX(), getY(), getZ(), SoundEvents.ENTITY_GENERIC_EAT.value(), SoundCategory.NEUTRAL, 0.8f, 1.0f);
        }
        this.swingHand(Hand.OFF_HAND);
        return true;
    }

    public int evaluateAndEquipBest() {
        gearUp();
        xyz.apollodorus.elara.modpack.AccessoryBridge.syncAndTick(this);
        if (!isFormTwo()) equipBestCombatWeapon();
        return 1;
    }

    private void gearUp() {
        // 1. Offhand: prioritize Totem of Undying, then Shield (or modded shield)!
        ItemStack off = getEquippedStack(EquipmentSlot.OFFHAND);
        if (!off.isOf(Items.TOTEM_OF_UNDYING)) {
            int totemSlot = -1;
            int shieldSlot = -1;
            for (int i = 0; i < inventory.size(); i++) {
                ItemStack s = inventory.getStack(i);
                if (s.isEmpty()) continue;
                if (s.isOf(Items.TOTEM_OF_UNDYING)) { totemSlot = i; break; }
                if (shieldSlot < 0 && isShieldStack(s)) shieldSlot = i;
            }
            if (totemSlot >= 0) {
                ItemStack up = inventory.removeStack(totemSlot, 1);
                if (!off.isEmpty()) inventory.addStack(off);
                equipStack(EquipmentSlot.OFFHAND, up);
            } else if (off.isEmpty() && shieldSlot >= 0) {
                equipStack(EquipmentSlot.OFFHAND, inventory.removeStack(shieldSlot, 1));
            }
        }

        // 2. Armor slots: equip highest protection + toughness + enchanted armor!
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack current = getEquippedStack(slot);
            int bestRating = current.isEmpty() ? 0 : ItemAppraiser.getArmorRating(current);
            int bestIdx = -1;
            for (int i = 0; i < inventory.size(); i++) {
                ItemStack invStack = inventory.getStack(i);
                if (invStack.isEmpty()) continue;
                EquippableComponent eq = invStack.get(DataComponentTypes.EQUIPPABLE);
                if (eq != null && eq.slot() == slot) {
                    int r = ItemAppraiser.getArmorRating(invStack);
                    if (r > bestRating) { bestRating = r; bestIdx = i; }
                }
            }
            if (bestIdx != -1) {
                ItemStack upgrade = inventory.removeStack(bestIdx, 1);
                if (!current.isEmpty()) inventory.addStack(current);
                equipStack(slot, upgrade);
            }
        }
    }

    private static boolean isShieldStack(ItemStack s) {
        return !s.isEmpty() && (s.isOf(Items.SHIELD) || s.contains(DataComponentTypes.BLOCKS_ATTACKS));
    }

    /** Equips a genuinely strong player-gifted weapon in Form 1; otherwise keeps hands free for her Floating Grimoire! */
    public void equipBestCombatWeapon() {
        ItemStack held = getEquippedStack(EquipmentSlot.MAINHAND);
        // Retire legacy Starbell Staff from mainhand so Form 1 gracefully uses her Floating Grimoire!
        if (held.isOf(ModItems.STARBELL_STAFF)) {
            equipStack(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            held = ItemStack.EMPTY;
        }
        String heldPath = held.isEmpty() ? "" : Registries.ITEM.getId(held.getItem()).getPath();
        boolean heldIsWeapon = !held.isEmpty()
            && (ItemAppraiser.isWeaponLike(held, heldPath) || held.contains(DataComponentTypes.WEAPON));
        float bestPower = heldIsWeapon ? ItemAppraiser.getWeaponDamage(held) : 0.0f;
        int bestSlot = -1;

        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (s.isEmpty() || s.isOf(ModItems.STARBELL_STAFF)) continue;
            String p = Registries.ITEM.getId(s.getItem()).getPath();
            if (ItemAppraiser.isWeaponLike(s, p) || s.contains(DataComponentTypes.WEAPON)) {
                float pw = ItemAppraiser.getWeaponDamage(s);
                if (pw > bestPower + 0.05f) {
                    bestPower = pw;
                    bestSlot = i;
                }
            }
        }

        if (bestSlot >= 0) {
            ItemStack chosen = inventory.removeStack(bestSlot);
            equipStack(EquipmentSlot.MAINHAND, chosen);
            if (!held.isEmpty()) inventory.addStack(held);
        }
    }

    public boolean isLowHealth() {
        return getHealth() <= getMaxHealth() * ConfigManager.get().behavior.selfPreserveBelowPercent;
    }

    @Override
    public boolean damage(ServerWorld world, DamageSource source, float amount) {
        if (source.getAttacker() instanceof LivingEntity attacker) {
            if (ElaraCombatEngine.tryCelestialDodge(this, attacker)) {
                return false;
            }
        }
        float dealt = amount;
        boolean shielded = false;
        if (isFormTwo() && AbilityManager.hasDomain(this) && isProjectileDamage(source)) {
            double resist = ConfigManager.get().behavior.form2ProjectileResist;
            if (resist > 0) { dealt = (float) (amount * (1.0 - Math.min(1.0, resist))); shielded = true; }
        } else if (!source.isIn(DamageTypeTags.BYPASSES_SHIELD) && isShieldStack(getEquippedStack(EquipmentSlot.OFFHAND))) {
            Entity srcPosEnt = source.getSource() != null ? source.getSource() : source.getAttacker();
            if (srcPosEnt != null) {
                Vec3d toSrc = srcPosEnt.getEntityPos().subtract(getEntityPos()).multiply(1, 0, 1);
                Vec3d look = getRotationVector().multiply(1, 0, 1);
                if (toSrc.lengthSquared() > 1e-4 && look.lengthSquared() > 1e-4
                        && toSrc.normalize().dotProduct(look.normalize()) > 0.0) {
                    dealt *= 0.35f;
                    ElaraCombatEngine.playSfx(world, getX(), getY(), getZ(), SoundEvents.ITEM_SHIELD_BLOCK.value(), SoundCategory.PLAYERS, 0.9f, 1.0f);
                }
            }
        }
        // Apply passive Damage Reduction from equipped accessories/relics
        var accStats = xyz.apollodorus.elara.modpack.AccessoryBridge.statsOf(this);
        if (accStats.damageReduction > 0.005) {
            dealt *= (float) (1.0 - Math.min(0.45, accStats.damageReduction));
        }
        boolean applied = super.damage(world, source, dealt);
        if (applied) {
            xyz.apollodorus.elara.modpack.AccessoryBridge.triggerRetaliationHooks(this, source);
        }
        if (applied && accStats.thornsRatio > 0.01 && source.getAttacker() instanceof LivingEntity attacker && attacker.isAlive() && attacker != this) {
            float reflect = (float) Math.max(1.0, dealt * accStats.thornsRatio);
            attacker.damage(world, world.getDamageSources().thorns(this), reflect);
            world.spawnParticles(new DustParticleEffect(0xFFE28A, 1.15f), attacker.getX(), attacker.getY() + 1.0, attacker.getZ(), 6, 0.3, 0.3, 0.3, 0.04);
        }
        if (shielded) {
            world.spawnParticles(new DustParticleEffect(0x82D4FF, 1.1f), getX(), getY() + getHeight() * 0.6, getZ(), 10, 0.4, 0.5, 0.4, 0.03);
        }
        if (applied && !isFormTwo()) maybeRaiseStarlightWall(world, source);
        return applied;
    }

    private static boolean isProjectileDamage(DamageSource source) {
        return source.isIn(DamageTypeTags.IS_PROJECTILE) || source.getSource() instanceof ProjectileEntity;
    }

    private void maybeRaiseStarlightWall(ServerWorld world, DamageSource source) {
        if (isTouchingWater() || isSubmergedInWater() || isFreeSwimming()) return;
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        if (!b.projectileWallEnabled || !(source.getSource() instanceof ProjectileEntity proj)) return;
        long cd = (long) Math.max(1, b.projectileWallCooldownSeconds) * 20L;
        if (world.getTime() - lastProjectileWallTick < cd) return;

        Entity attacker = source.getAttacker();
        Vec3d from;
        if (attacker != null && attacker != this) {
            from = attacker.getEntityPos();
        } else {
            Vec3d v = proj.getVelocity();
            if (v.lengthSquared() < 1e-4) return;
            from = getEntityPos().subtract(v.normalize().multiply(5.0));
        }
        double dx = from.x - getX(), dz = from.z - getZ();
        Direction toward = Math.abs(dx) >= Math.abs(dz)
            ? (dx >= 0 ? Direction.EAST : Direction.WEST)
            : (dz >= 0 ? Direction.SOUTH : Direction.NORTH);
        Direction perp = toward.rotateYClockwise();

        BlockPos base = getBlockPos().offset(toward, 3);
        long expiry = world.getTime() + 140L;
        int placed = 0;
        for (int side = -1; side <= 1; side++) {
            BlockPos col = base.offset(perp, side);
            for (int h = 0; h <= 1; h++) {
                BlockPos pos = col.up(h);
                if (!world.getFluidState(pos).isEmpty()) continue;
                BlockState st = world.getBlockState(pos);
                if (st.isAir() || st.isReplaceable()) {
                    AbilityManager.blocks().place(world, pos, expiry, null);
                    placed++;
                }
            }
        }
        if (placed > 0) {
            lastProjectileWallTick = world.getTime();
            world.spawnParticles(ParticleTypes.END_ROD, base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5, 16, 0.6, 0.6, 0.6, 0.04);
        }
    }

    @Override
    protected ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (ownerUuid == null) ownerUuid = player.getUuid();
        if (!isOwner(player)) return ActionResult.PASS;
        if (player instanceof ServerPlayerEntity sp) {
            // Normal right-click accepts her outstretched hand if offering; Shift+Right-Click ALWAYS opens backpack!
            if (CompanionImmersionManager.tryHandleOwnerInteract(sp, this)) {
                return ActionResult.SUCCESS;
            }
            ModScreens.open(sp, this);
        }
        return ActionResult.SUCCESS;
    }

    @Override
    public void onDeath(DamageSource source) {
        ArcaneGrimoireEntity.dismissFleet(getUuid());
        if (getEntityWorld() instanceof ServerWorld) AbilityManager.endDomainFor(this);
        if (getEntityWorld() instanceof ServerWorld && ownerUuid != null) {
            DownedManager.Snapshot snap = new DownedManager.Snapshot();
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                ItemStack worn = getEquippedStack(slot);
                if (!worn.isEmpty()) {
                    snap.equipment.put(slot.getName(), Registries.ITEM.getId(worn.getItem()) + " " + worn.getCount());
                    equipStack(slot, ItemStack.EMPTY);
                }
            }
            snap.inventory = exportInventory();
            snap.accessories = exportAccessories();
            accessoryInventory.clear();
            snap.affection = affection;
            snap.energy = energy;
            snap.skillEnergy = skillEnergy;
            snap.starSigils = getStarSigils();
            snap.customDisplayName = getCustomDisplayName();
            snap.skinF1 = getSyncedSkinF1();
            snap.skinF2 = getSyncedSkinF2();
            snap.x = getX(); snap.y = getY(); snap.z = getZ();
            if (homePos != null) {
                snap.hasHome = true;
                snap.homeX = homePos.getX(); snap.homeY = homePos.getY(); snap.homeZ = homePos.getZ();
            }
            DownedManager.setDowned(ownerUuid, snap);

            PlayerEntity owner = getOwner();
            if (ConfigManager.get().behavior.giveLocketOnDeath
                && owner instanceof ServerPlayerEntity sp && !hasAstralLocket(sp)) {
                sp.giveItemStack(new ItemStack(ModItems.ASTRAL_LOCKET));
            }
            SpeechBus.speakImportant(this, DEATH_LINES[getRandom().nextInt(DEATH_LINES.length)]);
            EridanusBridge.notifyEvent("companion_downed", owner, "Elara 倒下了，等待用同行怀表唤回");
        }
        super.onDeath(source);
    }

    private static boolean hasAstralLocket(ServerPlayerEntity sp) {
        var inv = sp.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            if (inv.getStack(i).isOf(ModItems.ASTRAL_LOCKET)) return true;
        }
        return false;
    }

    private static final String[] DEATH_LINES = {
        "唔，不小心翻车了…记得拿同行怀表叫我回来呀",
        "哎呀大意了，我先回去缓口气…",
        "痛痛痛…下次一定注意走位，别丢下我不管哦"
    };

    @Override
    public void remove(RemovalReason reason) {
        ACTIVE.remove(this);
        ArcaneGrimoireEntity.dismissFleet(getUuid());
        xyz.apollodorus.elara.modpack.AccessoryBridge.cleanup(getUuid());
        if (getOwner() instanceof ServerPlayerEntity sp) {
            CompanionImmersionManager.removeHandHoldStepBoost(sp);
        }
        CompanionImmersionManager.cleanup(getUuid());
        if (getEntityWorld() instanceof ServerWorld) AbilityManager.endDomainFor(this);
        super.remove(reason);
    }

    // --- State accessors ---
    public int getAffection() { return affection; }
    public void setAffection(int v) { this.affection = MathHelper.clamp(v, 0, 100); }
    public void addAffection(int delta) { setAffection(affection + delta); }

    public int getEnergy() {
        return this.getEntityWorld().isClient() ? this.getDataTracker().get(ULT_ENERGY) : energy;
    }
    public void setEnergy(int v) {
        this.energy = MathHelper.clamp(v, 0, Math.max(1, ConfigManager.get().behavior.domainEnergyCost));
        this.getDataTracker().set(ULT_ENERGY, this.energy);
    }
    public void gainEnergy(int delta) {
        if (delta > 0 && AbilityManager.hasDomain(this)) return;
        if (delta > 0) setEnergy(energy + delta);
    }

    public int getSkillEnergy() {
        return this.getEntityWorld().isClient() ? this.getDataTracker().get(SKILL_ENERGY) : skillEnergy;
    }
    public void setSkillEnergy(int v) {
        this.skillEnergy = MathHelper.clamp(v, 0, Math.max(1, ConfigManager.get().behavior.skillEnergyCost));
        this.getDataTracker().set(SKILL_ENERGY, this.skillEnergy);
    }
    public void gainSkillEnergy(int delta) {
        if (delta > 0) setSkillEnergy(skillEnergy + delta);
    }
    public boolean consumeSkillEnergy() {
        int cost = Math.max(1, ConfigManager.get().behavior.skillEnergyCost);
        if (skillEnergy < cost) return false;
        setSkillEnergy(0);
        return true;
    }

    public boolean isFormTwo() { return this.getDataTracker().get(FORM_TWO); }
    public void setFormTwo(boolean v) { this.getDataTracker().set(FORM_TWO, v); }
    public boolean isInStarShield() { return inStarShield; }
    public void setInStarShield(boolean v) { this.inStarShield = v; }

    public String getCustomDisplayName() {
        String s = this.getDataTracker().get(CUSTOM_DISPLAY_NAME);
        return s == null ? "" : s;
    }

    public void setCustomDisplayName(String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.length() > 32) clean = clean.substring(0, 32);
        this.getDataTracker().set(CUSTOM_DISPLAY_NAME, clean);
    }

    /** Effective display name: this entity's personal name if set, else global config displayName ("Elara"). */
    public String getEffectiveDisplayName() {
        String custom = getCustomDisplayName();
        if (!custom.isBlank()) return custom;
        String global = ConfigManager.get().persona.displayName;
        return (global != null && !global.isBlank()) ? global : "Elara";
    }

    public String getSyncedSkinF1() {
        String s = this.getDataTracker().get(SYNCED_SKIN_F1);
        return s == null ? "" : s;
    }

    public void setSyncedSkinF1(String spec) {
        String clean = spec == null ? "" : spec.trim();
        if (clean.length() > 256) clean = clean.substring(0, 256);
        this.getDataTracker().set(SYNCED_SKIN_F1, clean);
    }

    public String getSyncedSkinF2() {
        String s = this.getDataTracker().get(SYNCED_SKIN_F2);
        return s == null ? "" : s;
    }

    public void setSyncedSkinF2(String spec) {
        String clean = spec == null ? "" : spec.trim();
        if (clean.length() > 256) clean = clean.substring(0, 256);
        this.getDataTracker().set(SYNCED_SKIN_F2, clean);
    }

    public void equipSignatureWeapon() {
        ItemStack held = getEquippedStack(EquipmentSlot.MAINHAND);
        if (held.isOf(ModItems.STARBELL_STAFF)) return;
        for (int i = 0; i < inventory.size(); i++) {
            if (inventory.getStack(i).isOf(ModItems.STARBELL_STAFF)) {
                ItemStack staff = inventory.removeStack(i);
                equipStack(EquipmentSlot.MAINHAND, staff);
                if (!held.isEmpty()) inventory.addStack(held);
                return;
            }
        }
        if (!held.isEmpty()) inventory.addStack(held);
        equipStack(EquipmentSlot.MAINHAND, new ItemStack(ModItems.STARBELL_STAFF));
    }

    public void emptyMainHand() {
        ItemStack held = getEquippedStack(EquipmentSlot.MAINHAND);
        if (!held.isEmpty()) {
            equipStack(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            inventory.addStack(held);
        }
    }

    public String affectionTier() { return tierFor(affection); }
    public static String tierFor(int affection) {
        if (affection <= 20) return "初识";
        if (affection <= 40) return "熟络";
        if (affection <= 60) return "亲近";
        if (affection <= 80) return "偏爱";
        return "黏人";
    }

    public UUID getOwnerUuid() { return ownerUuid; }
    public void setOwnerUuid(UUID uuid) { this.ownerUuid = uuid; }
    public PlayerEntity getOwner() { return ownerUuid == null ? null : this.getEntityWorld().getPlayerByUuid(ownerUuid); }
    public boolean isOwner(PlayerEntity player) { return player != null && ownerUuid != null && ownerUuid.equals(player.getUuid()); }

    public boolean isFollowing() { return following; }
    public void setFollowing(boolean v) { this.following = v; }
    public boolean isCombatEnabled() { return combatEnabled; }
    public void setCombatEnabled(boolean v) { this.combatEnabled = v; }
    public boolean isGatherEnabled() { return gatherEnabled; }
    public void setGatherEnabled(boolean v) { this.gatherEnabled = v; }

    public void markAssistTarget(LivingEntity target) {
        if (target == null || target == this || target instanceof PlayerEntity) return;
        this.assistTarget = target;
        this.assistExpireTime = getEntityWorld().getTime() + 200L;
    }

    public LivingEntity getAssistTarget() {
        if (assistTarget == null) return null;
        if (!assistTarget.isAlive() || getEntityWorld().getTime() > assistExpireTime) {
            assistTarget = null;
            return null;
        }
        return assistTarget;
    }

    public void markOwnerAttacked(LivingEntity attacker) {
        this.rushUntilTime = getEntityWorld().getTime() + 200L;
        if (attacker instanceof HostileEntity) markAssistTarget(attacker);
    }
    public boolean isRushingToOwner() { return getEntityWorld().getTime() < rushUntilTime; }

    public boolean isLeadingChest() { return leadingChest; }
    public void setLeadingChest(boolean v) { this.leadingChest = v; }
    public boolean isIdleWorking() { return idleWorking; }
    public void setIdleWorking(boolean v) { this.idleWorking = v; }

    public void setGuideTarget(BlockPos pos) {
        this.guideTarget = pos == null ? null : pos.toImmutable();
        this.guideArrived = false;
        this.guideLoiterDeadline = 0L;
    }
    public BlockPos getGuideTarget() { return guideTarget; }
    public boolean isGuiding() { return guideTarget != null; }
    public void markGuideArrived() {
        if (!guideArrived) { guideArrived = true; guideLoiterDeadline = getEntityWorld().getTime() + 600L; }
    }
    public boolean isGuideArrived() { return guideArrived; }
    public boolean guideLoiterExpired() {
        return guideArrived && guideLoiterDeadline > 0 && getEntityWorld().getTime() > guideLoiterDeadline;
    }
    public void clearGuide() { this.guideTarget = null; this.guideArrived = false; this.guideLoiterDeadline = 0L; }

    public BlockPos getHomePos() { return homePos; }
    public void setHomePos(BlockPos pos) { this.homePos = pos; }
    public BlockPos getGarrisonPos() { return garrisonPos; }
    public boolean isGarrisoned() { return garrisonPos != null; }
    public void setGarrison(BlockPos pos) { this.garrisonPos = pos == null ? null : pos.toImmutable(); }
    public void clearGarrison() { this.garrisonPos = null; }

    public void sleep(BlockPos bedPos) {
        if (this.getEntityWorld() instanceof ServerWorld sw
                && CompanionImmersionManager.startExternalBedNap(sw, this, bedPos)) {
            return;
        }
        this.setSleepingPosition(bedPos);
        this.setPose(EntityPose.SLEEPING);
        this.setNoGravity(true);
        this.noClip = true;
        World w = this.getEntityWorld();
        BlockState bs = w.getBlockState(bedPos);
        double cx = bedPos.getX() + 0.5, cz = bedPos.getZ() + 0.5;
        if (bs.contains(Properties.HORIZONTAL_FACING)) {
            Direction face = bs.get(Properties.HORIZONTAL_FACING);
            float yaw = face.getOpposite().getPositiveHorizontalDegrees();
            this.setYaw(yaw); this.setBodyYaw(yaw); this.setHeadYaw(yaw);
        }
        this.setPosition(cx, bedPos.getY() + 0.6875, cz);
        this.setVelocity(Vec3d.ZERO);
        this.getNavigation().stop();
    }

    public void wakeUp() {
        this.setPose(EntityPose.STANDING);
        this.clearSleepingPosition();
        this.setCuddleSleeping(false);
        this.setIdlePosture(POSTURE_NONE);
        this.clearAnim();
        this.noClip = false;
        if (!isFormTwo() && !isFreeSwimming()) this.setNoGravity(false);
        this.setVelocity(Vec3d.ZERO);
    }

    public boolean isOwnerStationary() { return ownerStillTicks > 40; }
    public boolean isOwnerLoitering() { return ownerAnchor != null && getEntityWorld().getTime() - ownerAnchorTick > 30L; }
    public void markSelfBusy(int ticks) {
        long until = getEntityWorld().getTime() + ticks;
        if (until > selfBusyUntil) selfBusyUntil = until;
    }
    public boolean isSelfBusy() { return getEntityWorld().getTime() < selfBusyUntil; }
    public void clearSelfBusy() { selfBusyUntil = 0L; }
    public void setFreeRoam(int ticks) { this.freeRoamUntil = getEntityWorld().getTime() + ticks; }
    public boolean isFreeRoam() { return getEntityWorld().getTime() < freeRoamUntil; }

    public double effectiveFollowStartDistance() {
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        if (isFollowing() && isOwnerLoitering()) return Math.max(b.followStartDistance, b.idleRoamRadius);
        return b.followStartDistance;
    }

    public SimpleInventory getInventory() { return inventory; }
    public SimpleInventory getAccessoryInventory() { return accessoryInventory; }
    public Map<Item, Integer> getNeeds() { return needs; }
    public void addNeed(Item item, int count) { if (item != null && count > 0) needs.merge(item, count, Integer::sum); }
    public Set<Item> getGatherBlacklist() { return gatherBlacklist; }
    public boolean isGatherBlacklisted(Item item) { return item != null && gatherBlacklist.contains(item); }
    public void addGatherBlacklist(Item item) {
        if (item == null) return;
        gatherBlacklist.add(item);
        for (Item rel : relatedMineralFamily(item)) gatherBlacklist.add(rel);
        var fam = xyz.apollodorus.elara.entity.work.OreFilterRegistry.familyOfItem(item);
        if (fam != null) xyz.apollodorus.elara.entity.work.OreFilterRegistry.setFamilyEnabled(fam, false);
    }
    public boolean removeGatherBlacklist(Item item) {
        if (item == null) return false;
        boolean changed = gatherBlacklist.remove(item);
        for (Item rel : relatedMineralFamily(item)) {
            changed |= gatherBlacklist.remove(rel);
        }
        var fam = xyz.apollodorus.elara.entity.work.OreFilterRegistry.familyOfItem(item);
        if (fam != null) {
            xyz.apollodorus.elara.entity.work.OreFilterRegistry.setFamilyEnabled(fam, true);
            changed = true;
        }
        return changed;
    }

    private static List<Item> relatedMineralFamily(Item item) {
        if (item == Items.COPPER_INGOT || item == Items.RAW_COPPER || item == Items.COPPER_ORE || item == Items.DEEPSLATE_COPPER_ORE) {
            return List.of(Items.COPPER_INGOT, Items.RAW_COPPER, Items.COPPER_ORE, Items.DEEPSLATE_COPPER_ORE);
        }
        if (item == Items.GOLD_INGOT || item == Items.RAW_GOLD || item == Items.GOLD_NUGGET
                || item == Items.GOLD_ORE || item == Items.DEEPSLATE_GOLD_ORE || item == Items.NETHER_GOLD_ORE) {
            return List.of(Items.GOLD_INGOT, Items.RAW_GOLD, Items.GOLD_NUGGET, Items.GOLD_ORE, Items.DEEPSLATE_GOLD_ORE, Items.NETHER_GOLD_ORE);
        }
        if (item == Items.QUARTZ || item == Items.NETHER_QUARTZ_ORE) {
            return List.of(Items.QUARTZ, Items.NETHER_QUARTZ_ORE);
        }
        return List.of();
    }

    public boolean noteCollected(Item item, int count) {
        Integer want = needs.get(item);
        if (want == null) return false;
        int left = want - count;
        if (left <= 0) { needs.remove(item); return true; }
        needs.put(item, left);
        return false;
    }

    public Task getTask() { return activeTask; }
    public void setActiveTask(Task t) { this.activeTask = t; }
    public List<Task> getTasks() { return tasks; }
    public void enqueueTask(Task t) { if (t != null) tasks.add(t); }
    public void enqueueTaskFront(Task t) {
        if (t == null) return;
        // Preempt active WorkGoal task so the prioritized task runs next immediately!
        if (activeTask != null) activeTask = null;
        tasks.add(0, t);
        taskDispatchCd = 0;
    }
    public boolean moveTask(int fromIndex, int toIndex) {
        if (fromIndex < 0 || fromIndex >= tasks.size() || toIndex < 0 || toIndex >= tasks.size() || fromIndex == toIndex) {
            return false;
        }
        Task moved = tasks.remove(fromIndex);
        tasks.add(toIndex, moved);
        return true;
    }
    public void completeActiveTask() { if (activeTask != null) tasks.remove(activeTask); activeTask = null; }
    public boolean cancelTask(int index) {
        if (index < 0 || index >= tasks.size()) return false;
        Task removed = tasks.remove(index);
        if (removed == activeTask) activeTask = null;
        return true;
    }
    public BuildStructureGoal.BuildJob getActiveBuildJob() { return activeBuildJob; }
    public void setActiveBuildJob(BuildStructureGoal.BuildJob job) { this.activeBuildJob = job; }
    public OperateStationGoal.StationDuty getStationDuty() { return stationDuty; }
    public void setStationDuty(OperateStationGoal.StationDuty duty) { this.stationDuty = duty; }
    public SmeltInFurnaceGoal.SmeltJob getActiveSmeltJob() { return activeSmeltJob; }
    public void setActiveSmeltJob(SmeltInFurnaceGoal.SmeltJob job) { this.activeSmeltJob = job; }
    public ExpeditionGoal.ExpeditionState getExpedition() { return expedition; }
    public void setExpedition(ExpeditionGoal.ExpeditionState exp) { this.expedition = exp; }
    public int getToolUpgradeEpoch() { return toolUpgradeEpoch; }
    public void notifyToolUpgraded() { this.toolUpgradeEpoch++; }

    public void clearTask() {
        tasks.clear();
        activeTask = null;
        activeBuildJob = null;
        stationDuty = null;
        activeSmeltJob = null;
        expedition = null;
        clearGuide();
        this.activity = "闲着";
    }
    public List<String> taskLabels() {
        List<String> out = new ArrayList<>();
        for (Task t : tasks) out.add(t.label() + (t == activeTask ? " ·进行中" : ""));
        return out;
    }
    public String getActivity() { return activity; }
    public void setActivity(String a) { this.activity = a; }

    public int countItem(Item item) {
        int n = 0;
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (!s.isEmpty() && s.isOf(item)) n += s.getCount();
        }
        return n;
    }

    public ItemStack addToInventory(ItemStack stack) { return inventory.addStack(stack); }

    public int giveToOwner(Item item, int count) {
        PlayerEntity owner = getOwner();
        if (owner == null) return 0;
        int given = 0;
        for (int i = 0; i < inventory.size() && given < count; i++) {
            ItemStack s = inventory.getStack(i);
            if (s.isEmpty() || !s.isOf(item)) continue;
            int take = Math.min(s.getCount(), count - given);
            owner.giveItemStack(s.copyWithCount(take));
            s.decrement(take);
            if (s.isEmpty()) inventory.setStack(i, ItemStack.EMPTY);
            given += take;
        }
        return given;
    }

    @Override
    public void writeData(WriteView view) {
        super.writeData(view);
        if (ownerUuid != null) view.putString("Owner", ownerUuid.toString());
        view.putBoolean("Following", following);
        view.putBoolean("Combat", combatEnabled);
        view.putBoolean("Gather", gatherEnabled);
        view.putInt("Affection", affection);
        view.putInt("Energy", energy);
        view.putInt("SkillEnergy", skillEnergy);
        view.putInt("StarSigils", getStarSigils());
        if (!getCustomDisplayName().isBlank()) view.putString("CustomDisplayName", getCustomDisplayName());
        if (!getSyncedSkinF1().isBlank()) view.putString("SyncedSkinF1", getSyncedSkinF1());
        if (!getSyncedSkinF2().isBlank()) view.putString("SyncedSkinF2", getSyncedSkinF2());
        if (homePos != null) {
            view.putBoolean("HasHome", true);
            view.putInt("HomeX", homePos.getX()); view.putInt("HomeY", homePos.getY()); view.putInt("HomeZ", homePos.getZ());
        }
        if (garrisonPos != null) {
            view.putBoolean("HasGarrison", true);
            view.putInt("GarrisonX", garrisonPos.getX()); view.putInt("GarrisonY", garrisonPos.getY()); view.putInt("GarrisonZ", garrisonPos.getZ());
        }
        view.putString("Inv", serializeInventory());
        net.minecraft.util.collection.DefaultedList<ItemStack> accList =
            net.minecraft.util.collection.DefaultedList.ofSize(ACCESSORY_SIZE, ItemStack.EMPTY);
        for (int i = 0; i < ACCESSORY_SIZE; i++) accList.set(i, accessoryInventory.getStack(i));
        net.minecraft.inventory.Inventories.writeData(view.get("Accessories"), accList);
        view.putString("Needs", serializeNeeds());
        view.putBoolean("BlacklistInit", blacklistInitialized);
        view.putString("GatherBlacklist", serializeBlacklist());
        view.putString("Tasks", serializeTasks());
    }

    @Override
    public void readData(ReadView view) {
        super.readData(view);
        view.getOptionalString("Owner").ifPresent(s -> { try { ownerUuid = UUID.fromString(s); } catch (IllegalArgumentException ignored) {} });
        following = view.getBoolean("Following", following);
        combatEnabled = view.getBoolean("Combat", combatEnabled);
        gatherEnabled = view.getBoolean("Gather", gatherEnabled);
        affection = view.getInt("Affection", affection);
        setEnergy(view.getInt("Energy", 0));
        setSkillEnergy(view.getInt("SkillEnergy", 0));
        setStarSigils(view.getInt("StarSigils", 0));
        view.getOptionalString("CustomDisplayName").ifPresent(this::setCustomDisplayName);
        view.getOptionalString("SyncedSkinF1").ifPresent(this::setSyncedSkinF1);
        view.getOptionalString("SyncedSkinF2").ifPresent(this::setSyncedSkinF2);
        if (view.getBoolean("HasHome", false)) homePos = new BlockPos(view.getInt("HomeX", 0), view.getInt("HomeY", 0), view.getInt("HomeZ", 0));
        if (view.getBoolean("HasGarrison", false)) garrisonPos = new BlockPos(view.getInt("GarrisonX", 0), view.getInt("GarrisonY", 0), view.getInt("GarrisonZ", 0));
        view.getOptionalString("Inv").ifPresent(this::deserializeInventory);
        view.getOptionalReadView("Accessories").ifPresent(accView -> {
            net.minecraft.util.collection.DefaultedList<ItemStack> accList =
                net.minecraft.util.collection.DefaultedList.ofSize(ACCESSORY_SIZE, ItemStack.EMPTY);
            net.minecraft.inventory.Inventories.readData(accView, accList);
            accessoryInventory.clear();
            for (int i = 0; i < ACCESSORY_SIZE; i++) accessoryInventory.setStack(i, accList.get(i));
        });
        view.getOptionalString("Needs").ifPresent(this::deserializeNeeds);
        view.getOptionalString("GatherBlacklist").ifPresent(this::deserializeBlacklist);
        if (!view.getBoolean("BlacklistInit", false)) {
            seedDefaultGatherBlacklist();
        } else {
            blacklistInitialized = true;
        }
        view.getOptionalString("Tasks").ifPresent(this::deserializeTasks);
    }

    public String exportInventory() { return serializeInventory(); }
    public void importInventory(String data) { deserializeInventory(data); }

    public String exportAccessories() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < accessoryInventory.size(); i++) {
            ItemStack s = accessoryInventory.getStack(i);
            if (s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(';');
            sb.append(i).append('=').append(Registries.ITEM.getId(s.getItem())).append(' ').append(s.getCount());
        }
        return sb.toString();
    }

    public void importAccessories(String data) {
        accessoryInventory.clear();
        if (data == null || data.isBlank()) return;
        for (String part : data.split(";")) {
            int eq = part.indexOf('=');
            int slotIdx = -1;
            String itemPart = part.trim();
            if (eq > 0) {
                try { slotIdx = Integer.parseInt(part.substring(0, eq).trim()); } catch (NumberFormatException ignored) {}
                itemPart = part.substring(eq + 1).trim();
            }
            String[] kv = itemPart.split(" ");
            if (kv.length != 2) continue;
            Item item = Registries.ITEM.get(Identifier.tryParse(kv[0]));
            if (item == Items.AIR) continue;
            try {
                ItemStack st = new ItemStack(item, Math.max(1, Integer.parseInt(kv[1])));
                if (slotIdx >= 0 && slotIdx < ACCESSORY_SIZE) accessoryInventory.setStack(slotIdx, st);
                else accessoryInventory.addStack(st);
            } catch (NumberFormatException ignored) {}
        }
    }

    private String serializeInventory() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.getStack(i);
            if (s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(';');
            sb.append(Registries.ITEM.getId(s.getItem())).append(' ').append(s.getCount());
        }
        return sb.toString();
    }

    private void deserializeInventory(String data) {
        inventory.clear();
        if (data == null || data.isBlank()) return;
        for (String part : data.split(";")) {
            String[] kv = part.trim().split(" ");
            if (kv.length != 2) continue;
            Item item = Registries.ITEM.get(Identifier.tryParse(kv[0]));
            if (item == Items.AIR) continue;
            try { inventory.addStack(new ItemStack(item, Integer.parseInt(kv[1]))); } catch (NumberFormatException ignored) {}
        }
    }

    private String serializeNeeds() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Item, Integer> e : needs.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(Registries.ITEM.getId(e.getKey())).append(' ').append(e.getValue());
        }
        return sb.toString();
    }

    private void deserializeNeeds(String data) {
        needs.clear();
        if (data == null || data.isBlank()) return;
        for (String part : data.split(";")) {
            String[] kv = part.trim().split(" ");
            if (kv.length != 2) continue;
            Item item = Registries.ITEM.get(Identifier.tryParse(kv[0]));
            if (item == Items.AIR) continue;
            try { needs.put(item, Integer.parseInt(kv[1])); } catch (NumberFormatException ignored) {}
        }
    }

    private String serializeBlacklist() {
        StringBuilder sb = new StringBuilder();
        for (Item it : gatherBlacklist) {
            if (sb.length() > 0) sb.append(';');
            sb.append(Registries.ITEM.getId(it));
        }
        return sb.toString();
    }

    private void deserializeBlacklist(String data) {
        gatherBlacklist.clear();
        if (data == null || data.isBlank()) return;
        for (String part : data.split(";")) {
            Item item = Registries.ITEM.get(Identifier.tryParse(part.trim()));
            if (item != Items.AIR) gatherBlacklist.add(item);
        }
    }

    private String serializeTasks() {
        StringBuilder sb = new StringBuilder();
        for (Task t : tasks) {
            if (sb.length() > 0) sb.append(';');
            String token;
            if (t.item != null) token = Registries.ITEM.getId(t.item).toString();
            else if (t.param != null && !t.param.isBlank()) token = t.param.replace(' ', '_').replace(';', ',');
            else token = "-";
            sb.append(t.kind.name()).append(' ').append(token).append(' ').append(t.remaining);
        }
        return sb.toString();
    }

    private void deserializeTasks(String data) {
        tasks.clear(); activeTask = null;
        if (data == null || data.isBlank()) return;
        for (String part : data.split(";")) {
            String[] kv = part.trim().split(" ");
            if (kv.length != 3) continue;
            try {
                Task.Kind kind = Task.Kind.valueOf(kv[0]);
                int count = Integer.parseInt(kv[2]);
                String token = kv[1];
                Item item = ("-".equals(token) || kind != Task.Kind.OBTAIN) ? null : Registries.ITEM.get(Identifier.tryParse(token));
                Task t = switch (kind) {
                    case MINE -> Task.mine(count);
                    case CHOP -> Task.chop(count);
                    case HARVEST -> Task.harvest();
                    case OBTAIN -> (item == null || item == Items.AIR) ? null : Task.obtain(item, count);
                    case BUILD -> Task.build("-".equals(token) ? "cabin" : token, count);
                    case EXPLORE -> Task.explore("-".equals(token) ? "scout" : token, count);
                    case FISH -> Task.fish(count);
                    case FARM -> Task.farm();
                    case SMELT -> Task.smelt();
                    case GUARD -> Task.guard();
                    case FOLLOW -> Task.follow();
                };
                if (t != null) tasks.add(t);
            } catch (Exception ignored) {}
        }
    }

    @Override public boolean cannotDespawn() { return true; }
    @Override public boolean canImmediatelyDespawn(double distanceSquared) { return false; }

    @Override
    public Vec3d getVehicleAttachmentPos(Entity vehicle) {
        if (vehicle instanceof AbstractBoatEntity) return new Vec3d(0.0, 0.5, 0.0);
        return super.getVehicleAttachmentPos(vehicle);
    }

    public static final class Task {
        public enum Kind { OBTAIN, MINE, CHOP, HARVEST, BUILD, EXPLORE, FISH, FARM, SMELT, GUARD, FOLLOW }
        public final Kind kind;
        public final Item item;
        public final String param;
        public int remaining;

        private Task(Kind kind, Item item, String param, int remaining) {
            this.kind = kind;
            this.item = item;
            this.param = param == null ? "" : param;
            this.remaining = remaining;
        }
        public static Task mine(int count) { return new Task(Kind.MINE, null, "", Math.max(1, count)); }
        public static Task chop(int count) { return new Task(Kind.CHOP, null, "", Math.max(1, count)); }
        public static Task harvest() { return new Task(Kind.HARVEST, null, "", Integer.MAX_VALUE); }
        public static Task obtain(Item item, int count) { return new Task(Kind.OBTAIN, item, "", Math.max(1, count)); }
        public static Task build(String blueprint, int size) { return new Task(Kind.BUILD, null, blueprint == null || blueprint.isBlank() ? "cabin" : blueprint, Math.max(0, size)); }
        public static Task explore(String mode, int distance) { return new Task(Kind.EXPLORE, null, mode == null || mode.isBlank() ? "scout" : mode, Math.clamp(distance <= 0 ? 72 : distance, 24, 140)); }
        public static Task fish(int seconds) { return new Task(Kind.FISH, null, "", seconds <= 0 ? 60 : seconds); }
        public static Task farm() { return new Task(Kind.FARM, null, "", 1); }
        public static Task smelt() { return new Task(Kind.SMELT, null, "", 1); }
        public static Task guard() { return new Task(Kind.GUARD, null, "", 1); }
        public static Task follow() { return new Task(Kind.FOLLOW, null, "", 1); }

        public boolean isWorkGoalKind() {
            return kind == Kind.OBTAIN || kind == Kind.MINE || kind == Kind.CHOP || kind == Kind.HARVEST;
        }

        public String label() {
            return switch (kind) {
                case MINE -> "挖矿 ×" + remaining;
                case CHOP -> "砍树 ×" + remaining;
                case HARVEST -> "收庄稼";
                case OBTAIN -> "收集 " + WorkUtil.displayName(item) + " ×" + remaining;
                case BUILD -> "建造 " + (param.isBlank() ? "cabin" : param) + (remaining > 0 ? " (" + remaining + ")" : "");
                case EXPLORE -> ("raid".equalsIgnoreCase(param) ? "自主清剿" : ("roam".equalsIgnoreCase(param) ? "自由逛逛" : "前方探路")) + " " + remaining + "格";
                case FISH -> "钓鱼 " + remaining + "秒";
                case FARM -> "打理农田";
                case SMELT -> "熔炉烧炼";
                case GUARD -> "原地驻守";
                case FOLLOW -> "跟随同行";
            };
        }
    }
}
