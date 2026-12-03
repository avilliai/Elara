package xyz.apollodorus.elara.combat;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.projectile.StarBoltEntity;

import java.util.List;

/**
 * Elara Form 1 (晨星形态 · Dawnstar Form) — original Starlight Staff 4-hit combo & Starveil Waltz skill.
 * Zero bubble / void motifs; purely celestial ice-blue, cloud-white, and warm starlight-gold!
 * <ul>
 *   <li><b>1A 星屑轻挥</b> — diagonal staff arc firing twin swift Starlight Bolts.</li>
 *   <li><b>2A 双星回旋</b> — reverse flourish launching twin crossing crescent star arcs.</li>
 *   <li><b>3A 星环定影</b> — overhead staff poise projecting an orbiting Star-Halo that slows &amp; strikes.</li>
 *   <li><b>4A 落星连奏</b> — upward flourish calling a 3-star shooting star volley (+1 星辉印记).</li>
 *   <li><b>Skill E 星纱庇护 (Starveil Waltz)</b> — expanding ice-blue starlight ring pushing back crowding mobs
 *       and granting Elara &amp; the player brief Speed + Regeneration!</li>
 * </ul>
 */
public final class StarlightAbilities {
    private StarlightAbilities() {}

    public static final int ICE_BLUE  = 0x7EC8FF;
    public static final int CLOUD_WHT = 0xF0F7FF;
    public static final int STAR_GOLD = 0xFFE28A;

    /** 1A (星屑轻挥): Twin swift starlight bolts + glittering staff-sweep arc. */
    public static void castCombo1(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_1A, 12);
        float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 0.65);
        spawnStaffArc(sw, elara, 1.0);
        fireBolt(sw, elara, target, dmg, false, false, 1.75f, 1.5f);
        AbilityManager.delay(sw, sw.getTime() + 3, () -> {
            if (elara.isAlive() && target.isAlive()) {
                fireBolt(sw, elara, target, dmg, false, false, 1.85f, 1.2f);
            }
        });
        sw.playSound(null, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.9f, 1.45f);
    }

    /** 2A (双星回旋): Twin curved crossing crescent star arcs converging on the target with a chime burst. */
    public static void castCombo2(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_2A, 14);
        float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 1.15);
        Vec3d start = elara.getEyePos().add(0, -0.15, 0);
        Vec3d end = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
        Vec3d dir = end.subtract(start);
        Vec3d fwd = dir.lengthSquared() < 1e-4 ? elara.getRotationVector() : dir.normalize();
        Vec3d side = new Vec3d(-fwd.z, 0, fwd.x);
        if (side.lengthSquared() < 1e-4) side = new Vec3d(1, 0, 0);
        final Vec3d right = side.normalize();

        final long t0 = sw.getTime();
        final int dur = 10;
        AbilityManager.schedule(sw, t0 + dur, () -> {
            double u = (sw.getTime() - t0) / (double) dur;
            if (u > 1.0) return;
            Vec3d tgt = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.5, 0) : end;
            Vec3d mid = start.lerp(tgt, u);
            double spread = Math.sin(u * Math.PI) * 1.35;
            Vec3d pL = mid.add(right.multiply(-spread)).add(0, Math.sin(u * Math.PI) * 0.35, 0);
            Vec3d pR = mid.add(right.multiply(spread)).add(0, Math.sin(u * Math.PI) * 0.35, 0);
            sw.spawnParticles(new DustParticleEffect(ICE_BLUE, 1.3f), pL.x, pL.y, pL.z, 2, 0.04, 0.04, 0.04, 0);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.2f), pR.x, pR.y, pR.z, 2, 0.04, 0.04, 0.04, 0);
            sw.spawnParticles(ParticleTypes.END_ROD, pL.x, pL.y, pL.z, 1, 0, 0, 0, 0);
            sw.spawnParticles(ParticleTypes.END_ROD, pR.x, pR.y, pR.z, 1, 0, 0, 0, 0);
        });

        AbilityManager.delay(sw, t0 + dur, () -> {
            if (!target.isAlive()) return;
            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
            target.damage(sw, sw.getDamageSources().indirectMagic(elara, elara), dmg);
            damageNearbyHostiles(sw, elara, c, 2.2, dmg * 0.45f, target);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.4f), c.x, c.y, c.z, 14, 0.4, 0.4, 0.4, 0.05);
            sw.spawnParticles(new DustParticleEffect(CLOUD_WHT, 1.2f), c.x, c.y, c.z, 10, 0.35, 0.35, 0.35, 0.05);
            sw.playSound(null, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 0.9f, 1.6f);
        });
        sw.playSound(null, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.8f, 1.55f);
    }

    /** 3A (星环定影): Projects a spinning Celestial Star-Halo around the target, slowing & converging 3 orbiting starlights. */
    public static void castCombo3(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_3A, 18);
        float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 1.25);
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 55, 2));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 55, 0, false, false));

        final long t0 = sw.getTime();
        final int dur = 24;
        AbilityManager.schedule(sw, t0 + dur, () -> {
            if (!target.isAlive()) return;
            long age = sw.getTime() - t0;
            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
            double r = Math.max(0.85, 1.45 - (age / (double) dur) * 0.6);
            double spin = age * 0.28;
            for (int i = 0; i < 12; i++) {
                double a = spin + i * (Math.PI * 2 / 12);
                double px = c.x + Math.cos(a) * r;
                double pz = c.z + Math.sin(a) * r;
                int col = (i % 4 == 0) ? STAR_GOLD : ICE_BLUE;
                sw.spawnParticles(new DustParticleEffect(col, 1.15f), px, c.y, pz, 1, 0, 0, 0, 0);
            }
            // 3 bright orbiting star needles
            for (int k = 0; k < 3; k++) {
                double a = -spin * 1.4 + k * (Math.PI * 2 / 3);
                sw.spawnParticles(ParticleTypes.END_ROD, c.x + Math.cos(a) * r, c.y + 0.15, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
            }
        });
        AbilityManager.delay(sw, t0 + dur, () -> {
            if (!target.isAlive()) return;
            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
            target.damage(sw, sw.getDamageSources().indirectMagic(elara, elara), dmg);
            damageNearbyHostiles(sw, elara, c, 2.8, dmg * 0.6f, target);
            sw.spawnParticles(ParticleTypes.FIREWORK, c.x, c.y, c.z, 12, 0.35, 0.35, 0.35, 0.08);
            sw.playSound(null, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 1.0f, 1.5f);
        });
        sw.playSound(null, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.25f);
    }

    /** 4A (落星连奏): Calls a 3-star shooting star volley from slightly above, granting +1 星辉印记 (Star Sigil)! */
    public static void castCombo4(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_4A, 16);
        float perStarDmg = (float) (ConfigManager.get().behavior.rangedDamage * 0.85);
        long now = sw.getTime();
        Vec3d baseTarget = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);

        for (int s = 0; s < 3; s++) {
            final int idx = s;
            AbilityManager.delay(sw, now + idx * 4L, () -> {
                Vec3d impact = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.4, 0) : baseTarget;
                double ox = (idx - 1) * 1.4;
                double oz = (idx == 1 ? 1.0 : -0.8);
                Vec3d skyStart = impact.add(ox, 6.5, oz);
                drawStarBeam(sw, skyStart, impact, idx == 1 ? STAR_GOLD : ICE_BLUE);
                if (target.isAlive()) {
                    target.damage(sw, sw.getDamageSources().indirectMagic(elara, elara), perStarDmg);
                }
                damageNearbyHostiles(sw, elara, impact, 3.0, perStarDmg * 0.75f, target);
                sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.5f), impact.x, impact.y, impact.z, 14, 0.6, 0.4, 0.6, 0.06);
                sw.spawnParticles(new DustParticleEffect(ICE_BLUE, 1.4f), impact.x, impact.y, impact.z, 14, 0.6, 0.4, 0.6, 0.06);
                sw.spawnParticles(ParticleTypes.END_ROD, impact.x, impact.y, impact.z, 8, 0.4, 0.3, 0.4, 0.08);
                sw.playSound(null, impact.x, impact.y, impact.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 0.9f, 1.2f + idx * 0.15f);
            });
        }
        elara.addStarSigil(1);
    }

    /**
     * Skill E (星纱庇护 · Starveil Waltz): Graceful twirl expanding an Ice-Blue & Gold Starlight Ring
     * that pushes back crowding hostiles, deals AoE damage, grants +1 星辉印记, and refreshes brief
     * Speed + Regeneration on Elara and nearby owner!
     */
    public static void castStarveilWaltz(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_SKILL, 20);
        float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 1.45);
        Vec3d origin = elara.getEntityPos().add(0, 0.8, 0);

        // Ally blessing: gentle Starlight grace for Elara & owner
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 100, 0, false, false, true));
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 60, 0, false, false, true));
        PlayerEntity owner = elara.getOwner();
        if (owner != null && owner.squaredDistanceTo(elara) <= 144.0) {
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 100, 0, false, false, true));
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 60, 0, false, false, true));
        }

        sw.playSound(null, origin.x, origin.y, origin.z, SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 0.95f, 1.45f);

        long t0 = sw.getTime();
        for (int wave = 1; wave <= 3; wave++) {
            final double radius = wave * 2.1;
            AbilityManager.delay(sw, t0 + wave * 3L, () -> {
                if (!elara.isAlive()) return;
                Vec3d c = elara.getEntityPos().add(0, 0.65, 0);
                int pts = 24;
                for (int i = 0; i < pts; i++) {
                    double a = i * (Math.PI * 2 / pts);
                    double px = c.x + Math.cos(a) * radius;
                    double pz = c.z + Math.sin(a) * radius;
                    sw.spawnParticles(new DustParticleEffect(i % 3 == 0 ? STAR_GOLD : ICE_BLUE, 1.35f), px, c.y, pz, 1, 0, 0, 0, 0);
                    if (i % 6 == 0) sw.spawnParticles(ParticleTypes.END_ROD, px, c.y + 0.15, pz, 1, 0, 0.05, 0, 0.02);
                }
                List<Entity> mobs = sw.getOtherEntities(elara, Box.of(c, radius * 2 + 1.0, 3.5, radius * 2 + 1.0),
                    e -> e instanceof HostileEntity && e.isAlive());
                for (Entity e : mobs) {
                    LivingEntity le = (LivingEntity) e;
                    le.damage(sw, sw.getDamageSources().indirectMagic(elara, elara), dmg * 0.55f);
                    Vec3d away = e.getEntityPos().subtract(c);
                    if (away.lengthSquared() > 1e-4) {
                        Vec3d push = away.normalize().multiply(0.65).add(0, 0.22, 0);
                        le.setVelocity(push);
                        le.velocityDirty = true;
                    }
                    le.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 50, 1));
                }
            });
        }
        elara.addStarSigil(1);
    }

    // ---- Shared Starlight Helpers ----

    static void fireBolt(ServerWorld sw, ElaraEntity elara, LivingEntity target, float dmg,
                         boolean slow, boolean astralGold, float speed, float divergence) {
        StarBoltEntity bolt = new StarBoltEntity(sw, elara);
        bolt.configure(dmg, slow, astralGold);
        double homing = ConfigManager.get().behavior.starBoltHoming;
        if (astralGold && homing > 0.0) bolt.setHoming(target, homing);
        double sx = elara.getX(), sy = elara.getEyeY() - 0.15, sz = elara.getZ();
        bolt.setPosition(sx, sy, sz);
        double tx = target.getX() - sx;
        double ty = (target.getY() + target.getHeight() * 0.5) - sy;
        double tz = target.getZ() - sz;
        bolt.setVelocity(tx, ty, tz, speed, divergence);
        sw.spawnEntity(bolt);
    }

    static void drawStarBeam(ServerWorld sw, Vec3d from, Vec3d to, int color) {
        double dist = from.distanceTo(to);
        int steps = Math.max(8, (int) (dist * 3.0));
        DustParticleEffect dust = new DustParticleEffect(color, 1.35f);
        DustParticleEffect white = new DustParticleEffect(CLOUD_WHT, 0.9f);
        for (int i = 0; i <= steps; i++) {
            Vec3d p = from.lerp(to, i / (double) steps);
            sw.spawnParticles(dust, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0);
            if (i % 3 == 0) sw.spawnParticles(white, p.x, p.y, p.z, 1, 0.01, 0.01, 0.01, 0);
        }
    }

    private static void spawnStaffArc(ServerWorld sw, ElaraEntity elara, double scale) {
        Vec3d eye = elara.getEyePos().add(0, -0.25, 0);
        Vec3d fwd = elara.getRotationVector().normalize();
        Vec3d right = new Vec3d(-fwd.z, 0, fwd.x);
        if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
        right = right.normalize();
        for (int i = -4; i <= 4; i++) {
            double frac = i / 4.0;
            Vec3d p = eye.add(fwd.multiply(1.1 * scale)).add(right.multiply(frac * 0.95 * scale)).add(0, frac * 0.35 * scale, 0);
            sw.spawnParticles(new DustParticleEffect(i % 2 == 0 ? ICE_BLUE : STAR_GOLD, 1.0f), p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    static void damageNearbyHostiles(ServerWorld sw, ElaraEntity elara, Vec3d c, double r, float dmg, Entity exclude) {
        List<Entity> mobs = sw.getOtherEntities(elara, Box.of(c, r * 2, r * 2, r * 2),
            e -> e instanceof HostileEntity && e.isAlive());
        double r2 = r * r;
        for (Entity e : mobs) {
            if (e == exclude) continue;
            Vec3d mid = e.getEntityPos().add(0, e.getHeight() * 0.5, 0);
            if (mid.squaredDistanceTo(c) <= r2) {
                ((LivingEntity) e).damage(sw, sw.getDamageSources().indirectMagic(elara, elara), dmg);
            }
        }
    }
}
