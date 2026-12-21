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
 * Elara Form 1 (晨星樱舞 · Dawnstar Sakura Form) — Boss-grade 5-hit Sakura-Starlight Staff Combo &amp; Starveil Waltz:
 * <ul>
 *   <li><b>1A 樱星横挥</b> — diagonal staff slash firing twin swift Starlight Bolts + cherry blossom arc.</li>
 *   <li><b>2A 双月樱弧</b> — reverse flourish launching twin crossing sakura-gold crescent ribbons + sweep burst.</li>
 *   <li><b>3A 落樱华尔兹</b> — agile 360° pirouette casting a spinning Sakura-Starlight Halo that slows &amp; strikes.</li>
 *   <li><b>4A 流星追影</b> — leaps/flourishes calling 3 staggered shooting stars streaked with falling cherry petals.</li>
 *   <li><b>5A 终结·星樱花绽</b> — staff-plant finisher blooming a 5-petal Cherry Blossom Mandala + sakura geyser (+1 星辉印记).</li>
 *   <li><b>Skill 星纱樱舞 (Starveil Sakura Waltz)</b> — 720° ribbon spin expanding triple sakura-starlight rings, pushing mobs back &amp; blessing Elara + owner!</li>
 * </ul>
 */
public final class StarlightAbilities {
    private StarlightAbilities() {}

    public static final int ICE_BLUE    = 0x7EC8FF;
    public static final int CLOUD_WHT   = 0xF0F7FF;
    public static final int STAR_GOLD   = 0xFFE28A;
    public static final int SAKURA_PINK = 0xFFB7D5;
    public static final int BLOSSOM_WHT = 0xFFF2F8;

    /** 1A (樱星横挥): Twin swift starlight bolts + glittering ice-blue &amp; sakura staff-sweep arc. */
    public static void castCombo1(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_1A, 13);
        float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 0.72);
        spawnStaffArc(sw, elara, 1.15);
        fireBolt(sw, elara, target, dmg, false, false, 1.8f, 1.4f);
        AbilityManager.delay(sw, sw.getTime() + 3, () -> {
            if (elara.isAlive() && target.isAlive()) {
                fireBolt(sw, elara, target, dmg, false, false, 1.9f, 1.1f);
            }
        });
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.7f, 1.65f);
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.9f, 1.45f);
    }

    /** 2A (双月樱弧): Twin curved crossing sakura &amp; gold crescent ribbons converging with a blossom slash! */
    public static void castCombo2(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_2A, 15);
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
            double spread = Math.sin(u * Math.PI) * 1.45;
            Vec3d pL = mid.add(right.multiply(-spread)).add(0, Math.sin(u * Math.PI) * 0.4, 0);
            Vec3d pR = mid.add(right.multiply(spread)).add(0, Math.sin(u * Math.PI) * 0.4, 0);
            sw.spawnParticles(new DustParticleEffect(SAKURA_PINK, 1.35f), pL.x, pL.y, pL.z, 2, 0.04, 0.04, 0.04, 0);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.25f), pR.x, pR.y, pR.z, 2, 0.04, 0.04, 0.04, 0);
            sw.spawnParticles(ParticleTypes.END_ROD, pL.x, pL.y, pL.z, 1, 0, 0, 0, 0);
            if (sw.getTime() % 2 == 0) {
                sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, pR.x, pR.y, pR.z, 2, 0.08, 0.08, 0.08, 0.02);
            }
        });

        AbilityManager.delay(sw, t0 + dur, () -> {
            if (!target.isAlive()) return;
            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
            ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.22f, null);
            damageNearbyHostiles(sw, elara, c, 2.5, 1.22f * 0.5f, target);
            sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 2, 0.25, 0.2, 0.25, 0);
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, c.x, c.y, c.z, 14, 0.45, 0.45, 0.45, 0.08);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.4f), c.x, c.y, c.z, 12, 0.4, 0.4, 0.4, 0.05);
            sw.spawnParticles(new DustParticleEffect(BLOSSOM_WHT, 1.2f), c.x, c.y, c.z, 10, 0.35, 0.35, 0.35, 0.05);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 0.9f, 1.6f);
        });
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.85f, 1.55f);
    }

    /** 3A (落樱华尔兹): 360° pirouette spin scattering cherry petals &amp; locking a spinning Sakura-Starlight Halo around the target! */
    public static void castCombo3(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_3A, 18);
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 60, 2));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 60, 0, false, false));

        // Immediate blossom cyclone around Elara during her 360° waltz spin
        sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, elara.getX(), elara.getY() + 1.0, elara.getZ(), 16, 0.7, 0.4, 0.7, 0.08);

        final long t0 = sw.getTime();
        final int dur = 20;
        AbilityManager.schedule(sw, t0 + dur, () -> {
            if (!target.isAlive()) return;
            long age = sw.getTime() - t0;
            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
            double r = Math.max(0.75, 1.6 - (age / (double) dur) * 0.8);
            double spin = age * 0.34;
            for (int i = 0; i < 12; i++) {
                double a = spin + i * (Math.PI * 2 / 12);
                double px = c.x + Math.cos(a) * r;
                double pz = c.z + Math.sin(a) * r;
                int col = (i % 3 == 0) ? STAR_GOLD : ((i % 3 == 1) ? SAKURA_PINK : ICE_BLUE);
                sw.spawnParticles(new DustParticleEffect(col, 1.15f), px, c.y, pz, 1, 0, 0, 0, 0);
            }
            if (age % 2 == 0) {
                for (int k = 0; k < 3; k++) {
                    double a = -spin * 1.4 + k * (Math.PI * 2 / 3);
                    sw.spawnParticles(ParticleTypes.END_ROD, c.x + Math.cos(a) * r, c.y + 0.15, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
                }
                sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, c.x, c.y + 0.35, c.z, 3, r * 0.5, 0.25, r * 0.5, 0.03);
            }
        });
        AbilityManager.delay(sw, t0 + dur, () -> {
            if (!target.isAlive()) return;
            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
            ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.32f, null);
            damageNearbyHostiles(sw, elara, c, 3.0, 1.32f * 0.62f, target);
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, c.x, c.y, c.z, 18, 0.55, 0.45, 0.55, 0.1);
            sw.spawnParticles(ParticleTypes.FIREWORK, c.x, c.y, c.z, 12, 0.35, 0.35, 0.35, 0.08);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 1.0f, 1.55f);
        });
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.3f);
    }

    /** 4A (流星追影): Calls a 3-star angled Sakura-Starlight shooting star volley from above! */
    public static void castCombo4(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_4A, 16);
        long now = sw.getTime();
        Vec3d baseTarget = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);

        for (int s = 0; s < 3; s++) {
            final int idx = s;
            AbilityManager.delay(sw, now + idx * 4L, () -> {
                Vec3d impact = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.4, 0) : baseTarget;
                double ox = (idx - 1) * 1.5;
                double oz = (idx == 1 ? 1.1 : -0.9);
                Vec3d skyStart = impact.add(ox, 6.8, oz);
                int beamCol = idx == 1 ? STAR_GOLD : (idx == 0 ? SAKURA_PINK : ICE_BLUE);
                drawStarBeam(sw, skyStart, impact, beamCol);
                if (target.isAlive()) {
                    ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 0.90f, null);
                }
                damageNearbyHostiles(sw, elara, impact, 3.0, 0.90f * 0.72f, target);
                sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, impact.x, impact.y + 0.3, impact.z, 10, 0.55, 0.35, 0.55, 0.08);
                sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.5f), impact.x, impact.y, impact.z, 12, 0.6, 0.4, 0.6, 0.06);
                sw.spawnParticles(new DustParticleEffect(SAKURA_PINK, 1.35f), impact.x, impact.y, impact.z, 12, 0.6, 0.4, 0.6, 0.06);
                sw.spawnParticles(ParticleTypes.END_ROD, impact.x, impact.y, impact.z, 8, 0.4, 0.3, 0.4, 0.08);
                ElaraCombatEngine.playSfx(sw, impact.x, impact.y, impact.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 0.9f, 1.25f + idx * 0.15f);
            });
        }
    }

    /**
     * 5A (终结·星樱花绽 · Five-Petal Sakura Blossom Finisher):
     * Boss-spec Form 1 combo finisher! Plants her Starbell Staff with a sharp chime, blooming a huge
     * 5-petal Cherry Blossom Mandala beneath the enemy before erupting an upward sakura-starlight geyser (+1 星辉印记)!
     */
    public static void castCombo5(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_5A, 20);
        long now = sw.getTime();
        Vec3d locked = target.getEntityPos();

        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(),
            SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.75f);

        // Phase 1 (ticks +0..+5): blooming sakura preview ring beneath target
        AbilityManager.delay(sw, now + 2L, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos() : locked;
            ElaraCombatEngine.spawnSakuraBlossom5Petal(sw, c, 1.85, SAKURA_PINK, BLOSSOM_WHT, false);
        });

        // Phase 2 (tick +7): full 3.5-block 5-petal blossom detonation + upward starlight petal fountain!
        AbilityManager.delay(sw, now + 7L, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos() : locked;
            ElaraCombatEngine.spawnSakuraBlossom5Petal(sw, c, 3.6, SAKURA_PINK, STAR_GOLD, false);
            // Rising vertical sakura-gold fountain column
            for (double dy = 0.2; dy <= 3.6; dy += 0.45) {
                sw.spawnParticles(new DustParticleEffect(dy > 2.0 ? STAR_GOLD : BLOSSOM_WHT, 1.45f),
                    c.x, c.y + dy, c.z, 4, 0.55, 0.12, 0.55, 0.03);
            }
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, c.x, c.y + 1.2, c.z, 34, 1.4, 0.9, 1.4, 0.12);
            sw.spawnParticles(ParticleTypes.FIREWORK, c.x, c.y + 0.8, c.z, 20, 0.9, 0.6, 0.9, 0.1);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.05f, 1.25f);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 1.0f, 1.6f);

            if (target.isAlive()) {
                ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.85f, null);
                Vec3d lift = target.getVelocity();
                target.setVelocity(lift.x * 0.4, Math.max(0.36, lift.y + 0.36), lift.z * 0.4);
                target.velocityDirty = true;
            }
            damageNearbyHostiles(sw, elara, c.add(0, 0.6, 0), 3.9, 1.35f, target);
        });
        elara.addStarSigil(1);
    }

    /**
     * Skill E (星纱樱舞 · Starveil Sakura Waltz): Graceful 720° twirl expanding triple Sakura, Ice-Blue &amp; Gold rings
     * that push crowding hostiles back, deal AoE damage, grant +1 星辉印记, and bless Elara + owner with Speed &amp; Regen!
     */
    public static void castStarveilWaltz(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_SKILL, 22);
        Vec3d origin = elara.getEntityPos().add(0, 0.8, 0);

        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 120, 0, false, false, true));
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 70, 0, false, false, true));
        PlayerEntity owner = elara.getOwner();
        if (owner != null && owner.squaredDistanceTo(elara) <= 144.0) {
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 120, 0, false, false, true));
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 70, 0, false, false, true));
        }

        ElaraCombatEngine.playSfx(sw, origin.x, origin.y, origin.z, SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 0.95f, 1.45f);

        long t0 = sw.getTime();
        for (int wave = 1; wave <= 3; wave++) {
            final int wIdx = wave;
            final double radius = wave * 2.15;
            AbilityManager.delay(sw, t0 + wave * 3L, () -> {
                if (!elara.isAlive()) return;
                Vec3d c = elara.getEntityPos().add(0, 0.65, 0);
                if (wIdx == 2) {
                    ElaraCombatEngine.spawnSakuraBlossom5Petal(sw, elara.getEntityPos(), radius, SAKURA_PINK, STAR_GOLD, false);
                }
                int pts = 28;
                for (int i = 0; i < pts; i++) {
                    double a = i * (Math.PI * 2 / pts);
                    double px = c.x + Math.cos(a) * radius;
                    double pz = c.z + Math.sin(a) * radius;
                    int col = (i % 3 == 0) ? STAR_GOLD : (i % 3 == 1 ? SAKURA_PINK : ICE_BLUE);
                    sw.spawnParticles(new DustParticleEffect(col, 1.35f), px, c.y, pz, 1, 0, 0, 0, 0);
                    if (i % 5 == 0) sw.spawnParticles(ParticleTypes.END_ROD, px, c.y + 0.15, pz, 1, 0, 0.05, 0, 0.02);
                }
                sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, c.x, c.y + 0.4, c.z, 18, radius * 0.55, 0.35, radius * 0.55, 0.08);
                List<Entity> mobs = sw.getOtherEntities(elara, Box.of(c, radius * 2 + 1.0, 3.5, radius * 2 + 1.0),
                    e -> e instanceof HostileEntity && e.isAlive());
                for (Entity e : mobs) {
                    LivingEntity le = (LivingEntity) e;
                    ElaraCombatEngine.dealAbilityDamage(sw, elara, le, 1.55f * 0.58f, null);
                    Vec3d away = e.getEntityPos().subtract(c);
                    if (away.lengthSquared() > 1e-4) {
                        Vec3d push = away.normalize().multiply(0.72).add(0, 0.24, 0);
                        le.setVelocity(push);
                        le.velocityDirty = true;
                    }
                    le.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 55, 1));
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
        for (int i = -5; i <= 5; i++) {
            double frac = i / 5.0;
            Vec3d p = eye.add(fwd.multiply(1.15 * scale)).add(right.multiply(frac * 1.05 * scale)).add(0, frac * 0.42 * scale, 0);
            int col = (i % 3 == 0) ? STAR_GOLD : ((i % 2 == 0) ? SAKURA_PINK : ICE_BLUE);
            sw.spawnParticles(new DustParticleEffect(col, 1.05f), p.x, p.y, p.z, 1, 0, 0, 0, 0);
            if (Math.abs(i) == 3) sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, p.x, p.y, p.z, 2, 0.12, 0.1, 0.12, 0.03);
        }
    }

    static void damageNearbyHostiles(ServerWorld sw, ElaraEntity elara, Vec3d c, double r, float multiplier, Entity exclude) {
        List<Entity> mobs = sw.getOtherEntities(elara, Box.of(c, r * 2, r * 2, r * 2),
            e -> e instanceof HostileEntity && e.isAlive());
        double r2 = r * r;
        for (Entity e : mobs) {
            if (e == exclude) continue;
            Vec3d mid = e.getEntityPos().add(0, e.getHeight() * 0.5, 0);
            if (mid.squaredDistanceTo(c) <= r2) {
                ElaraCombatEngine.dealAbilityDamage(sw, elara, (LivingEntity) e, multiplier, null);
            }
        }
    }
}
