package xyz.apollodorus.elara.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.PositionInterpolator;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import xyz.apollodorus.elara.combat.AbilityManager;
import xyz.apollodorus.elara.combat.AstralAbilities;
import xyz.apollodorus.elara.combat.ElaraCombatEngine;
import xyz.apollodorus.elara.combat.StarlightAbilities;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.projectile.StarBoltEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Independent, Untargetable Spring-Physics Floating Arcane Grimoire Summon ({@code elara:arcane_grimoire}):
 * <ul>
 *   <li><b>True World-Space Spring-Damper Inertia</b>: NEVER glued rigidly to Elara's shoulder — lags gracefully behind turns,
 *       banks softly into curves, and glides effortlessly to offensive strike anchors or right in front of her hands when reading!</li>
 *   <li><b>Enchanting-Table Style Book Dynamics</b>: smooth damped page-flipping ({@code pageAngle}/{@code flipTarget}) and
 *       automatic target-tracking rotation, paired with real 3D fluttering glowing pages ({@code 书页纷飞}) on the client!</li>
 *   <li><b>Form 1 (1 Grimoire)</b>: Elara's signature floating catalyst — swoops, orbits, and elevates dynamically to fire
 *       every Form 1 combo &amp; skill directly from its open pages!</li>
 *   <li><b>Form 2 (3–4 Autonomous Summons!)</b>: multiplies into a 3-book (4-book inside Astral Sanctuary!) autonomous combat
 *       fleet that is 100% untargetable, breaks formation to flank/orbit nearby enemies, flips pages furiously in a flurry of
 *       glowing rune pages, and unleashes staggered homing Starlight Bolts &amp; Sapphire-Gold Rune Beams!</li>
 * </ul>
 */
public class ArcaneGrimoireEntity extends Entity {
    public static final int MODE_IDLE               = 0;
    public static final int MODE_READING            = 1;
    public static final int MODE_CAST_STRIKE        = 2;
    public static final int MODE_AUTONOMOUS_HUNTER  = 3;
    public static final int MODE_HIDDEN             = 4;

    private static final TrackedData<Integer> OWNER_ENTITY_ID =
        DataTracker.registerData(ArcaneGrimoireEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> SLOT_INDEX =
        DataTracker.registerData(ArcaneGrimoireEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> FORM_TWO =
        DataTracker.registerData(ArcaneGrimoireEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> MODE =
        DataTracker.registerData(ArcaneGrimoireEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Float> OPEN_TARGET =
        DataTracker.registerData(ArcaneGrimoireEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Float> FLIP_SPEED =
        DataTracker.registerData(ArcaneGrimoireEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Float> FLURRY_INTENSITY =
        DataTracker.registerData(ArcaneGrimoireEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Float> LOOK_YAW_RAD =
        DataTracker.registerData(ArcaneGrimoireEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Float> LOOK_PITCH_DEG =
        DataTracker.registerData(ArcaneGrimoireEntity.class, TrackedDataHandlerRegistry.FLOAT);

    // Server-side per-Elara summon fleet registry
    private static final Map<UUID, List<ArcaneGrimoireEntity>> FLEETS = new ConcurrentHashMap<>();

    // ---- Server simulation state ----
    private UUID ownerElaraUuid;
    private ElaraEntity cachedOwner;
    private Vec3d simVel = Vec3d.ZERO;
    private float smoothedOwnerYawRad = 0.0f;
    private boolean yawInitialized = false;

    // Choreographed Form 1 / Form 2 strike command override
    private Vec3d commandAnchor = null;
    private long commandUntilTick = 0L;
    private UUID commandAimUuid = null;
    private float commandFlurry = 0.0f;
    private long flurryBoostUntilTick = 0L;

    // Autonomous Form 2 hunter combat cadence
    private int autoAttackCd = 12;
    private int autoVolleyCount = 0;

    // ---- Client-side silky Enchanting-Table animation state (read by ArcaneGrimoireEntityRenderer) ----
    private final PositionInterpolator interpolator = new PositionInterpolator(this, 3);
    public float pageAngle = 0.0f;
    public float prevPageAngle = 0.0f;
    public float flipTarget = 0.0f;
    public float flipVelocity = 0.0f;
    public float openness = 0.0f;
    public float prevOpenness = 0.0f;
    public float bookYawRad = 0.0f;
    public float prevBookYawRad = 0.0f;
    public float bookPitchDeg = 0.0f;
    public float prevBookPitchDeg = 0.0f;
    public float bankRollDeg = 0.0f;
    public float prevBankRollDeg = 0.0f;
    public float scaleAnim = 0.05f;
    public float prevScaleAnim = 0.05f;
    public float flurryVisual = 0.0f;
    public float prevFlurryVisual = 0.0f;
    private boolean clientAnimInit = false;

    public ArcaneGrimoireEntity(EntityType<?> type, World world) {
        super(type, world);
        this.noClip = true;
        this.setNoGravity(true);
    }

    public static ArcaneGrimoireEntity spawnFor(ServerWorld sw, ElaraEntity owner, int slotIndex, boolean formTwo) {
        ArcaneGrimoireEntity g = new ArcaneGrimoireEntity(ElaraEntities.ARCANE_GRIMOIRE, sw);
        g.ownerElaraUuid = owner.getUuid();
        g.cachedOwner = owner;
        g.setOwnerEntityId(owner.getId());
        g.setSlotIndex(slotIndex);
        g.setFormTwo(formTwo);
        g.autoAttackCd = 10 + slotIndex * 7;

        Vec3d spawnPos = computeDefaultAnchor(owner, slotIndex, formTwo, (float) Math.toRadians(owner.getYaw()), 0);
        g.setPosition(spawnPos.x, spawnPos.y, spawnPos.z);
        g.smoothedOwnerYawRad = (float) Math.toRadians(owner.getYaw());
        g.yawInitialized = true;
        sw.spawnEntity(g);

        // Delicate magical summon shimmer
        sw.spawnParticles(ParticleTypes.ENCHANT, spawnPos.x, spawnPos.y + 0.15, spawnPos.z, 10, 0.25, 0.25, 0.25, 0.35);
        sw.spawnParticles(new DustParticleEffect(formTwo ? AstralAbilities.STAR_GOLD : StarlightAbilities.ICE_BLUE, 1.15f),
            spawnPos.x, spawnPos.y, spawnPos.z, 8, 0.25, 0.25, 0.25, 0.02);
        return g;
    }

    // ==================== STATIC FLEET COORDINATOR ====================

    /** Keeps Elara's live independent Grimoire fleet in sync (1 in Form 1, 3–4 autonomous hunters in Form 2!). */
    public static void syncFleetFor(ServerWorld sw, ElaraEntity elara) {
        if (sw == null || elara == null) return;
        if (!elara.isAlive() || elara.isRemoved()) {
            dismissFleet(elara.getUuid());
            return;
        }
        List<ArcaneGrimoireEntity> fleet = FLEETS.computeIfAbsent(elara.getUuid(), k -> new ArrayList<>(4));
        // Prune dead / cross-dimension books
        Iterator<ArcaneGrimoireEntity> it = fleet.iterator();
        while (it.hasNext()) {
            ArcaneGrimoireEntity g = it.next();
            if (g == null || g.isRemoved() || g.getEntityWorld() != sw) {
                if (g != null && !g.isRemoved()) g.discard();
                it.remove();
            }
        }

        boolean formTwo = elara.isFormTwo();
        int desiredCount = formTwo ? 3 : 1;

        // Trim excess books gracefully when returning from Form 2 -> Form 1
        while (fleet.size() > desiredCount) {
            ArcaneGrimoireEntity extra = fleet.remove(fleet.size() - 1);
            if (extra != null && !extra.isRemoved()) {
                sw.spawnParticles(ParticleTypes.ENCHANT, extra.getX(), extra.getY(), extra.getZ(), 10, 0.3, 0.3, 0.3, 0.4);
                sw.spawnParticles(new DustParticleEffect(AstralAbilities.CYAN_GLOW, 1.1f), extra.getX(), extra.getY(), extra.getZ(), 8, 0.25, 0.25, 0.25, 0.02);
                extra.discard();
            }
        }

        // Spawn missing books
        while (fleet.size() < desiredCount) {
            int slot = fleet.size();
            fleet.add(spawnFor(sw, elara, slot, formTwo));
        }

        // Ensure slot index & form flag stay exact
        for (int i = 0; i < fleet.size(); i++) {
            ArcaneGrimoireEntity g = fleet.get(i);
            g.cachedOwner = elara;
            g.setOwnerEntityId(elara.getId());
            if (g.getSlotIndex() != i) g.setSlotIndex(i);
            if (g.isFormTwo() != formTwo) g.setFormTwo(formTwo);
        }
    }

    public static void dismissFleet(UUID elaraUuid) {
        if (elaraUuid == null) return;
        List<ArcaneGrimoireEntity> fleet = FLEETS.remove(elaraUuid);
        if (fleet != null) {
            for (ArcaneGrimoireEntity g : fleet) {
                if (g != null && !g.isRemoved()) g.discard();
            }
        }
    }

    public static void clearAllFleets() {
        for (List<ArcaneGrimoireEntity> fleet : FLEETS.values()) {
            for (ArcaneGrimoireEntity g : fleet) {
                if (g != null && !g.isRemoved()) g.discard();
            }
        }
        FLEETS.clear();
    }

    /** Returns the live world-space position of Elara's primary Grimoire (or a graceful fallback if spawning this tick). */
    public static Vec3d primaryPosOf(ElaraEntity elara) {
        if (elara == null) return Vec3d.ZERO;
        List<ArcaneGrimoireEntity> fleet = FLEETS.get(elara.getUuid());
        if (fleet != null && !fleet.isEmpty()) {
            ArcaneGrimoireEntity primary = fleet.get(0);
            if (primary != null && !primary.isRemoved() && primary.getEntityWorld() == elara.getEntityWorld()) {
                return primary.getEntityPos().add(0.0, 0.16, 0.0);
            }
        }
        return computeDefaultAnchor(elara, 0, elara.isFormTwo(), (float) Math.toRadians(elara.getYaw()), elara.age);
    }

    /** Commands Elara's primary Grimoire to swoop dynamically to a spell anchor &amp; flurry pages during Form 1 abilities! */
    public static void commandPrimary(ElaraEntity elara, Vec3d worldAnchor, LivingEntity aimTarget, int durationTicks, float flurry) {
        if (elara == null) return;
        List<ArcaneGrimoireEntity> fleet = FLEETS.get(elara.getUuid());
        if (fleet == null || fleet.isEmpty()) return;
        ArcaneGrimoireEntity primary = fleet.get(0);
        if (primary == null || primary.isRemoved()) return;
        long now = elara.getEntityWorld().getTime();
        primary.commandAnchor = worldAnchor;
        primary.commandUntilTick = now + Math.max(6, durationTicks);
        primary.commandAimUuid = aimTarget != null ? aimTarget.getUuid() : null;
        primary.commandFlurry = MathHelper.clamp(flurry, 0.25f, 1.0f);
    }

    /** Surges page-flurry intensity across ALL active Form 2 Grimoires during high-impact abilities! */
    public static void surgeFleetFlurry(ElaraEntity elara, int durationTicks) {
        if (elara == null) return;
        List<ArcaneGrimoireEntity> fleet = FLEETS.get(elara.getUuid());
        if (fleet == null) return;
        long until = elara.getEntityWorld().getTime() + Math.max(8, durationTicks);
        for (ArcaneGrimoireEntity g : fleet) {
            if (g != null && !g.isRemoved()) {
                g.flurryBoostUntilTick = Math.max(g.flurryBoostUntilTick, until);
            }
        }
    }

    // ==================== ENTITY DATA TRACKING & UNTARGETABLE CONTRACT ====================

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(OWNER_ENTITY_ID, -1);
        builder.add(SLOT_INDEX, 0);
        builder.add(FORM_TWO, false);
        builder.add(MODE, MODE_IDLE);
        builder.add(OPEN_TARGET, 0.65f);
        builder.add(FLIP_SPEED, 0.12f);
        builder.add(FLURRY_INTENSITY, 0.15f);
        builder.add(LOOK_YAW_RAD, 0.0f);
        builder.add(LOOK_PITCH_DEG, 0.0f);
    }

    public int getOwnerEntityId() { return this.getDataTracker().get(OWNER_ENTITY_ID); }
    public void setOwnerEntityId(int id) { this.getDataTracker().set(OWNER_ENTITY_ID, id); }
    public int getSlotIndex() { return this.getDataTracker().get(SLOT_INDEX); }
    public void setSlotIndex(int s) { this.getDataTracker().set(SLOT_INDEX, s); }
    public boolean isFormTwo() { return this.getDataTracker().get(FORM_TWO); }
    public void setFormTwo(boolean v) { this.getDataTracker().set(FORM_TWO, v); }
    public int getMode() { return this.getDataTracker().get(MODE); }
    public void setMode(int m) { this.getDataTracker().set(MODE, m); }
    public float getOpenTarget() { return this.getDataTracker().get(OPEN_TARGET); }
    public void setOpenTarget(float v) { this.getDataTracker().set(OPEN_TARGET, v); }
    public float getFlipSpeed() { return this.getDataTracker().get(FLIP_SPEED); }
    public void setFlipSpeed(float v) { this.getDataTracker().set(FLIP_SPEED, v); }
    public float getFlurryIntensity() { return this.getDataTracker().get(FLURRY_INTENSITY); }
    public void setFlurryIntensity(float v) { this.getDataTracker().set(FLURRY_INTENSITY, v); }
    public float getLookYawRad() { return this.getDataTracker().get(LOOK_YAW_RAD); }
    public void setLookYawRad(float rad) { this.getDataTracker().set(LOOK_YAW_RAD, rad); }
    public float getLookPitchDeg() { return this.getDataTracker().get(LOOK_PITCH_DEG); }
    public void setLookPitchDeg(float deg) { this.getDataTracker().set(LOOK_PITCH_DEG, deg); }

    @Override public boolean canHit() { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean isInvulnerable() { return true; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean collidesWith(Entity other) { return false; }
    @Override public boolean shouldSave() { return false; }
    @Override public boolean isFireImmune() { return true; }
    @Override public PositionInterpolator getInterpolator() { return this.interpolator; }
    @Override public boolean damage(ServerWorld world, DamageSource source, float amount) { return false; }
    @Override protected void readCustomData(ReadView view) {}
    @Override protected void writeCustomData(WriteView view) {}

    // ==================== TICK: SERVER PHYSICS + AUTONOMOUS COMBAT + CLIENT ENCHANTING-TABLE ANIM ====================

    @Override
    public void tick() {
        super.tick();
        if (this.getEntityWorld() instanceof ServerWorld sw) {
            tickServer(sw);
        } else {
            tickClientAnim();
        }
    }

    /** Silky 60/144fps client-side Enchanting-Table spring page-flip, smooth rotation, and velocity banking! */
    private void tickClientAnim() {
        this.interpolator.tick();
        if (!clientAnimInit) {
            clientAnimInit = true;
            this.bookYawRad = getLookYawRad();
            this.prevBookYawRad = this.bookYawRad;
            this.bookPitchDeg = getLookPitchDeg();
            this.prevBookPitchDeg = this.bookPitchDeg;
            this.openness = getOpenTarget();
            this.prevOpenness = this.openness;
            this.scaleAnim = 0.08f;
            this.prevScaleAnim = 0.08f;
        }

        this.prevPageAngle = this.pageAngle;
        this.prevOpenness = this.openness;
        this.prevBookYawRad = this.bookYawRad;
        this.prevBookPitchDeg = this.bookPitchDeg;
        this.prevBankRollDeg = this.bankRollDeg;
        this.prevScaleAnim = this.scaleAnim;
        this.prevFlurryVisual = this.flurryVisual;

        boolean hidden = getMode() == MODE_HIDDEN;
        float targetScale = hidden ? 0.0f : (isFormTwo() ? 1.02f : 0.86f);
        this.scaleAnim += (targetScale - this.scaleAnim) * 0.22f;

        float targetOpen = hidden ? 0.0f : getOpenTarget();
        this.openness += (targetOpen - this.openness) * 0.18f;

        float targetFlurry = hidden ? 0.0f : getFlurryIntensity();
        this.flurryVisual += (targetFlurry - this.flurryVisual) * 0.15f;

        // Exact Enchanting-Table damped harmonic page-flip physics!
        float spd = getFlipSpeed();
        if (spd > 0.26f) {
            // Active combat casting / Form 2 assault: brisk continuous enchanting-table page cascade!
            this.flipTarget += spd * 0.24f;
        } else if (this.openness > 0.35f && this.random.nextInt(Math.max(10, (int) (46 - spd * 110))) == 0) {
            this.flipTarget += (this.random.nextInt(4) - this.random.nextInt(4)) * 0.5f + 1.0f;
        }
        float diff = MathHelper.clamp((this.flipTarget - this.pageAngle) * 0.42f, -0.35f, 0.35f);
        this.flipVelocity += (diff - this.flipVelocity) * 0.84f;
        this.pageAngle += this.flipVelocity;

        // Smooth shortest-arc yaw & pitch tracking
        float yawErr = wrapRadians(getLookYawRad() - this.bookYawRad);
        this.bookYawRad += yawErr * 0.24f;
        this.bookPitchDeg += (getLookPitchDeg() - this.bookPitchDeg) * 0.22f;

        // Subtle dynamic velocity banking roll (disabled during calm MODE_READING so the book never wobbles!)
        float desiredBank = 0.0f;
        if (getMode() != MODE_READING) {
            double dx = this.getX() - this.lastX;
            double dz = this.getZ() - this.lastZ;
            double lateral = -Math.sin(this.bookYawRad) * dx + Math.cos(this.bookYawRad) * dz;
            desiredBank = MathHelper.clamp((float) (lateral * 52.0), -22.0f, 22.0f);
        }
        this.bankRollDeg += (desiredBank - this.bankRollDeg) * 0.22f;
    }

    private void tickServer(ServerWorld sw) {
        ElaraEntity owner = resolveOwner(sw);
        if (owner == null || !owner.isAlive() || owner.isRemoved() || owner.getEntityWorld() != sw) {
            this.discard();
            return;
        }
        if (this.squaredDistanceTo(owner) > 48.0 * 48.0) {
            Vec3d snap = computeDefaultAnchor(owner, getSlotIndex(), owner.isFormTwo(), smoothedOwnerYawRad, this.age);
            this.setPosition(snap.x, snap.y, snap.z);
            this.simVel = Vec3d.ZERO;
        }

        long now = sw.getTime();
        int slot = getSlotIndex();
        boolean formTwo = owner.isFormTwo();
        setFormTwo(formTwo);

        // Smoothly lag owner's facing direction so idle float swings naturally behind turns instead of snapping!
        float ownerYawRad = (float) Math.toRadians(owner.getYaw());
        if (!yawInitialized) {
            smoothedOwnerYawRad = ownerYawRad;
            yawInitialized = true;
        } else {
            smoothedOwnerYawRad += wrapRadians(ownerYawRad - smoothedOwnerYawRad) * 0.10f;
        }

        // Hide smoothly during intimate 2077 close-up scenes / sleeping so it never photobombs!
        if (!formTwo && shouldHideForIntimate(owner)) {
            setMode(MODE_HIDDEN);
            setOpenTarget(0.0f);
            setFlipSpeed(0.05f);
            setFlurryIntensity(0.0f);
            Vec3d park = owner.getEntityPos().add(0, 1.2, 0);
            stepSpringPhysics(park, 0.14, 0.70, 0.65);
            return;
        }

        // =========================================================================
        // FORM 2 AUTONOMOUS MULTI-GRIMOIRE SUMMON FLEET (3–4 Independent Hunters!)
        // =========================================================================
        if (formTwo) {
            LivingEntity huntTarget = pickForm2Target(sw, owner, slot);
            boolean boosted = now < flurryBoostUntilTick;
            if (huntTarget != null && owner.isCombatEnabled()) {
                setMode(MODE_AUTONOMOUS_HUNTER);
                setOpenTarget(1.18f);
                setFlipSpeed(boosted ? 1.45f : 1.08f);
                setFlurryIntensity(boosted ? 1.0f : 0.85f);

                // Elevated flanking orbit around the locked hostile target!
                double orbitAng = (now * 0.068) + slot * (Math.PI * 2.0 / 3.0) + (slot == 3 ? 0.55 : 0.0);
                double orbitR = 3.1 + (slot % 2) * 0.75;
                double orbitY = huntTarget.getEyeY() + 0.85 + (slot % 2) * 0.65 + Math.sin(now * 0.11 + slot * 1.7) * 0.28;
                Vec3d desired = new Vec3d(
                    huntTarget.getX() + Math.cos(orbitAng) * orbitR,
                    orbitY,
                    huntTarget.getZ() + Math.sin(orbitAng) * orbitR
                );
                stepSpringPhysics(desired, 0.17, 0.72, 1.15);

                Vec3d aimPt = huntTarget.getEntityPos().add(0, huntTarget.getHeight() * 0.55, 0);
                aimBookAt(aimPt);

                // Ambient enchanted runes & fluttering trail around the hunting grimoire
                if ((now + slot) % 3 == 0) {
                    sw.spawnParticles(ParticleTypes.ENCHANT, getX(), getY() + 0.2, getZ(), 2, 0.25, 0.22, 0.25, 0.35);
                    sw.spawnParticles(new DustParticleEffect((slot & 1) == 0 ? AstralAbilities.STAR_GOLD : AstralAbilities.CYAN_GLOW, 0.85f),
                        getX(), getY() + 0.1, getZ(), 1, 0.18, 0.15, 0.18, 0.0);
                }

                // Autonomous staggered attack fire!
                if (--autoAttackCd <= 0) {
                    autoAttackCd = 24 + this.random.nextInt(9);
                    fireForm2AutonomousVolley(sw, owner, huntTarget);
                }
            } else {
                // Regal Form 2 Wing-Halo formation floating with genuine spring inertia around Elara!
                setMode(MODE_IDLE);
                setOpenTarget(0.95f);
                setFlipSpeed(boosted ? 1.0f : 0.32f);
                setFlurryIntensity(boosted ? 0.90f : 0.42f);
                Vec3d anchor = computeDefaultAnchor(owner, slot, true, smoothedOwnerYawRad, now);
                stepSpringPhysics(anchor, 0.13, 0.72, 0.95);
                // Face forward along Elara's look direction (or gently toward nearby owner!)
                Vec3d fwdLook = owner.getEyePos().add(owner.getRotationVector().multiply(6.0));
                aimBookAt(fwdLook);
                if ((now + slot * 2) % 6 == 0) {
                    sw.spawnParticles(ParticleTypes.ENCHANT, getX(), getY() + 0.2, getZ(), 1, 0.2, 0.15, 0.2, 0.25);
                }
            }
            return;
        }

        // =========================================================================
        // FORM 1 INDEPENDENT SPRING-PHYSICS FLOATING GRIMOIRE (Slot 0)
        // =========================================================================
        if (commandAnchor != null && now <= commandUntilTick) {
            setMode(MODE_CAST_STRIKE);
            setOpenTarget(1.14f);
            setFlipSpeed(0.82f);
            setFlurryIntensity(Math.max(0.65f, commandFlurry));
            stepSpringPhysics(commandAnchor, 0.26, 0.68, 1.35);

            Vec3d aimPt = null;
            if (commandAimUuid != null) {
                Entity aimE = sw.getEntity(commandAimUuid);
                if (aimE != null && aimE.isAlive()) {
                    aimPt = aimE.getEntityPos().add(0, aimE.getHeight() * 0.52, 0);
                }
            }
            if (aimPt == null && owner.getTarget() != null && owner.getTarget().isAlive()) {
                LivingEntity t = owner.getTarget();
                aimPt = t.getEntityPos().add(0, t.getHeight() * 0.52, 0);
            }
            if (aimPt != null) aimBookAt(aimPt);
            if (now % 2 == 0) {
                sw.spawnParticles(ParticleTypes.ENCHANT, getX(), getY() + 0.15, getZ(), 2, 0.22, 0.18, 0.22, 0.3);
            }
            return;
        }
        commandAnchor = null;

        // Reading leisure animation (both standing/bench casual reading AND duck-sitting on the bed reading!):
        // Strictly anchored to owner.bodyYaw (NEVER jittering head yaw!) so the open pages stay dead-center in front of her eyes!
        int ownerAnim = owner.getAnimId();
        boolean isReadingNow = ownerAnim == ElaraEntity.ANIM_IDLE_BOOK_READ
            || ownerAnim == ElaraEntity.ANIM_IDLE_READ_TURN
            || ownerAnim == ElaraEntity.ANIM_BED_DUCK_SIT_READ;
        if (isReadingNow) {
            setMode(MODE_READING);
            setOpenTarget(1.04f);
            setFlipSpeed(0.20f);
            setFlurryIntensity(0.14f);
            int posture = owner.getIdlePosture();
            double fwdDist = (posture == ElaraEntity.POSTURE_BED_DUCK_SIT) ? 0.58
                : (posture == ElaraEntity.POSTURE_BENCH_SIT ? 0.62 : 0.66);
            double yBase = (posture == ElaraEntity.POSTURE_BED_DUCK_SIT) ? 0.54
                : (posture == ElaraEntity.POSTURE_BENCH_SIT ? 0.68 : 1.02);
            double eyeY = (posture == ElaraEntity.POSTURE_BED_DUCK_SIT) ? 1.12
                : (posture == ElaraEntity.POSTURE_BENCH_SIT ? 1.22 : 1.60);
            Vec3d fwd = Vec3d.fromPolar(0.0f, owner.bodyYaw).normalize();
            Vec3d readPos = owner.getEntityPos().add(fwd.multiply(fwdDist)).add(0.0, yBase + Math.sin(now * 0.07) * 0.02, 0.0);
            stepSpringPhysics(readPos, 0.24, 0.60, 0.45);
            aimBookAt(owner.getEntityPos().add(0.0, eyeY, 0.0));
            if (now % 14 == 0) {
                sw.spawnParticles(ParticleTypes.ENCHANT, getX(), getY() + 0.14, getZ(), 1, 0.14, 0.10, 0.14, 0.12);
            }
            return;
        }

        // Default Form 1 graceful independent inertial hover!
        boolean inCombat = owner.getTarget() != null && owner.getTarget().isAlive();
        setMode(inCombat ? MODE_CAST_STRIKE : MODE_IDLE);
        setOpenTarget(inCombat ? 1.02f : 0.74f);
        setFlipSpeed(inCombat ? 0.55f : 0.14f);
        setFlurryIntensity(inCombat ? 0.52f : 0.16f);

        Vec3d anchor = computeDefaultAnchor(owner, 0, false, smoothedOwnerYawRad, now);
        // True spring-damper inertia (smooth natural trailing lag & gentle buoyant settling!)
        stepSpringPhysics(anchor, inCombat ? 0.16 : 0.11, 0.72, inCombat ? 1.05 : 0.85);

        if (inCombat) {
            LivingEntity t = owner.getTarget();
            aimBookAt(t.getEntityPos().add(0, t.getHeight() * 0.55, 0));
        } else {
            // Enchanting-table charm: when owner is standing still nearby, gently turns its open pages toward the player or Elara's gaze!
            Entity playerOwner = owner.getOwner();
            if (playerOwner != null && this.squaredDistanceTo(playerOwner) < 20.0 && owner.getVelocity().horizontalLengthSquared() < 0.005) {
                aimBookAt(playerOwner.getEyePos());
            } else {
                Vec3d ahead = owner.getEyePos().add(Vec3d.fromPolar(0.0f, owner.getYaw()).multiply(4.0));
                aimBookAt(ahead);
            }
        }
    }

    /** True second-order spring-damper integration in world space so motion has silky weightless inertia! */
    private void stepSpringPhysics(Vec3d targetPos, double stiffness, double damping, double maxSpeed) {
        Vec3d pos = this.getEntityPos();
        Vec3d error = targetPos.subtract(pos);
        // Spring force pulling smoothly toward anchor + velocity damping
        Vec3d accel = error.multiply(stiffness);
        simVel = simVel.add(accel).multiply(damping);
        double spd = simVel.length();
        if (spd > maxSpeed) {
            simVel = simVel.multiply(maxSpeed / spd);
        }
        Vec3d next = pos.add(simVel);
        this.setPosition(next.x, next.y, next.z);
        this.setVelocity(simVel);
        this.velocityDirty = true;
    }

    private void aimBookAt(Vec3d targetPt) {
        double dx = targetPt.x - this.getX();
        double dy = targetPt.y - (this.getY() + 0.18);
        double dz = targetPt.z - this.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        if (horiz > 1e-4) {
            // Exact EnchantingTableBlockEntity convention: atan2(dz, dx)
            setLookYawRad((float) Math.atan2(dz, dx));
            setLookPitchDeg(MathHelper.clamp((float) Math.toDegrees(Math.atan2(dy, horiz)), -42.0f, 42.0f));
        }
    }

    /** Autonomous Form 2 Grimoire attack volley: alternates homing Astral Bolts and razor Sapphire-Gold Rune Beams! */
    private void fireForm2AutonomousVolley(ServerWorld sw, ElaraEntity owner, LivingEntity target) {
        if (!target.isAlive()) return;
        autoVolleyCount++;
        Vec3d origin = this.getEntityPos().add(0.0, 0.16, 0.0);
        Vec3d hitPt = target.getEntityPos().add(0.0, target.getHeight() * 0.52, 0.0);
        int slot = getSlotIndex();

        // Crisp mini rune burst right in front of the open flipping pages!
        sw.spawnParticles(ParticleTypes.ENCHANT, origin.x, origin.y + 0.1, origin.z, 8, 0.28, 0.22, 0.28, 0.45);
        sw.spawnParticles(new DustParticleEffect(AstralAbilities.STAR_GOLD, 1.1f), origin.x, origin.y, origin.z, 6, 0.22, 0.18, 0.22, 0.02);

        if (autoVolleyCount % 3 == 0) {
            // Every 3rd volley: piercing Sapphire-Gold Rune-Page Beam straight from the book!
            int col = (slot % 2 == 0) ? AstralAbilities.STAR_GOLD : AstralAbilities.CYAN_GLOW;
            StarlightAbilities.drawStarBeam(sw, origin, hitPt, col);
            sw.spawnParticles(new DustParticleEffect(AstralAbilities.COSMIC_BLACK, 1.25f), hitPt.x, hitPt.y, hitPt.z, 6, 0.25, 0.25, 0.25, 0.02);
            sw.spawnParticles(ParticleTypes.END_ROD, hitPt.x, hitPt.y, hitPt.z, 5, 0.22, 0.22, 0.22, 0.05);
            ElaraCombatEngine.dealAbilityDamage(sw, owner, target, 0.56f, null);
            ElaraCombatEngine.playSfx(sw, origin.x, origin.y, origin.z,
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.55f, 1.75f + slot * 0.08f);
        } else {
            // Homing Golden-Sapphire Starlight Bolt launched directly out of this Grimoire!
            StarBoltEntity bolt = new StarBoltEntity(sw, owner);
            float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 0.46);
            bolt.configure(dmg, false, true);
            bolt.setHoming(target, Math.max(0.22, ConfigManager.get().behavior.starBoltHoming));
            bolt.setPosition(origin.x, origin.y, origin.z);
            Vec3d d = hitPt.subtract(origin);
            bolt.setVelocity(d.x, d.y, d.z, 1.95f, 1.5f);
            sw.spawnEntity(bolt);
            ElaraCombatEngine.playSfx(sw, origin.x, origin.y, origin.z,
                SoundEvents.ITEM_BOOK_PAGE_TURN, SoundCategory.PLAYERS, 0.65f, 1.45f + slot * 0.1f);
        }
        owner.gainSkillEnergy(1);
    }

    /** Distributes Form 2 Grimoire targets across nearby hostiles so the autonomous fleet covers flanks &amp; crowds! */
    private LivingEntity pickForm2Target(ServerWorld sw, ElaraEntity owner, int slot) {
        LivingEntity primary = owner.getTarget();
        if (slot == 0 && primary != null && primary.isAlive() && primary.squaredDistanceTo(owner) <= 26.0 * 26.0) {
            return primary;
        }
        List<Entity> mobs = sw.getOtherEntities(owner, Box.of(owner.getEntityPos(), 40.0, 20.0, 40.0),
            e -> e instanceof HostileEntity h && h.isAlive() && h.squaredDistanceTo(owner) <= 22.0 * 22.0);
        if (mobs.isEmpty()) {
            return (primary != null && primary.isAlive() && primary.squaredDistanceTo(owner) <= 26.0 * 26.0) ? primary : null;
        }
        mobs.sort(Comparator.comparingDouble(e -> e.squaredDistanceTo(owner)));
        // Distribute slots across distinct enemies when surrounded, or focus-fire on single boss/target!
        int pickIdx = Math.min(slot, mobs.size() - 1);
        if (slot == 0 && primary != null && primary.isAlive()) return primary;
        return (LivingEntity) mobs.get(pickIdx);
    }

    private static Vec3d computeDefaultAnchor(ElaraEntity owner, int slot, boolean formTwo, float yawRad, long time) {
        // World forward vector from lagged yawRad (MC yaw: 0 = +Z, 90 = -X)
        double fwdX = -Math.sin(yawRad);
        double fwdZ =  Math.cos(yawRad);
        // Right vector = (-fwdZ, 0, fwdX)
        double rightX = -fwdZ;
        double rightZ =  fwdX;

        double bob = Math.sin(time * 0.085 + slot * 1.9) * 0.15;
        double sway = Math.cos(time * 0.055 + slot * 1.3) * 0.12;

        if (!formTwo) {
            // Form 1: floats independently slightly behind-right with a serene figure-8 drift (NOT glued to shoulder!)
            double ox = rightX * (1.05 + sway) - fwdX * (0.48 - sway * 0.4);
            double oz = rightZ * (1.05 + sway) - fwdZ * (0.48 - sway * 0.4);
            double oy = owner.getEyeY() + 0.10 + bob;
            return new Vec3d(owner.getX() + ox, oy, owner.getZ() + oz);
        }

        // Form 2: Regal Multi-Grimoire Arcane Halo (3 books normally, 4th joins during Domain!)
        return switch (slot) {
            case 0 -> new Vec3d(
                owner.getX() + rightX * (1.65 + sway) - fwdX * 0.55,
                owner.getEyeY() + 0.55 + bob,
                owner.getZ() + rightZ * (1.65 + sway) - fwdZ * 0.55
            );
            case 1 -> new Vec3d(
                owner.getX() - rightX * (1.65 + sway) - fwdX * 0.55,
                owner.getEyeY() + 0.55 - bob,
                owner.getZ() - rightZ * (1.65 + sway) - fwdZ * 0.55
            );
            case 2 -> new Vec3d(
                owner.getX() - fwdX * (0.95 + sway * 0.5) + rightX * (sway * 0.6),
                owner.getEyeY() + 1.32 + Math.sin(time * 0.095 + 1.0) * 0.14,
                owner.getZ() - fwdZ * (0.95 + sway * 0.5) + rightZ * (sway * 0.6)
            );
            default -> new Vec3d(
                owner.getX() - fwdX * 1.40 - rightX * (sway * 0.9),
                owner.getEyeY() + 0.05 + Math.cos(time * 0.09) * 0.16,
                owner.getZ() - fwdZ * 1.40 - rightZ * (sway * 0.9)
            );
        };
    }

    private static boolean shouldHideForIntimate(ElaraEntity owner) {
        if (owner.isSleeping() || owner.isCuddleSleeping()) return true;
        int anim = owner.getAnimId();
        return anim == ElaraEntity.ANIM_UNDERWATER_KISS
            || anim == ElaraEntity.ANIM_GOODNIGHT_KISS
            || anim == ElaraEntity.ANIM_SLEEP_CUDDLE
            || anim == ElaraEntity.ANIM_OFFER_HAND
            || anim == ElaraEntity.ANIM_HOLD_HAND_WALK
            || anim == ElaraEntity.ANIM_SHY_BLUSH
            || anim == ElaraEntity.ANIM_RESCUE_CATCH
            || anim == ElaraEntity.ANIM_GAZE_PULL_KISS
            || anim == ElaraEntity.ANIM_GAZE_HUG
            || anim == ElaraEntity.ANIM_GAZE_HEADPAT_ASK
            || anim == ElaraEntity.ANIM_HEADPAT_HAPPY
            || anim == ElaraEntity.ANIM_GAZE_DUST_BRUSH
            || anim == ElaraEntity.ANIM_GAZE_WHISPER
            || anim == ElaraEntity.ANIM_LAP_NESTLE
            || anim == ElaraEntity.ANIM_LAP_HEADPAT
            || anim == ElaraEntity.ANIM_LAP_TICKLE
            || anim == ElaraEntity.ANIM_BEHIND_POKE_STARTLE
            || anim == ElaraEntity.ANIM_BEHIND_HUG_SHY
            || anim == ElaraEntity.ANIM_FEED_CARE
            || anim == ElaraEntity.ANIM_BED_DUCK_SIT
            || anim == ElaraEntity.ANIM_BED_DUCK_SIT_POKE
            || anim == ElaraEntity.ANIM_DAY_NAP_TUCK
            || anim == ElaraEntity.ANIM_WARM_HANDS
            || anim == ElaraEntity.ANIM_WINDOW_GAZE
            || anim == ElaraEntity.ANIM_SMELL_FLOWER;
    }

    private ElaraEntity resolveOwner(ServerWorld sw) {
        if (cachedOwner != null && !cachedOwner.isRemoved() && cachedOwner.getEntityWorld() == sw) {
            return cachedOwner;
        }
        if (ownerElaraUuid != null) {
            Entity e = sw.getEntity(ownerElaraUuid);
            if (e instanceof ElaraEntity comp) {
                cachedOwner = comp;
                return comp;
            }
        }
        int id = getOwnerEntityId();
        if (id >= 0) {
            Entity e = sw.getEntityById(id);
            if (e instanceof ElaraEntity comp) {
                cachedOwner = comp;
                ownerElaraUuid = comp.getUuid();
                return comp;
            }
        }
        return null;
    }

    private static float wrapRadians(float rad) {
        while (rad >= (float) Math.PI) rad -= (float) (Math.PI * 2.0);
        while (rad < -(float) Math.PI) rad += (float) (Math.PI * 2.0);
        return rad;
    }
}
