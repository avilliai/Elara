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

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Elara's original Starlight Combat Engine (per-entity cooldowns — multiplayer safe!):
 * <ul>
 *   <li>Celestial Blink Dodge + Starlight Riposte counterbeam</li>
 *   <li>Form 2 Aerial Star-Step Approach Dash</li>
 *   <li>Dual-Form Skill E dispatcher (Form 1: 星纱庇护 Starveil Waltz / Form 2: 星河审判 Astral Judgment)</li>
 * </ul>
 */
public final class ElaraCombatEngine {
    private ElaraCombatEngine() {}

    private static final Map<UUID, Long> LAST_DODGE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_SKILL = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_DASH  = new ConcurrentHashMap<>();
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
     * Probabilistic Blink Dodge + Starlight Riposte:
     * <ul>
     *   <li><b>Form 2</b>: 40% dodge chance (1.5s cooldown) -> safe blink teleport with starlight afterimage + beacon bloom + counter-beam dealing real weapon-scaled damage!</li>
     *   <li><b>Form 1</b>: 20% agile sidestep dodge (4.0s cooldown) + riposte beam.</li>
     * </ul>
     */
    public static boolean tryCelestialDodge(ElaraEntity elara, LivingEntity attacker) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return false;
        long now = sw.getTime();
        var b = ConfigManager.get().behavior;
        boolean formTwo = elara.isFormTwo();
        long cd = formTwo ? 30L : 80L;
        if (now - LAST_DODGE.getOrDefault(elara.getUuid(), 0L) < cd) return false;

        float chance = (float) (formTwo ? b.form2DodgeChance : b.form1DodgeChance);
        if (elara.getRandom().nextFloat() >= chance) return false;

        Vec3d origin = elara.getEntityPos();
        Vec3d away = attacker != null
            ? origin.subtract(attacker.getEntityPos()).multiply(1.0, 0.0, 1.0)
            : elara.getRotationVector().negate().multiply(1.0, 0.0, 1.0);
        if (away.lengthSquared() < 1e-3) away = new Vec3d(1, 0, 0);
        away = away.normalize();

        double dist = formTwo ? 4.4 : 3.2;
        Vec3d dest = findSafeDodgeDest(sw, elara, origin, away, dist, formTwo ? 0.35 : 0.15);
        if (dest == null) return false;

        LAST_DODGE.put(elara.getUuid(), now);
        elara.gainSkillEnergy(b.skillEnergyPerDodge);
        elara.playAnim(ElaraEntity.ANIM_DODGE_DASH, 10);

        spawnStarAfterimage(sw, origin, formTwo);
        elara.getNavigation().stop();
        elara.requestTeleport(dest.x, dest.y, dest.z);
        StarlightAbilities.drawStarBeam(sw, origin.add(0, 1.0, 0), dest.add(0, 1.0, 0),
            formTwo ? AstralAbilities.CYAN_GLOW : StarlightAbilities.ICE_BLUE);
        spawnBeaconTelegraph(sw, dest, 1.0);

        playSfx(sw, dest.x, dest.y, dest.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.75f);
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 40, 1, false, false));
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 15, 4, false, false));

        if (attacker != null && attacker.isAlive()) {
            facePoint(elara, attacker.getEntityPos());
        }

        AbilityManager.delay(sw, now + 4L, () -> {
            if (!elara.isAlive()) return;
            LivingEntity tgt = (attacker != null && attacker.isAlive()) ? attacker : elara.getTarget();
            if (tgt != null && tgt.isAlive()) {
                facePoint(elara, tgt.getEntityPos());
                executeStarRiposte(sw, elara, tgt);
            }
        });
        return true;
    }

    /**
     * Form 2 Aerial Star-Step with dedicated Cast Animation + Waystone Beacon Telegraph:
     * <ol>
     *   <li>Turns to look at the chosen destination and raises her arm ({@link ElaraEntity#ANIM_F2_TELEPORT_CAST});</li>
     *   <li>Projects our Waystone-style glowing ice-blue &amp; gold beacon ring + rising END_ROD light pillar at {@code dest};</li>
     *   <li>Short distance-scaled windup (5–13 ticks, ~0.25–0.65s) so farther teleports feel deliberate without losing combat snappiness;</li>
     *   <li>Blinks cleanly to {@code dest} with afterimage &amp; star trail.</li>
     * </ol>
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
        // Clamp aerial destination downward if cave ceiling blocks headroom!
        for (int step = 0; step < 6; step++) {
            if (sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(dest))) break;
            dest = dest.subtract(0, 0.5, 0);
        }
        if (!sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(dest))) {
            return false;
        }

        double blinkDist = from.distanceTo(dest);
        if (blinkDist < 3.5) return false;

        // Distance-scaled brief windup: 5 ticks (~0.25s) up close -> up to 13 ticks (~0.65s) at ~26+ blocks
        int windupTicks = (int) Math.max(5, Math.min(13, Math.round(4.0 + blinkDist * 0.34)));

        LAST_DASH.put(elara.getUuid(), now + windupTicks);
        TELEPORT_WINDUP_UNTIL.put(elara.getUuid(), now + windupTicks);

        final Vec3d finalDest = dest;
        elara.getNavigation().stop();
        elara.setVelocity(0.0, 0.0, 0.0);
        facePoint(elara, finalDest);
        elara.playAnim(ElaraEntity.ANIM_F2_TELEPORT_CAST, windupTicks + 5);
        playSfx(sw, finalDest.x, finalDest.y, finalDest.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.95f, 1.5f);

        // Telegraph phase: Waystone-style beacon ring + rising starlight pillar at target spot!
        final long t0 = now;
        AbilityManager.schedule(sw, t0 + windupTicks - 1L, () -> {
            if (!elara.isAlive() || !elara.isFormTwo()) return;
            double progress = Math.min(1.0, (sw.getTime() - t0) / (double) Math.max(1, windupTicks));
            facePoint(elara, finalDest);
            spawnBeaconTelegraph(sw, finalDest, progress);
            // Subtle guiding star motes from Elara's raised hand toward the beacon!
            if ((sw.getTime() - t0) % 2 == 0) {
                Vec3d handPt = elara.getEyePos().add(elara.getRotationVector().multiply(0.75));
                Vec3d mid = handPt.lerp(finalDest.add(0, 0.7, 0), 0.25 + progress * 0.55);
                sw.spawnParticles(ParticleTypes.END_ROD, mid.x, mid.y, mid.z, 1, 0.04, 0.04, 0.04, 0.01);
            }
        });

        // Execute the blink at end of windup!
        AbilityManager.delay(sw, t0 + windupTicks, () -> {
            TELEPORT_WINDUP_UNTIL.remove(elara.getUuid());
            if (!elara.isAlive() || !elara.isFormTwo()) return;
            if (!sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(finalDest))) return;

            Vec3d depart = elara.getEntityPos();
            spawnStarAfterimage(sw, depart, true);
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
        // Rising Waystone light motes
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

    private static void facePoint(ElaraEntity elara, Vec3d target) {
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
     * Autonomous Dual-Form Skill Dispatcher (Form 1: 星纱庇护 / Form 2: 星河审判):
     * Powered by Elara's dedicated {@code skillEnergy} bar (persisted across death &amp; pocket-watch capture)
     * so she casts automatically once full without conflicting with Minecraft's vanilla {@code E} inventory key!
     */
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

    private static void executeStarRiposte(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        Vec3d from = elara.getEyePos();
        Vec3d to = target.getEyePos();
        StarlightAbilities.drawStarBeam(sw, from, to, elara.isFormTwo() ? AstralAbilities.STAR_GOLD : StarlightAbilities.ICE_BLUE);
        sw.spawnParticles(ParticleTypes.FIREWORK, to.x, to.y, to.z, 12, 0.25, 0.25, 0.25, 0.08);
        playSfx(sw, to.x, to.y, to.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 1.0f, 1.5f);

        dealAbilityDamage(sw, elara, target, 2.0f, null);
        Vec3d kb = to.subtract(from).normalize().multiply(0.95).add(0, 0.22, 0);
        target.setVelocity(kb);
        target.velocityDirty = true;
    }

    /**
     * Finds Elara's active combat weapon (checking MAINHAND first, and also her backpack when floating
     * open-handed in Form 2 so she never loses weapon damage or Sharpness/Fire Aspect bonuses!).
     */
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
     * Computes Elara's effective combat power including `EntityAttributes.ATTACK_DAMAGE` (Strength potions,
     * Sanctuary buff, Curios, and held weapon modifiers) PLUS stowed weapon modifiers when open-handed in Form 2!
     */
    public static float baseWeaponAttackPower(ElaraEntity elara) {
        double attrAtk = elara.getAttributeValue(EntityAttributes.ATTACK_DAMAGE);
        ItemStack held = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        ItemStack best = activeWeaponStack(elara);
        // If best weapon is stowed in bag (e.g. Form 2 open-handed posture), add its weapon bonus on top of bare-hand base!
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
        return (float) Math.max(ConfigManager.get().behavior.rangedDamage, attrAtk);
    }

    /**
     * Deals ability/projectile damage scaled by Elara's weapon `ATTACK_DAMAGE` AND triggers full weapon
     * enchantments (`EnchantmentHelper.getDamage` for Sharpness/Smite/etc. + `onTargetDamaged` for Fire Aspect/Looting)!
     */
    public static boolean dealAbilityDamage(ServerWorld sw, ElaraEntity elara, LivingEntity target,
                                            float skillMultiplier, Entity directProjectile) {
        if (target == null || !target.isAlive()) return false;
        float rawDmg = baseWeaponAttackPower(elara) * skillMultiplier;
        ItemStack weapon = activeWeaponStack(elara);
        DamageSource src = directProjectile != null
            ? sw.getDamageSources().indirectMagic(directProjectile, elara)
            : sw.getDamageSources().mobAttack(elara);
        float enchantedDmg = !weapon.isEmpty()
            ? EnchantmentHelper.getDamage(sw, weapon, target, src, rawDmg)
            : rawDmg;
        boolean hit = target.damage(sw, src, enchantedDmg);
        if (hit && !weapon.isEmpty()) {
            EnchantmentHelper.onTargetDamaged(sw, target, src, weapon);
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
