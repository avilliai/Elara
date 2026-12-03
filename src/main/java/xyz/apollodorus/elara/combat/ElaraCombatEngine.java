package xyz.apollodorus.elara.combat;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;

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

    /** Celestial Blink Dodge: leaves a sparkling ice-blue & gold star afterimage and fires a riposte beam. */
    public static boolean tryCelestialDodge(ElaraEntity elara, LivingEntity attacker) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return false;
        long now = sw.getTime();
        long cd = elara.isFormTwo() ? 55L : 100L;
        if (now - LAST_DODGE.getOrDefault(elara.getUuid(), 0L) < cd) return false;

        float chance = elara.isFormTwo() ? 0.65f : 0.32f;
        if (elara.getRandom().nextFloat() > chance) return false;

        LAST_DODGE.put(elara.getUuid(), now);
        elara.playAnim(ElaraEntity.ANIM_DODGE_DASH, 10);

        Vec3d origin = elara.getEntityPos();
        Vec3d away = attacker != null
            ? origin.subtract(attacker.getEntityPos()).normalize()
            : elara.getRotationVector().negate().normalize();
        if (away.lengthSquared() < 1e-3) away = new Vec3d(1, 0, 0);

        spawnStarAfterimage(sw, origin, elara.isFormTwo());

        double dist = elara.isFormTwo() ? 4.2 : 3.4;
        Vec3d dest = origin.add(away.x * dist, 0.25, away.z * dist);
        elara.requestTeleport(dest.x, dest.y, dest.z);

        sw.playSound(null, dest.x, dest.y, dest.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.75f);
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 40, 1, false, false));
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 20, 4, false, false));

        AbilityManager.delay(sw, now + 5L, () -> {
            if (!elara.isAlive()) return;
            LivingEntity tgt = (attacker != null && attacker.isAlive()) ? attacker : elara.getTarget();
            if (tgt != null && tgt.isAlive()) {
                executeStarRiposte(sw, elara, tgt);
            }
        });
        return true;
    }

    /** Form 2 Aerial Star-Step: gracefully glides to an optimal elevated firing vantage. */
    public static boolean tryFormTwoStarStep(ElaraEntity elara, LivingEntity target) {
        if (!elara.isFormTwo() || !(elara.getEntityWorld() instanceof ServerWorld sw) || target == null || !target.isAlive()) {
            return false;
        }
        long now = sw.getTime();
        if (now - LAST_DASH.getOrDefault(elara.getUuid(), 0L) < 70L) return false;

        double dist = elara.distanceTo(target);
        boolean canSee = elara.canSee(target);
        if (dist <= 7.5 && canSee) return false;
        if (dist > 30.0) return false;

        LAST_DASH.put(elara.getUuid(), now);
        elara.playAnim(ElaraEntity.ANIM_DODGE_DASH, 10);

        Vec3d from = elara.getEntityPos();
        Vec3d to = target.getEntityPos();
        Vec3d dir = to.subtract(from).normalize();
        spawnStarAfterimage(sw, from, true);

        Vec3d dest = to.subtract(dir.multiply(4.2)).add(0, 2.5, 0);
        // Clamp aerial dash destination downward if cave ceiling blocks headroom!
        for (int step = 0; step < 6; step++) {
            if (sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(dest))) break;
            dest = dest.subtract(0, 0.5, 0);
        }
        if (!sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(dest))) {
            return false;
        }
        elara.requestTeleport(dest.x, dest.y, dest.z);

        StarlightAbilities.drawStarBeam(sw, from.add(0, 1.0, 0), dest.add(0, 1.0, 0), AstralAbilities.STAR_GOLD);
        sw.playSound(null, dest.x, dest.y, dest.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.9f, 1.6f);
        return true;
    }

    /** Dual-form Skill E dispatcher (10s per-entity cooldown). */
    public static boolean tryCastSkill(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        long now = sw.getTime();
        if (now - LAST_SKILL.getOrDefault(elara.getUuid(), 0L) < 200L) return false;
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
        sw.playSound(null, to.x, to.y, to.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 1.0f, 1.5f);

        float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 2.0);
        target.damage(sw, sw.getDamageSources().indirectMagic(elara, elara), dmg);
        Vec3d kb = to.subtract(from).normalize().multiply(0.95).add(0, 0.22, 0);
        target.setVelocity(kb);
        target.velocityDirty = true;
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
