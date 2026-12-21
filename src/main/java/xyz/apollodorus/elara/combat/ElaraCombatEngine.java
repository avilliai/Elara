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
import net.minecraft.item.ItemStack;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.ItemAppraiser;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.modpack.AccessoryBridge;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Elara's Boss-Spec Sakura-Starlight Combat Engine (per-entity cooldowns — multiplayer safe!):
 * <ul>
 *   <li>Probabilistic Blink Dodge + Night-Sakura Flank Counter (Form 1: 20% / Form 2: 40% + accessory evasion);</li>
 *   <li>Form 2 Aerial Star-Step with Waystone Beacon Telegraph &amp; sakura petal drift;</li>
 *   <li>Dual-Form Autonomous Skill Dispatcher (Form 1: 星纱樱舞 / Form 2: 星河夜樱审判);</li>
 *   <li>Full Weapon + Enchantment + Modded Accessory ({@link AccessoryBridge}) damage, crit, lifesteal &amp; energy scaling;</li>
 *   <li>Tactical Creeper-Interrupt Sakura Shockwave &amp; 5-Petal Cherry Blossom Mandala VFX helpers.</li>
 * </ul>
 */
public final class ElaraCombatEngine {
    private ElaraCombatEngine() {}

    public static final int SAKURA_PINK   = 0xFFB7D5;
    public static final int BLOSSOM_WHITE = 0xFFF2F8;
    public static final int NIGHT_SAKURA  = 0xFF8EC5;

    private static final Map<UUID, Long> LAST_DODGE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_SKILL = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_DASH  = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_INTERCEPT = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> ASCENSION_GRACE_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> TELEPORT_WINDUP_UNTIL = new ConcurrentHashMap<>();

    /** Prevents instant teleporting right as Elara ascends in-place into Form 2. */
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
     * Probabilistic Blink Dodge + Boss-Spec Flank Counter:
     * <ul>
     *   <li><b>Form 2</b>: 40% (+ accessory dodge) ->「樱影瞬闪」blinks gracefully to the attacker's <b>flank/rear</b>,
     *       scatters Cherry Blossom petals + cosmic-black sparks, and unleashes a spinning Sakura-Gold Crescent Riposte!</li>
     *   <li><b>Form 1</b>: 20% (+ accessory dodge) -> agile sakura sidestep + Starlight Riposte beam!</li>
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

        // Form 2 Boss-style Flank/Rear Blink behind the attacker for a stylish anime-swordmaster counter!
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
        elara.gainSkillEnergy((int) Math.round(b.skillEnergyPerDodge * accStats.skillEnergyRate));
        elara.playAnim(formTwo ? ElaraEntity.ANIM_F2_COUNTER : ElaraEntity.ANIM_DODGE_DASH, formTwo ? 14 : 10);

        spawnStarAfterimage(sw, origin, formTwo);
        sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, origin.x, origin.y + 1.0, origin.z, 16, 0.45, 0.55, 0.45, 0.08);
        elara.getNavigation().stop();
        elara.requestTeleport(dest.x, dest.y, dest.z);
        StarlightAbilities.drawStarBeam(sw, origin.add(0, 1.0, 0), dest.add(0, 1.0, 0),
            formTwo ? NIGHT_SAKURA : SAKURA_PINK);
        spawnBeaconTelegraph(sw, dest, 1.0);
        sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, dest.x, dest.y + 1.1, dest.z, 12, 0.35, 0.45, 0.35, 0.06);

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

    /**
     * Zero-Latency Tactical Creeper-Interrupt Shockwave: blasts a hissing Creeper safely away from
     * Elara &amp; her owner with a crisp Sakura-Starlight ring before it can detonate!
     */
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

        StarlightAbilities.drawStarBeam(sw, from, to, SAKURA_PINK);
        sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, to.x, to.y, to.z, 18, 0.5, 0.4, 0.5, 0.12);
        sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, to.x, to.y, to.z, 2, 0.2, 0.2, 0.2, 0);
        sw.spawnParticles(new DustParticleEffect(StarlightAbilities.STAR_GOLD, 1.4f), to.x, to.y, to.z, 12, 0.45, 0.35, 0.45, 0.04);
        playSfx(sw, to.x, to.y, to.z, SoundEvents.ENTITY_PLAYER_ATTACK_KNOCKBACK, SoundCategory.PLAYERS, 1.0f, 1.45f);
        playSfx(sw, to.x, to.y, to.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.9f, 1.7f);
        dealAbilityDamage(sw, elara, creeper, 1.35f, null);
        return true;
    }

    /**
     * Form 2 Aerial Star-Step with dedicated Cast Animation + Waystone Beacon Telegraph + drifting cherry petals:
     * distance-scaled windup (9–19 ticks, ~0.45–0.95s) so teleports feel deliberate and readable.
     */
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
                sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, finalDest.x, finalDest.y + 0.6, finalDest.z, 1, 0.35, 0.25, 0.35, 0.02);
            }
        });

        AbilityManager.delay(sw, t0 + windupTicks, () -> {
            TELEPORT_WINDUP_UNTIL.remove(elara.getUuid());
            if (!elara.isAlive() || !elara.isFormTwo()) return;
            if (!sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(finalDest))) return;

            Vec3d depart = elara.getEntityPos();
            spawnStarAfterimage(sw, depart, true);
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, depart.x, depart.y + 0.9, depart.z, 10, 0.35, 0.45, 0.35, 0.05);
            elara.requestTeleport(finalDest.x, finalDest.y, finalDest.z);
            elara.setVelocity(0.0, 0.0, 0.0);
            StarlightAbilities.drawStarBeam(sw, depart.add(0, 1.0, 0), finalDest.add(0, 1.0, 0), AstralAbilities.STAR_GOLD);
            sw.spawnParticles(new DustParticleEffect(0x88D0FF, 1.3f), finalDest.x, finalDest.y + 0.8, finalDest.z, 14, 0.35, 0.45, 0.35, 0.03);
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, finalDest.x, finalDest.y + 0.9, finalDest.z, 12, 0.35, 0.4, 0.35, 0.06);
            sw.spawnParticles(ParticleTypes.END_ROD, finalDest.x, finalDest.y + 0.9, finalDest.z, 10, 0.3, 0.4, 0.3, 0.05);
            playSfx(sw, finalDest.x, finalDest.y, finalDest.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.95f, 1.6f);
            if (target.isAlive()) facePoint(elara, target.getEntityPos());
        });
        return true;
    }

    /** Draws a crisp 5-petal mathematical Cherry Blossom mandala ({@code r = R*(0.38 + 0.62*|sin(2.5θ)|)}) + sakura petals! */
    public static void spawnSakuraBlossom5Petal(ServerWorld sw, Vec3d center, double radius,
                                                int mainColor, int accentColor, boolean obsidianOutline) {
        DustParticleEffect mainDust   = new DustParticleEffect(mainColor, 1.35f);
        DustParticleEffect accentDust = new DustParticleEffect(accentColor, 1.25f);
        DustParticleEffect obsDust    = obsidianOutline ? new DustParticleEffect(AstralAbilities.COSMIC_BLACK, 1.35f) : null;

        int pts = 50;
        for (int i = 0; i < pts; i++) {
            double theta = i * (Math.PI * 2.0 / pts);
            double petal = Math.abs(Math.sin(2.5 * theta));
            double r = radius * (0.36 + 0.64 * petal);
            double px = center.x + Math.cos(theta) * r;
            double pz = center.z + Math.sin(theta) * r;
            DustParticleEffect col = (petal > 0.82) ? accentDust : mainDust;
            sw.spawnParticles(col, px, center.y + 0.12 + petal * 0.18, pz, 1, 0.02, 0.02, 0.02, 0);
            if (obsDust != null && i % 5 == 0) {
                sw.spawnParticles(obsDust, center.x + Math.cos(theta) * (radius * 1.05), center.y + 0.1,
                    center.z + Math.sin(theta) * (radius * 1.05), 1, 0, 0, 0, 0);
            }
        }
        sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, center.x, center.y + 0.6, center.z, 22,
            radius * 0.45, 0.55, radius * 0.45, 0.06);
    }

    /** Waystone-style glowing ice-blue, sakura & star-gold beacon ring + rising END_ROD pillar at teleport destination. */
    private static void spawnBeaconTelegraph(ServerWorld sw, Vec3d dest, double progress) {
        double radius = Math.max(0.45, 1.25 - progress * 0.65);
        double spin = progress * Math.PI * 2.4;
        DustParticleEffect beaconBlue = new DustParticleEffect(0x88D0FF, 1.2f);
        DustParticleEffect beaconGold = new DustParticleEffect(AstralAbilities.STAR_GOLD, 1.05f);
        DustParticleEffect beaconPink = new DustParticleEffect(SAKURA_PINK, 1.0f);
        for (int i = 0; i < 12; i++) {
            double a = spin + i * (Math.PI * 2 / 12);
            double px = dest.x + Math.cos(a) * radius;
            double pz = dest.z + Math.sin(a) * radius;
            DustParticleEffect col = (i % 3 == 0) ? beaconGold : (i % 3 == 1 ? beaconBlue : beaconPink);
            sw.spawnParticles(col, px, dest.y + 0.15, pz, 1, 0, 0, 0, 0);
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

    /** Autonomous Dual-Form Skill Dispatcher (Form 1: 星纱樱舞 / Form 2: 星河夜樱审判). */
    public static boolean tryCastSkill(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        long now = sw.getTime();
        if (now - LAST_SKILL.getOrDefault(elara.getUuid(), 0L) < 40L) return false;
        if (!elara.consumeSkillEnergy()) return false;
        LAST_SKILL.put(elara.getUuid(), now);
        if (elara.isFormTwo()) {
            AstralAbilities.castAstralJudgment(sw, elara, target);
        } else {
            StarlightAbilities.castStarveilWaltz(sw, elara, target);
        }
        return true;
    }

    private static void executeStarRiposte(ServerWorld sw, ElaraEntity elara, LivingEntity target, boolean formTwo) {
        Vec3d from = elara.getEyePos();
        Vec3d to = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
        StarlightAbilities.drawStarBeam(sw, from, to, formTwo ? AstralAbilities.STAR_GOLD : SAKURA_PINK);

        if (formTwo) {
            // Boss-style glowing Night-Sakura Crescent Counter Slash across the target!
            Vec3d dir = to.subtract(from);
            Vec3d right = new Vec3d(-dir.z, 0, dir.x);
            if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
            right = right.normalize();
            Vec3d s1 = to.add(right.multiply(-1.9)).add(0, 0.9, 0);
            Vec3d s2 = to.add(right.multiply(1.9)).add(0, -0.7, 0);
            StarlightAbilities.drawStarBeam(sw, s1, s2, NIGHT_SAKURA);
            sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, to.x, to.y, to.z, 3, 0.35, 0.25, 0.35, 0);
            sw.spawnParticles(new DustParticleEffect(AstralAbilities.COSMIC_BLACK, 1.5f), to.x, to.y, to.z, 10, 0.35, 0.35, 0.35, 0.02);
        }
        sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, to.x, to.y, to.z, 16, 0.45, 0.45, 0.45, 0.09);
        sw.spawnParticles(ParticleTypes.FIREWORK, to.x, to.y, to.z, 12, 0.25, 0.25, 0.25, 0.08);
        playSfx(sw, to.x, to.y, to.z, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.0f, 1.55f);
        playSfx(sw, to.x, to.y, to.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 1.0f, 1.5f);

        dealAbilityDamage(sw, elara, target, formTwo ? 2.25f : 1.95f, null);
        Vec3d kb = to.subtract(from).normalize().multiply(0.95).add(0, 0.24, 0);
        target.setVelocity(kb);
        target.velocityDirty = true;
    }

    /** Finds Elara's active combat weapon (checking MAINHAND first, and backpack when open-handed in Form 2). */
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

    /**
     * Computes Elara's effective combat power including `ATTACK_DAMAGE` (Sanctuary, Strength, Accessories, Weapons)
     * plus stowed weapon modifiers (Form 2) and mirrored modded accessory flat damage ({@link AccessoryBridge})!
     */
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

    /**
     * Deals ability/projectile damage scaled by weapon ATTACK_DAMAGE, enchantments, AND full modded accessory
     * bonuses (damage multiplier, critical strike chance/damage with crisp CRIT VFX, and lifesteal healing!).
     */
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
        boolean hit = target.damage(sw, src, enchantedDmg);
        if (hit) {
            if (!weapon.isEmpty()) {
                EnchantmentHelper.onTargetDamaged(sw, target, src, weapon);
            }
            if (isCrit) {
                Vec3d mid = target.getEntityPos().add(0, target.getHeight() * 0.65, 0);
                sw.spawnParticles(ParticleTypes.CRIT, mid.x, mid.y, mid.z, 10, 0.35, 0.35, 0.35, 0.14);
                sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, mid.x, mid.y, mid.z, 5, 0.3, 0.3, 0.3, 0.08);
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
        int c1 = formTwo ? NIGHT_SAKURA : SAKURA_PINK;
        int c2 = formTwo ? AstralAbilities.CYAN_GLOW : StarlightAbilities.CLOUD_WHT;
        for (double dy = 0.2; dy <= 1.7; dy += 0.3) {
            sw.spawnParticles(new DustParticleEffect(c1, 1.4f), pos.x, pos.y + dy, pos.z, 3, 0.18, 0.05, 0.18, 0);
            sw.spawnParticles(new DustParticleEffect(c2, 1.1f), pos.x, pos.y + dy, pos.z, 2, 0.15, 0.05, 0.15, 0);
        }
        sw.spawnParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.9, pos.z, 8, 0.3, 0.4, 0.3, 0.04);
    }
}
