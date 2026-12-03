package xyz.apollodorus.elara.combat;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.List;

/**
 * Elara Form 2 (星穹觉醒 · Astral Sovereign Form) — original levitating Celestial Constellation combat kit!
 * Original celestial combat kit: golden-sapphire star arrays,
 * crossing celestial slashes, 5-point locking starlight circles, and orbital Starfall Pillars!
 * <ul>
 *   <li><b>1A 星芒齐射</b> — sweeping hand fan firing 3 homing golden-sapphire Astral Daggers.</li>
 *   <li><b>2A 星轨交叉</b> — crossed-arm slash carving a radiant X-shaped Star Rift through the target.</li>
 *   <li><b>3A 星阵聚光</b> — draws a floating 5-point Star Array above the target that locks &amp; pulses beams down.</li>
 *   <li><b>4A 天穹星陨</b> — calls down a towering Grand Starfall Pillar (zero terrain destruction, +1 星辉印记).</li>
 *   <li><b>Skill E 星河审判 (Astral Judgment)</b> — consumes all held 星辉印记 (0..3) for an orbital constellation barrage!</li>
 * </ul>
 */
public final class AstralAbilities {
    private AstralAbilities() {}

    public static final int SAPPHIRE  = 0x4E92FF;
    public static final int CYAN_GLOW = 0x8CE2FF;
    public static final int STAR_GOLD = 0xFFE082;
    public static final int PURE_WHT  = 0xFFFFFF;

    /** 1A (星芒齐射): Fan of 3 homing golden-sapphire Astral Daggers. */
    public static void castCombo1(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_1A, 12);
        float perDmg = (float) (ConfigManager.get().behavior.rangedDamage * 0.55);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            AbilityManager.delay(sw, sw.getTime() + idx * 2L, () -> {
                if (elara.isAlive() && target.isAlive()) {
                    StarlightAbilities.fireBolt(sw, elara, target, perDmg, false, true, 1.9f, 3.2f);
                }
            });
        }
        sw.playSound(null, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.65f);
    }

    /** 2A (星轨交叉): Cross-arm slash carving an X-shaped Golden-Sapphire Star Rift through the target. */
    public static void castCombo2(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_2A, 16);
        float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 1.65);
        Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
        Vec3d dir = c.subtract(elara.getEntityPos());
        Vec3d right = new Vec3d(-dir.z, 0, dir.x);
        if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
        right = right.normalize();

        // Draw dramatic X-slash in 3D space at target
        double len = 2.2;
        StarlightAbilities.drawStarBeam(sw, c.add(right.multiply(-len)).add(0, len * 0.65, 0),
            c.add(right.multiply(len)).add(0, -len * 0.65, 0), STAR_GOLD);
        StarlightAbilities.drawStarBeam(sw, c.add(right.multiply(-len)).add(0, -len * 0.65, 0),
            c.add(right.multiply(len)).add(0, len * 0.65, 0), CYAN_GLOW);

        sw.playSound(null, c.x, c.y, c.z, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.1f, 1.4f);
        sw.playSound(null, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 1.0f, 1.7f);

        if (target.isAlive()) {
            target.damage(sw, sw.getDamageSources().indirectMagic(elara, elara), dmg);
        }
        StarlightAbilities.damageNearbyHostiles(sw, elara, c, 3.2, dmg * 0.7f, target);
        sw.spawnParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 16, 0.6, 0.6, 0.6, 0.08);
    }

    /** 3A (星阵聚光): Floating 5-Point Star Array above the target locking & pulsing beams downward. */
    public static void castCombo3(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_3A, 18);
        float pulseDmg = (float) (ConfigManager.get().behavior.rangedDamage * 0.75);
        Vec3d anchor = target.getEntityPos();
        long t0 = sw.getTime();
        int dur = 36;

        sw.playSound(null, anchor.x, anchor.y + 3.0, anchor.z, SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.85f, 1.55f);

        AbilityManager.schedule(sw, t0 + dur, () -> {
            long age = sw.getTime() - t0;
            Vec3d c = target.isAlive() ? target.getEntityPos() : anchor;
            double skyY = c.y + 4.0;
            double spin = age * 0.09;
            // Draw 5-point celestial pentagram star in the sky above target
            Vec3d[] pts = new Vec3d[5];
            for (int i = 0; i < 5; i++) {
                double a = spin + i * (Math.PI * 2 / 5);
                pts[i] = new Vec3d(c.x + Math.cos(a) * 2.2, skyY, c.z + Math.sin(a) * 2.2);
            }
            if (age % 2 == 0) {
                for (int i = 0; i < 5; i++) {
                    Vec3d a = pts[i], b = pts[(i + 2) % 5];
                    for (int s = 0; s <= 4; s++) {
                        Vec3d p = a.lerp(b, s / 4.0);
                        sw.spawnParticles(new DustParticleEffect(s % 2 == 0 ? STAR_GOLD : CYAN_GLOW, 1.0f), p.x, p.y, p.z, 1, 0, 0, 0, 0);
                    }
                }
            }
            // Pulse starlight beams down every 12 ticks (3 times total)
            if (age == 10 || age == 22 || age == 34) {
                StarlightAbilities.drawStarBeam(sw, new Vec3d(c.x, skyY, c.z), c.add(0, 0.4, 0), STAR_GOLD);
                List<Entity> mobs = sw.getOtherEntities(elara, Box.of(c, 6.0, 5.0, 6.0),
                    e -> e instanceof HostileEntity && e.isAlive());
                for (Entity e : mobs) {
                    LivingEntity le = (LivingEntity) e;
                    le.damage(sw, sw.getDamageSources().indirectMagic(elara, elara), pulseDmg);
                    le.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 35, 2));
                }
                sw.playSound(null, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.9f, 1.35f);
            }
        });
    }

    /** 4A (天穹星陨): Towering Grand Starfall Pillar (white-gold core + sapphire shockwave ring, zero terrain damage, +1 星辉印记). */
    public static void castCombo4(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_4A, 18);
        float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 2.1);
        Vec3d locked = target.getEntityPos();

        // Telegraph starlight circle on ground
        for (int i = 0; i < 20; i++) {
            double a = i * (Math.PI * 2 / 20);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.3f), locked.x + Math.cos(a) * 3.2, locked.y + 0.15, locked.z + Math.sin(a) * 3.2, 1, 0, 0, 0, 0);
        }
        sw.playSound(null, locked.x, locked.y, locked.z, SoundEvents.BLOCK_BEACON_AMBIENT, SoundCategory.PLAYERS, 1.0f, 1.7f);

        AbilityManager.delay(sw, sw.getTime() + 9L, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos() : locked;
            // Towering vertical starfall light pillar (height 11 blocks)
            for (double h = 0.0; h <= 11.0; h += 0.45) {
                sw.spawnParticles(new DustParticleEffect(PURE_WHT, 1.8f), c.x, c.y + h, c.z, 2, 0.18, 0.05, 0.18, 0);
                sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.6f), c.x, c.y + h, c.z, 2, 0.35, 0.05, 0.35, 0);
                sw.spawnParticles(new DustParticleEffect(SAPPHIRE, 1.4f), c.x, c.y + h, c.z, 2, 0.55, 0.05, 0.55, 0);
            }
            // Ground shockwave ring
            for (int i = 0; i < 32; i++) {
                double a = i * (Math.PI * 2 / 32);
                sw.spawnParticles(new DustParticleEffect(CYAN_GLOW, 1.6f), c.x + Math.cos(a) * 3.8, c.y + 0.25, c.z + Math.sin(a) * 3.8, 1, 0, 0.1, 0, 0.02);
                sw.spawnParticles(ParticleTypes.END_ROD, c.x + Math.cos(a) * 2.2, c.y + 0.4, c.z + Math.sin(a) * 2.2, 1, 0, 0.18, 0, 0.04);
            }
            sw.spawnParticles(ParticleTypes.FIREWORK, c.x, c.y + 1.0, c.z, 28, 1.2, 0.8, 1.2, 0.12);
            sw.playSound(null, c.x, c.y, c.z, SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.2f, 0.95f);
            sw.playSound(null, c.x, c.y, c.z, SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 0.9f, 1.4f);

            if (target.isAlive()) target.damage(sw, sw.getDamageSources().indirectMagic(elara, elara), dmg);
            StarlightAbilities.damageNearbyHostiles(sw, elara, c.add(0, 1.0, 0), 4.2, dmg * 0.85f, target);
        });
        elara.addStarSigil(1);
    }

    /**
     * Form 2 Skill E (星河审判 · Astral Judgment): Consumes all held 星辉印记 (Star Sigils, 0..3)
     * to unleash a dramatic orbital Constellation Beam Barrage scaling with consumed sigils!
     */
    public static void castAstralJudgment(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_SKILL, 24);
        int sigils = elara.consumeAllStarSigils();
        int beamCount = 3 + sigils * 2; // 3 / 5 / 7 / 9 orbital beams!
        float scaleMult = 1.0f + sigils * 0.42f;
        float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 1.45 * scaleMult);
        Vec3d locked = target.getEntityPos();
        long now = sw.getTime();

        sw.playSound(null, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.2f, 1.3f);

        for (int i = 0; i < beamCount; i++) {
            final int idx = i;
            AbilityManager.delay(sw, now + 4L + idx * 2L, () -> {
                if (!elara.isAlive()) return;
                Vec3d center = target.isAlive() ? target.getEntityPos() : locked;
                double ang = idx * (Math.PI * 2 / beamCount);
                double rad = (idx == beamCount - 1) ? 0.0 : (1.2 + (idx % 2) * 1.3);
                Vec3d hit = center.add(Math.cos(ang) * rad, 0.3, Math.sin(ang) * rad);
                Vec3d sky = hit.add(Math.cos(ang) * 1.5, 9.0, Math.sin(ang) * 1.5);
                StarlightAbilities.drawStarBeam(sw, sky, hit, idx % 2 == 0 ? STAR_GOLD : CYAN_GLOW);
                sw.spawnParticles(ParticleTypes.END_ROD, hit.x, hit.y, hit.z, 8, 0.3, 0.3, 0.3, 0.08);
                sw.playSound(null, hit.x, hit.y, hit.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 0.8f, 1.15f + (idx % 4) * 0.15f);
                StarlightAbilities.damageNearbyHostiles(sw, elara, hit, 2.8, dmg * 0.45f, null);
            });
        }
        // Final grand golden star burst
        AbilityManager.delay(sw, now + 8L + beamCount * 2L, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos().add(0, 0.6, 0) : locked.add(0, 0.6, 0);
            sw.spawnParticles(ParticleTypes.FIREWORK, c.x, c.y, c.z, 36, 1.5, 1.0, 1.5, 0.15);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.9f), c.x, c.y, c.z, 30, 1.8, 0.6, 1.8, 0.05);
            sw.playSound(null, c.x, c.y, c.z, SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.3f, 1.1f);
            if (target.isAlive()) target.damage(sw, sw.getDamageSources().indirectMagic(elara, elara), dmg * 0.9f);
        });
    }
}
