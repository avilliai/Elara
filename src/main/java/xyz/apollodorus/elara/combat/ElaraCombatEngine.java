package xyz.apollodorus.elara.combat;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.ItemAppraiser;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.modpack.AccessoryBridge;
import xyz.apollodorus.elara.net.VfxEventPayload;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Elara's Dual-Form Celestial Combat Engine (pure Ice-Blue, Star-Gold, Sapphire &amp; Cosmic-Black aesthetics!):
 * <ul>
 *   <li><b>Form 1 (优雅法师)</b>: smart 3-skill caster selector — 星纱斥力 (staff-plant knockback), 星缚失重 (Zero-G), 星潮聚引 (continuous pull);</li>
 *   <li><b>Form 2 (暴力输出)</b>: smart 5-skill sovereign selector — 星穹华尔兹 (Form 2 exclusive wide AoE), 失重星刑, 星渊聚爆, 天陨星落 (falling explosive Meteor Blocks), 奥义·星河审判;</li>
 *   <li>Probabilistic Blink Dodge + Flank Counter (Form 1: 20% / Form 2: 40% + accessory evasion);</li>
 *   <li>Form 2 Aerial Star-Step with Waystone Beacon Telegraph;</li>
 *   <li>Full Weapon + Enchantment + Modded Accessory ({@link AccessoryBridge}) damage, crit, lifesteal, on-hit &amp; energy scaling.</li>
 * </ul>
 */
public final class ElaraCombatEngine {
    private ElaraCombatEngine() {}

    private static final Map<UUID, Long> LAST_DODGE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_SKILL = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_DASH  = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_INTERCEPT = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_INTRO_SKILL = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> SKILL_ROTATION = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> ASCENSION_GRACE_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> TELEPORT_WINDUP_UNTIL = new ConcurrentHashMap<>();

    /** Optional per-entity combat telemetry listener used by {@link BossBenchmarkRunner} (zero overhead when idle). */
    public interface CombatTelemetry {
        void onHit(double rawDamage, double actualDamage, boolean isCrit);
        void onDodge();
        void onSkillCast();
    }
    private static final Map<UUID, CombatTelemetry> TELEMETRY = new ConcurrentHashMap<>();

    public static void setTelemetry(UUID entityId, CombatTelemetry telemetry) {
        if (entityId == null) return;
        if (telemetry == null) TELEMETRY.remove(entityId);
        else TELEMETRY.put(entityId, telemetry);
    }

    public static void markFormTwoAscensionGrace(ElaraEntity elara, long now, long durationTicks) {
        if (elara != null) ASCENSION_GRACE_UNTIL.put(elara.getUuid(), now + Math.max(10L, durationTicks));
    }

    public static boolean isTeleportWindingUp(ElaraEntity elara, long now) {
        return elara != null && now < TELEPORT_WINDUP_UNTIL.getOrDefault(elara.getUuid(), 0L);
    }

    /** Plays an Elara ability/combat/interaction sound scaled by independent {@code behavior.sfxVolume} (0..2). */
    public static void playSfx(ServerWorld sw, double x, double y, double z,
                               SoundEvent sound, SoundCategory category, float baseVolume, float pitch) {
        if (sw == null || sound == null) return;
        double scale = ConfigManager.get().behavior.sfxVolume;
        if (scale <= 0.001) return;
        float vol = (float) Math.max(0.0, Math.min(4.0, baseVolume * scale));
        if (vol > 0.001f) {
            sw.playSound(null, x, y, z, sound, category, vol, pitch);
        }
    }

    /**
     * Probabilistic Blink Dodge + Counter:
     * <ul>
     *   <li><b>Form 2</b>: 40% (+ accessory evasion) ->「星影瞬闪」blinks to the attacker's flank/rear and slashes with a crisp Gold-Cyan-Obsidian riposte!</li>
     *   <li><b>Form 1</b>: 20% (+ accessory evasion) -> agile sidestep + Ice-Blue Starlight Riposte beam!</li>
     * </ul>
     */
    public static boolean tryCelestialDodge(ElaraEntity elara, LivingEntity attacker) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return false;
        long now = sw.getTime();
        var b = ConfigManager.get().behavior;
        boolean formTwo = elara.isFormTwo();
        long cd = formTwo ? 28L : 75L;
        if (now - LAST_DODGE.getOrDefault(elara.getUuid(), 0L) < cd) return false;

        AccessoryBridge.AccessoryCombatStats accStats = AccessoryBridge.statsOf(elara);
        float chance = (float) Math.min(0.75, (formTwo ? b.form2DodgeChance : b.form1DodgeChance) + accStats.dodgeBonus);
        if (elara.getRandom().nextFloat() >= chance) return false;

        Vec3d origin = elara.getEntityPos();
        Vec3d dest = null;

        if (formTwo && attacker != null && attacker.isAlive() && elara.squaredDistanceTo(attacker) <= 144.0) {
            Vec3d toAttacker = attacker.getEntityPos().subtract(origin).multiply(1.0, 0.0, 1.0);
            if (toAttacker.lengthSquared() > 1e-3) {
                Vec3d fwd = toAttacker.normalize();
                Vec3d side = new Vec3d(-fwd.z, 0, fwd.x).normalize();
                double flip = elara.getRandom().nextBoolean() ? 1.0 : -1.0;
                Vec3d[] preferredFlanks = {
                    attacker.getEntityPos().add(fwd.multiply(2.8)).add(side.multiply(flip * 1.4)).add(0, 1.1, 0),
                    attacker.getEntityPos().add(side.multiply(flip * 3.4)).add(0, 0.9, 0),
                    attacker.getEntityPos().add(side.multiply(-flip * 3.4)).add(0, 0.9, 0)
                };
                for (Vec3d cand : preferredFlanks) {
                    if (sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(cand))) {
                        dest = cand;
                        break;
                    }
                }
            }
        }

        if (dest == null) {
            Vec3d away = attacker != null
                ? origin.subtract(attacker.getEntityPos()).multiply(1.0, 0.0, 1.0)
                : elara.getRotationVector().negate().multiply(1.0, 0.0, 1.0);
            if (away.lengthSquared() < 1e-3) away = new Vec3d(1, 0, 0);
            away = away.normalize();
            double dist = formTwo ? 4.4 : 3.2;
            dest = findSafeDodgeDest(sw, elara, origin, away, dist, formTwo ? 0.45 : 0.15);
        }
        if (dest == null) return false;

        LAST_DODGE.put(elara.getUuid(), now);
        CombatTelemetry tel = TELEMETRY.get(elara.getUuid());
        if (tel != null) tel.onDodge();
        elara.gainSkillEnergy((int) Math.round(b.skillEnergyPerDodge * accStats.skillEnergyRate));
        elara.playAnim(formTwo ? ElaraEntity.ANIM_F2_COUNTER : ElaraEntity.ANIM_DODGE_DASH, formTwo ? 13 : 10);

        spawnStarAfterimage(sw, origin, formTwo);
        // Wuthering Waves Perfect Dodge: 3D Frozen Skeletal Ghost Afterimage + Time-Dilation Halo + Cyan Rim Flash!
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_PERFECT_DODGE,
            origin.x, origin.y, origin.z,
            dest.x, dest.y, dest.z,
            formTwo ? 1.15f : 0.95f, elara.getYaw(),
            formTwo ? AstralAbilities.STAR_GOLD : StarlightAbilities.ICE_BLUE,
            formTwo ? AstralAbilities.CYAN_GLOW : StarlightAbilities.CLOUD_WHT,
            (formTwo ? VfxEventPayload.FLAG_FORM_TWO : 0)
                | VfxEventPayload.FLAG_AFTERIMAGE | VfxEventPayload.FLAG_HITSTOP
                | VfxEventPayload.FLAG_DODGE_FLASH | VfxEventPayload.FLAG_FOV_PUNCH));
        elara.getNavigation().stop();
        elara.requestTeleport(dest.x, dest.y, dest.z);
        StarlightAbilities.drawStarBeam(sw, origin.add(0, 1.0, 0), dest.add(0, 1.0, 0),
            formTwo ? AstralAbilities.CYAN_GLOW : StarlightAbilities.ICE_BLUE);
        spawnBeaconTelegraph(sw, dest, 1.0);

        playSfx(sw, dest.x, dest.y, dest.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.8f);
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 45, 1, false, false));
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 18, 4, false, false));

        if (attacker != null && attacker.isAlive()) {
            facePoint(elara, attacker.getEntityPos());
        }

        AbilityManager.delay(sw, now + 4L, () -> {
            if (!elara.isAlive()) return;
            LivingEntity tgt = (attacker != null && attacker.isAlive()) ? attacker : elara.getTarget();
            if (tgt != null && tgt.isAlive()) {
                facePoint(elara, tgt.getEntityPos());
                executeStarRiposte(sw, elara, tgt, formTwo);
            }
        });
        return true;
    }

    /** Zero-Latency Tactical Creeper-Interrupt Shockwave: blasts hissing Creepers away cleanly before detonation! */
    public static boolean tryCreeperIntercept(ServerWorld sw, ElaraEntity elara, LivingEntity creeper) {
        if (elara == null || creeper == null || !creeper.isAlive()) return false;
        long now = sw.getTime();
        if (now - LAST_INTERCEPT.getOrDefault(elara.getUuid(), 0L) < 90L) return false;
        LAST_INTERCEPT.put(elara.getUuid(), now);

        elara.playAnim(ElaraEntity.ANIM_F1_COUNTER_SLAM, 14);
        facePoint(elara, creeper.getEntityPos());
        Vec3d from = elara.getEntityPos().add(0, 0.9, 0);
        Vec3d to = creeper.getEntityPos().add(0, 0.9, 0);
        Vec3d away = to.subtract(from).multiply(1.0, 0.0, 1.0);
        if (away.lengthSquared() < 1e-4) away = new Vec3d(1, 0, 0);
        Vec3d knock = away.normalize().multiply(1.45).add(0, 0.42, 0);
        creeper.setVelocity(knock);
        creeper.velocityDirty = true;

        StarlightAbilities.drawStarBeam(sw, from, to, StarlightAbilities.ICE_BLUE);
        sw.spawnParticles(new DustParticleEffect(StarlightAbilities.STAR_GOLD, 1.4f), to.x, to.y, to.z, 14, 0.45, 0.35, 0.45, 0.04);
        sw.spawnParticles(new DustParticleEffect(StarlightAbilities.ICE_BLUE, 1.3f), to.x, to.y, to.z, 12, 0.45, 0.35, 0.45, 0.04);
        sw.spawnParticles(ParticleTypes.END_ROD, to.x, to.y, to.z, 8, 0.3, 0.3, 0.3, 0.06);
        playSfx(sw, to.x, to.y, to.z, SoundEvents.ENTITY_PLAYER_ATTACK_KNOCKBACK, SoundCategory.PLAYERS, 1.0f, 1.45f);
        playSfx(sw, to.x, to.y, to.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.9f, 1.7f);
        dealAbilityDamage(sw, elara, creeper, 1.35f, null);
        return true;
    }

    /** Form 2 Aerial Star-Step with Waystone Beacon Telegraph (distance-scaled windup 9–19 ticks). */
    public static boolean tryFormTwoStarStep(ElaraEntity elara, LivingEntity target) {
        if (!elara.isFormTwo() || !(elara.getEntityWorld() instanceof ServerWorld sw) || target == null || !target.isAlive()) {
            return false;
        }
        long now = sw.getTime();
        if (now < ASCENSION_GRACE_UNTIL.getOrDefault(elara.getUuid(), 0L)) return false;
        if (now < TELEPORT_WINDUP_UNTIL.getOrDefault(elara.getUuid(), 0L)) return false;
        if (now - LAST_DASH.getOrDefault(elara.getUuid(), 0L) < 75L) return false;

        double distToTarget = elara.distanceTo(target);
        boolean canSee = elara.canSee(target);
        if (distToTarget <= 7.5 && canSee) return false;
        if (distToTarget > 32.0) return false;

        Vec3d from = elara.getEntityPos();
        Vec3d to = target.getEntityPos();
        Vec3d dir = to.subtract(from).normalize();

        Vec3d dest = to.subtract(dir.multiply(4.8)).add(0, 2.3, 0);
        for (int step = 0; step < 6; step++) {
            if (sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(dest))) break;
            dest = dest.subtract(0, 0.5, 0);
        }
        if (!sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(dest))) {
            return false;
        }

        double blinkDist = from.distanceTo(dest);
        if (blinkDist < 3.5) return false;

        int windupTicks = (int) Math.max(9, Math.min(19, Math.round(7.0 + blinkDist * 0.45)));

        LAST_DASH.put(elara.getUuid(), now + windupTicks);
        TELEPORT_WINDUP_UNTIL.put(elara.getUuid(), now + windupTicks);

        final Vec3d finalDest = dest;
        elara.getNavigation().stop();
        elara.setVelocity(0.0, 0.0, 0.0);
        facePoint(elara, finalDest);
        elara.playAnim(ElaraEntity.ANIM_F2_TELEPORT_CAST, windupTicks + 5);
        playSfx(sw, finalDest.x, finalDest.y, finalDest.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.95f, 1.5f);

        final long t0 = now;
        AbilityManager.schedule(sw, t0 + windupTicks - 1L, () -> {
            if (!elara.isAlive() || !elara.isFormTwo()) return;
            double progress = Math.min(1.0, (sw.getTime() - t0) / (double) Math.max(1, windupTicks));
            facePoint(elara, finalDest);
            spawnBeaconTelegraph(sw, finalDest, progress);
            if ((sw.getTime() - t0) % 2 == 0) {
                Vec3d handPt = elara.getEyePos().add(elara.getRotationVector().multiply(0.75));
                Vec3d mid = handPt.lerp(finalDest.add(0, 0.7, 0), 0.25 + progress * 0.55);
                sw.spawnParticles(ParticleTypes.END_ROD, mid.x, mid.y, mid.z, 1, 0.04, 0.04, 0.04, 0.01);
            }
        });

        AbilityManager.delay(sw, t0 + windupTicks, () -> {
            TELEPORT_WINDUP_UNTIL.remove(elara.getUuid());
            if (!elara.isAlive() || !elara.isFormTwo()) return;
            if (!sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(finalDest))) return;

            Vec3d depart = elara.getEntityPos();
            spawnStarAfterimage(sw, depart, true);
            VfxEventPayload.broadcast(sw, new VfxEventPayload(
                elara.getId(), VfxEventPayload.VFX_PERFECT_DODGE,
                depart.x, depart.y, depart.z,
                finalDest.x, finalDest.y, finalDest.z,
                0.85f, elara.getYaw(), AstralAbilities.STAR_GOLD, AstralAbilities.CYAN_GLOW,
                VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_AFTERIMAGE));
            elara.requestTeleport(finalDest.x, finalDest.y, finalDest.z);
            elara.setVelocity(0.0, 0.0, 0.0);
            StarlightAbilities.drawStarBeam(sw, depart.add(0, 1.0, 0), finalDest.add(0, 1.0, 0), AstralAbilities.STAR_GOLD);
            sw.spawnParticles(new DustParticleEffect(0x88D0FF, 1.3f), finalDest.x, finalDest.y + 0.8, finalDest.z, 16, 0.35, 0.45, 0.35, 0.03);
            sw.spawnParticles(ParticleTypes.END_ROD, finalDest.x, finalDest.y + 0.9, finalDest.z, 10, 0.3, 0.4, 0.3, 0.05);
            playSfx(sw, finalDest.x, finalDest.y, finalDest.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.95f, 1.6f);
            if (target.isAlive()) facePoint(elara, target.getEntityPos());
        });
        return true;
    }

    /** Waystone-style glowing ice-blue &amp; star-gold beacon ring + rising END_ROD pillar at teleport destination. */
    private static void spawnBeaconTelegraph(ServerWorld sw, Vec3d dest, double progress) {
        double radius = Math.max(0.45, 1.25 - progress * 0.65);
        double spin = progress * Math.PI * 2.4;
        DustParticleEffect beaconBlue = new DustParticleEffect(0x88D0FF, 1.2f);
        DustParticleEffect beaconGold = new DustParticleEffect(AstralAbilities.STAR_GOLD, 1.05f);
        for (int i = 0; i < 10; i++) {
            double a = spin + i * (Math.PI * 2 / 10);
            double px = dest.x + Math.cos(a) * radius;
            double pz = dest.z + Math.sin(a) * radius;
            sw.spawnParticles((i & 1) == 0 ? beaconBlue : beaconGold, px, dest.y + 0.15, pz, 1, 0, 0, 0, 0);
        }
        sw.spawnParticles(ParticleTypes.END_ROD, dest.x, dest.y + 0.35 + progress * 1.1, dest.z, 2, 0.18, 0.25, 0.18, 0.03);
    }

    private static Vec3d findSafeDodgeDest(ServerWorld sw, ElaraEntity elara, Vec3d origin, Vec3d away, double dist, double lift) {
        double[] angleOffsets = {0.0, Math.PI / 4, -Math.PI / 4, Math.PI / 2, -Math.PI / 2, Math.PI * 0.75, -Math.PI * 0.75};
        double[] scales = {1.0, 0.65};
        for (double scale : scales) {
            for (double ang : angleOffsets) {
                double cos = Math.cos(ang), sin = Math.sin(ang);
                double rx = away.x * cos - away.z * sin;
                double rz = away.x * sin + away.z * cos;
                Vec3d candidate = origin.add(rx * dist * scale, lift, rz * dist * scale);
                if (sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(candidate))) {
                    return candidate;
                }
            }
        }
        return null;
    }

    public static void facePoint(ElaraEntity elara, Vec3d target) {
        double dx = target.x - elara.getX();
        double dz = target.z - elara.getZ();
        if (dx * dx + dz * dz < 1e-4) return;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        elara.setYaw(yaw);
        elara.setBodyYaw(yaw);
        elara.setHeadYaw(yaw);
        elara.getLookControl().lookAt(target.x, target.y + 0.8, target.z, 60f, 60f);
    }

    /**
     * Intelligent Multi-Skill Tactical Dispatcher:
     * <ul>
     *   <li><b>Form 1 (优雅法师 — 3 Skills)</b>:
     *     <ul>
     *       <li>Crowded near self / low HP -> {@code 星纱斥力} (staff-plant knockback + ally Speed/Regen)</li>
     *       <li>3+ scattered hostiles -> {@code 星潮聚引} (2.2s continuous gravity pull!)</li>
     *       <li>High-threat single target -> {@code 星缚失重} (Zero-G stasis + starbeam)</li>
     *     </ul>
     *   </li>
     *   <li><b>Form 2 (暴力输出 — 5 Skills)</b>:
     *     <ul>
     *       <li>&ge;2 Star Sigils -> {@code 奥义·星河审判} (orbital spears + 2.1x Giant Meteor Block Supernova!)</li>
     *       <li>3+ hostiles around -> alternates {@code 星穹华尔兹} (Form 2 exclusive 8.5m wide sweep!) &amp; {@code 星渊聚爆} (9.5m pull + 3 Meteor Blocks!)</li>
     *       <li>Boss / single or pair targets -> alternates {@code 天陨星落} (5 falling explosive Meteor Blocks!) &amp; {@code 失重星刑} (Zero-G impale + slam!)</li>
     *     </ul>
     *   </li>
     * </ul>
     */
    public static boolean tryCastSkill(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        long now = sw.getTime();
        if (now - LAST_SKILL.getOrDefault(elara.getUuid(), 0L) < 40L) return false;
        if (!elara.consumeSkillEnergy()) return false;
        LAST_SKILL.put(elara.getUuid(), now);
        CombatTelemetry tel = TELEMETRY.get(elara.getUuid());
        if (tel != null) tel.onSkillCast();

        int rot = SKILL_ROTATION.merge(elara.getUuid(), 1, Integer::sum);
        int closeAroundSelf = sw.getOtherEntities(elara, elara.getBoundingBox().expand(4.8),
            e -> e instanceof HostileEntity && e.isAlive()).size();
        int aroundTarget = target == null ? 0 : sw.getOtherEntities(elara, Box.of(target.getEntityPos(), 16.0, 8.0, 16.0),
            e -> e instanceof HostileEntity && e.isAlive()).size();

        if (!elara.isFormTwo()) {
            // Form 1: Elegant Mage 6-skill Wuthering Waves tactical selection
            if (elara.getStarSigils() >= 2 && target != null && target.isAlive()) {
                StarlightAbilities.castDawnstarForteBeam(sw, elara, target);
            } else if (closeAroundSelf >= 2 || elara.getHealth() <= elara.getMaxHealth() * 0.55f) {
                if ((rot & 1) == 0 && target != null && target.isAlive()) {
                    StarlightAbilities.castStarlightButterflies(sw, elara, target);
                } else {
                    StarlightAbilities.castStarveilRepulse(sw, elara, target);
                }
            } else if (aroundTarget >= 3 && (rot % 2 == 0)) {
                StarlightAbilities.castStarlightVortexPull(sw, elara, target);
            } else {
                switch (rot % 5) {
                    case 0 -> StarlightAbilities.castPrismMirrorStasis(sw, elara, target);
                    case 1 -> StarlightAbilities.castStarlightButterflies(sw, elara, target);
                    case 2 -> StarlightAbilities.castZeroGStarbind(sw, elara, target);
                    case 3 -> StarlightAbilities.castStarlightVortexPull(sw, elara, target);
                    default -> StarlightAbilities.castStarveilRepulse(sw, elara, target);
                }
            }
            return true;
        }

        // Form 2: Violent Sovereign 7-skill Wuthering Waves tactical arsenal!
        if (elara.getStarSigils() >= 2) {
            AstralAbilities.castAstralJudgment(sw, elara, target);
            return true;
        }
        if (target != null && target.isAlive() && elara.getY() - target.getY() >= 2.2 && (rot % 3 == 0)) {
            AstralAbilities.castPlungeBreaker(sw, elara, target);
            return true;
        }
        if (closeAroundSelf >= 2 || aroundTarget >= 3) {
            switch (rot % 4) {
                case 0 -> AstralAbilities.castDimensionRiftSlash(sw, elara, target);  // Triple-blink Dimension Rift!
                case 1 -> AstralAbilities.castAstralWaltz(sw, elara, target);         // Form 2 Exclusive wide AoE Waltz!
                case 2 -> AstralAbilities.castAstralPullCrush(sw, elara, target);     // Pull + 3 Meteor Block Crush!
                default -> AstralAbilities.castMeteorBombardment(sw, elara, target);  // 5-Block Meteor Bombardment!
            }
        } else {
            switch (rot % 5) {
                case 0 -> AstralAbilities.castDimensionRiftSlash(sw, elara, target);
                case 1 -> AstralAbilities.castPlungeBreaker(sw, elara, target);
                case 2 -> AstralAbilities.castMeteorBombardment(sw, elara, target);
                case 3 -> AstralAbilities.castAstralZeroGExecution(sw, elara, target);
                default -> AstralAbilities.castAstralWaltz(sw, elara, target);
            }
        }
        return true;
    }

    /**
     * Wuthering Waves Intro Skill (变奏登场 ·「晨星变奏」):
     * Fires cleanly when Elara engages combat after at least 12s of calm — unleashing an arrival prism ring,
     * homing Starlight Butterflies, opening chip damage, and +1 星辉印记!
     */
    public static boolean tryIntroStarfall(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        if (sw == null || elara == null || target == null || !target.isAlive()) return false;
        long now = sw.getTime();
        if (now - LAST_INTRO_SKILL.getOrDefault(elara.getUuid(), 0L) < 240L) return false;
        if (elara.squaredDistanceTo(target) > 18.0 * 18.0) return false;
        LAST_INTRO_SKILL.put(elara.getUuid(), now);

        boolean formTwo = elara.isFormTwo();
        elara.playAnim(ElaraEntity.ANIM_INTRO_STARFALL, 18);
        facePoint(elara, target.getEntityPos());
        Vec3d pos = elara.getEntityPos();
        Vec3d tgt = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_INTRO_ARRIVAL,
            pos.x, pos.y, pos.z, tgt.x, tgt.y, tgt.z,
            formTwo ? 1.15f : 0.95f, elara.getYaw(),
            formTwo ? AstralAbilities.STAR_GOLD : StarlightAbilities.ICE_BLUE,
            formTwo ? AstralAbilities.CYAN_GLOW : StarlightAbilities.STAR_GOLD,
            (formTwo ? VfxEventPayload.FLAG_FORM_TWO : 0) | VfxEventPayload.FLAG_SHAKE_LIGHT));
        playSfx(sw, pos.x, pos.y, pos.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.95f, 1.65f);
        dealAbilityDamage(sw, elara, target, formTwo ? 1.45f : 1.15f, null);
        elara.addStarSigil(1);
        return true;
    }

    private static void executeStarRiposte(ServerWorld sw, ElaraEntity elara, LivingEntity target, boolean formTwo) {
        Vec3d from = elara.getEyePos();
        Vec3d to = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
        StarlightAbilities.drawStarBeam(sw, from, to, formTwo ? AstralAbilities.STAR_GOLD : StarlightAbilities.ICE_BLUE);

        if (formTwo) {
            Vec3d dir = to.subtract(from);
            Vec3d right = new Vec3d(-dir.z, 0, dir.x);
            if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
            right = right.normalize();
            Vec3d s1 = to.add(right.multiply(-2.1)).add(0, 0.9, 0);
            Vec3d s2 = to.add(right.multiply(2.1)).add(0, -0.7, 0);
            StarlightAbilities.drawStarBeam(sw, s1, s2, AstralAbilities.CYAN_GLOW);
            VfxEventPayload.broadcast(sw, new VfxEventPayload(
                elara.getId(), VfxEventPayload.VFX_X_SLASH,
                to.x, to.y, to.z, to.x, to.y, to.z,
                1.25f, elara.getYaw(), AstralAbilities.STAR_GOLD, AstralAbilities.CYAN_GLOW,
                VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_LIGHT));
            sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, to.x, to.y, to.z, 3, 0.35, 0.25, 0.35, 0);
            sw.spawnParticles(new DustParticleEffect(AstralAbilities.COSMIC_BLACK, 1.55f), to.x, to.y, to.z, 12, 0.35, 0.35, 0.35, 0.02);
        } else {
            VfxEventPayload.broadcast(sw, new VfxEventPayload(
                elara.getId(), VfxEventPayload.VFX_SLASH_ARC,
                to.x, to.y, to.z, to.x, to.y, to.z,
                1.05f, elara.getYaw(), StarlightAbilities.ICE_BLUE, StarlightAbilities.STAR_GOLD,
                VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_LIGHT));
        }
        sw.spawnParticles(ParticleTypes.FIREWORK, to.x, to.y, to.z, 12, 0.25, 0.25, 0.25, 0.08);
        playSfx(sw, to.x, to.y, to.z, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.0f, 1.5f);
        playSfx(sw, to.x, to.y, to.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 1.0f, 1.5f);

        dealAbilityDamage(sw, elara, target, formTwo ? 2.35f : 1.95f, null);
        Vec3d kb = to.subtract(from).normalize().multiply(0.95).add(0, 0.24, 0);
        target.setVelocity(kb);
        target.velocityDirty = true;
    }

    public static ItemStack activeWeaponStack(ElaraEntity elara) {
        ItemStack held = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        if (!held.isEmpty() && !held.isOf(ModItems.STARBELL_STAFF)) {
            String hp = Registries.ITEM.getId(held.getItem()).getPath();
            if (ItemAppraiser.isWeaponLike(held, hp) || held.contains(DataComponentTypes.WEAPON)) {
                return held;
            }
        }
        ItemStack best = held;
        float bestScore = held.isEmpty() ? 0f : ItemAppraiser.getWeaponDamage(held);
        var inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) continue;
            String p = Registries.ITEM.getId(s.getItem()).getPath();
            if (ItemAppraiser.isWeaponLike(s, p) || s.contains(DataComponentTypes.WEAPON)) {
                float sc = ItemAppraiser.getWeaponDamage(s);
                if (sc > bestScore) {
                    bestScore = sc;
                    best = s;
                }
            }
        }
        return best;
    }

    public static float baseWeaponAttackPower(ElaraEntity elara) {
        double attrAtk = elara.getAttributeValue(EntityAttributes.ATTACK_DAMAGE);
        ItemStack held = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        ItemStack best = activeWeaponStack(elara);
        if (!best.isEmpty() && best != held) {
            var mods = best.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
            if (mods != null) {
                for (var entry : mods.modifiers()) {
                    if (entry.attribute().equals(EntityAttributes.ATTACK_DAMAGE)) {
                        attrAtk += entry.modifier().value();
                    }
                }
            }
        }
        AccessoryBridge.AccessoryCombatStats acc = AccessoryBridge.statsOf(elara);
        attrAtk += acc.bonusFlatDamage;
        return (float) Math.max(ConfigManager.get().behavior.rangedDamage + acc.bonusFlatDamage, attrAtk);
    }

    public static boolean dealAbilityDamage(ServerWorld sw, ElaraEntity elara, LivingEntity target,
                                            float skillMultiplier, Entity directProjectile) {
        if (target == null || !target.isAlive()) return false;
        AccessoryBridge.AccessoryCombatStats acc = AccessoryBridge.statsOf(elara);
        float rawDmg = (float) (baseWeaponAttackPower(elara) * skillMultiplier * (1.0 + acc.damageMultiplier));

        boolean isCrit = acc.critChance > 0.001 && elara.getRandom().nextDouble() < acc.critChance;
        if (isCrit) {
            rawDmg *= (float) (1.5 + acc.critDamageBonus);
        }

        ItemStack weapon = activeWeaponStack(elara);
        DamageSource src = directProjectile != null
            ? sw.getDamageSources().indirectMagic(directProjectile, elara)
            : sw.getDamageSources().mobAttack(elara);
        float enchantedDmg = !weapon.isEmpty()
            ? EnchantmentHelper.getDamage(sw, weapon, target, src, rawDmg)
            : rawDmg;
        float hpBefore = target.getHealth();
        boolean hit = target.damage(sw, src, enchantedDmg);
        if (hit) {
            CombatTelemetry tel = TELEMETRY.get(elara.getUuid());
            if (tel != null) {
                float actualDmg = Math.max(0.0f, hpBefore - Math.max(0.0f, target.getHealth()));
                tel.onHit(enchantedDmg, actualDmg, isCrit);
            }
            if (!weapon.isEmpty()) {
                EnchantmentHelper.onTargetDamaged(sw, target, src, weapon);
            }
            if (isCrit) {
                Vec3d mid = target.getEntityPos().add(0, target.getHeight() * 0.65, 0);
                sw.spawnParticles(ParticleTypes.CRIT, mid.x, mid.y, mid.z, 10, 0.35, 0.35, 0.35, 0.14);
                sw.spawnParticles(new DustParticleEffect(StarlightAbilities.STAR_GOLD, 1.25f), mid.x, mid.y, mid.z, 6, 0.3, 0.3, 0.3, 0.04);
                playSfx(sw, mid.x, mid.y, mid.z, SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 0.85f, 1.25f);
            }
            if (acc.lifestealRatio > 0.005 && elara.getHealth() < elara.getMaxHealth()) {
                float healAmt = (float) Math.min(6.0, Math.max(0.5, enchantedDmg * acc.lifestealRatio));
                elara.heal(healAmt);
                sw.spawnParticles(ParticleTypes.HEART, elara.getX(), elara.getY() + 1.5, elara.getZ(), 1, 0.25, 0.15, 0.25, 0.01);
            }
            if (acc.fireAttack && target.isAlive()) {
                target.setOnFireFor(6.0f);
            }
            for (var onHit : acc.onHitEffects) {
                if (target.isAlive() && elara.getRandom().nextDouble() <= onHit.chance()) {
                    target.addStatusEffect(new StatusEffectInstance(onHit.effect(), onHit.duration(), onHit.amplifier()));
                }
            }
        }
        return hit;
    }

    private static void spawnStarAfterimage(ServerWorld sw, Vec3d pos, boolean formTwo) {
        int c1 = formTwo ? AstralAbilities.STAR_GOLD : StarlightAbilities.ICE_BLUE;
        int c2 = formTwo ? AstralAbilities.CYAN_GLOW : StarlightAbilities.CLOUD_WHT;
        for (double dy = 0.2; dy <= 1.7; dy += 0.3) {
            sw.spawnParticles(new DustParticleEffect(c1, 1.4f), pos.x, pos.y + dy, pos.z, 3, 0.18, 0.05, 0.18, 0);
            sw.spawnParticles(new DustParticleEffect(c2, 1.1f), pos.x, pos.y + dy, pos.z, 2, 0.15, 0.05, 0.15, 0);
        }
        sw.spawnParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.9, pos.z, 8, 0.3, 0.4, 0.3, 0.04);
    }
}
