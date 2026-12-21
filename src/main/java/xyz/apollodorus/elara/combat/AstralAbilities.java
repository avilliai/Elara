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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Elara Form 2 (夜樱星穹 · Night-Sakura Astral Sovereign) — Boss-Spec 6-Hit Constellation &amp; Sakura Combat Kit:
 * <ul>
 *   <li><b>1A 星芒樱羽</b> — sweeping hand fan firing 3 homing golden-sapphire Astral Daggers with sakura &amp; cosmic-black wakes.</li>
 *   <li><b>2A 夜樱十字斩</b> — rapid cross-arm saber double-slash carving a radiant X-shaped Sakura-Gold-Cyan Star Rift.</li>
 *   <li><b>3A 三连星矛</b> — materializes 3 crisp floating flanking Star-Sakura Lances fired in rapid 3-tick staggered piercing volleys.</li>
 *   <li><b>4A 苍穹星枪</b> — locks onto 3A's target with a razor targeting laser before blasting an angled White-Gold + Sapphire + Night-Sakura + Obsidian railgun lance (+1 星辉印记).</li>
 *   <li><b>5A 樱陨星环刃</b> — Boss Orbital Chakram: expands 6 spinning Sakura-Starlight blades around the enemy before snapping all 6 violently inward in a petal vortex!</li>
 *   <li><b>6A 终结·千樱星瀑</b> — Boss-Spec Cataclysm Finisher: converging 3-lance diagonal barrage synchronized with a blooming 5-Petal Night-Sakura Mandala (+2 星辉印记)!</li>
 *   <li><b>Skill 奥义·星河夜樱审判</b> — consumes all held 星辉印记 (0..3) for a brief aerial suspension + 5/7/9/11 spiraling orbital spears + colossal 5-Petal Night-Sakura Supernova!</li>
 * </ul>
 */
public final class AstralAbilities {
    private AstralAbilities() {}

    public static final int SAPPHIRE     = 0x4E92FF;
    public static final int CYAN_GLOW    = 0x8CE2FF;
    public static final int STAR_GOLD    = 0xFFE082;
    public static final int PURE_WHT     = 0xFFFFFF;
    public static final int NIGHT_SAKURA = 0xFF9AC6;
    public static final int PETAL_ROSE   = 0xFF6BA6;
    /** Deep cosmic obsidian black accents giving Form 2 starlight crisp high-contrast void depth. */
    public static final int COSMIC_BLACK = 0x0C0E17;

    private record LockAnchor(Vec3d pos, long expiresAtTick) {}
    private static final Map<UUID, LockAnchor> ACTIVE_LOCKS = new ConcurrentHashMap<>();

    /** 1A (星芒樱羽): Fan of 3 homing golden-sapphire Astral Daggers with cherry-petal &amp; cosmic-black wakes. */
    public static void castCombo1(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_1A, 12);
        float perDmg = (float) (ConfigManager.get().behavior.rangedDamage * 0.60);
        Vec3d hand = elara.getEyePos().add(elara.getRotationVector().multiply(0.6));
        sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.15f), hand.x, hand.y, hand.z, 5, 0.22, 0.18, 0.22, 0.02);
        sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, hand.x, hand.y, hand.z, 8, 0.28, 0.22, 0.28, 0.05);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            AbilityManager.delay(sw, sw.getTime() + idx * 2L, () -> {
                if (elara.isAlive() && target.isAlive()) {
                    StarlightAbilities.fireBolt(sw, elara, target, perDmg, false, true, 1.95f, 3.0f);
                }
            });
        }
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.65f);
    }

    /** 2A (夜樱十字斩): Twin-beat asymmetric cross-slash carving an X-shaped Golden-Sakura-Cyan Star Rift! */
    public static void castCombo2(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_2A, 16);
        Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
        Vec3d dir = c.subtract(elara.getEntityPos());
        Vec3d right = new Vec3d(-dir.z, 0, dir.x);
        if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
        final Vec3d rVec = right.normalize();

        double len = 2.4;
        Vec3d a1 = c.add(rVec.multiply(-len)).add(0, len * 0.65, 0);
        Vec3d b1 = c.add(rVec.multiply(len)).add(0, -len * 0.65, 0);
        Vec3d a2 = c.add(rVec.multiply(-len)).add(0, -len * 0.65, 0);
        Vec3d b2 = c.add(rVec.multiply(len)).add(0, len * 0.65, 0);

        StarlightAbilities.drawStarBeam(sw, a1, b1, STAR_GOLD);
        StarlightAbilities.drawStarBeam(sw, a2, b2, NIGHT_SAKURA);
        sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 3, 0.35, 0.25, 0.35, 0);
        sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, c.x, c.y, c.z, 18, 0.65, 0.5, 0.65, 0.10);
        sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.55f), c.x, c.y, c.z, 14, 0.55, 0.45, 0.55, 0.02);

        ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.1f, 1.4f);
        ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 1.0f, 1.7f);

        if (target.isAlive()) {
            ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.65f, null);
        }
        StarlightAbilities.damageNearbyHostiles(sw, elara, c, 3.4, 1.65f * 0.72f, target);
        sw.spawnParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 14, 0.6, 0.6, 0.6, 0.08);
    }

    /**
     * 3A (三连星矛 · Tri-Lance Volley):
     * Materializes 3 crisp floating Star-Sakura lances flanking Elara (left, high-center, right) and fires them
     * in rapid 3-tick (0.15s) staggered piercing shots, marking &amp; slowing the target for 4A's Celestial Railgun!
     */
    public static void castCombo3(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_3A, 18);
        long t0 = sw.getTime();
        Vec3d lockedPos = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
        ACTIVE_LOCKS.put(elara.getUuid(), new LockAnchor(lockedPos, t0 + 60L));

        Vec3d eye = elara.getEyePos();
        Vec3d toTgt = lockedPos.subtract(eye);
        Vec3d fwd = toTgt.lengthSquared() < 1e-4 ? elara.getRotationVector().normalize() : toTgt.normalize();
        Vec3d right = new Vec3d(-fwd.z, 0, fwd.x);
        if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
        right = right.normalize();

        Vec3d[] launchPts = {
            eye.add(right.multiply(-1.2)).add(0, 0.55, 0).add(fwd.multiply(0.35)),
            eye.add(0, 1.10, 0).add(fwd.multiply(0.45)),
            eye.add(right.multiply(1.2)).add(0, 0.45, 0).add(fwd.multiply(0.35))
        };

        DustParticleEffect blackEdge = new DustParticleEffect(COSMIC_BLACK, 1.15f);
        for (int i = 0; i < 3; i++) {
            Vec3d lp = launchPts[i];
            sw.spawnParticles(ParticleTypes.END_ROD, lp.x, lp.y, lp.z, 4, 0.08, 0.08, 0.08, 0.01);
            sw.spawnParticles(blackEdge, lp.x, lp.y, lp.z, 3, 0.10, 0.10, 0.10, 0);
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, lp.x, lp.y, lp.z, 3, 0.14, 0.14, 0.14, 0.02);
        }

        for (int i = 0; i < 3; i++) {
            final int idx = i;
            final Vec3d startPt = launchPts[i];
            AbilityManager.delay(sw, t0 + 2L + idx * 3L, () -> {
                if (!elara.isAlive()) return;
                Vec3d hitPt = target.isAlive()
                    ? target.getEntityPos().add(0, target.getHeight() * 0.52, 0)
                    : lockedPos;
                ACTIVE_LOCKS.put(elara.getUuid(), new LockAnchor(hitPt, sw.getTime() + 55L));

                int beamColor = (idx == 1) ? STAR_GOLD : ((idx == 0) ? CYAN_GLOW : NIGHT_SAKURA);
                StarlightAbilities.drawStarBeam(sw, startPt, hitPt, beamColor);
                sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.35f), hitPt.x, hitPt.y, hitPt.z, 6, 0.30, 0.30, 0.30, 0.02);
                sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, hitPt.x, hitPt.y, hitPt.z, 6, 0.28, 0.28, 0.28, 0.05);
                sw.spawnParticles(ParticleTypes.END_ROD, hitPt.x, hitPt.y, hitPt.z, 5, 0.22, 0.22, 0.22, 0.05);
                ElaraCombatEngine.playSfx(sw, startPt.x, startPt.y, startPt.z,
                    SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH, SoundCategory.PLAYERS, 0.72f, 1.55f + idx * 0.15f);

                if (target.isAlive()) {
                    ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 0.72f, null);
                    target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 55, 1, false, false));
                    target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 55, 0, false, false));
                }
                StarlightAbilities.damageNearbyHostiles(sw, elara, hitPt, 2.3, 0.45f, target);
            });
        }
    }

    /**
     * 4A (苍穹星枪 · Celestial Railgun):
     * Logically locks onto 3A's marked target, draws a razor-thin 0.35s targeting laser line, and blasts an angled
     * White-Gold + Sapphire + Night-Sakura + Obsidian high-energy Celestial Railgun lance (+1 星辉印记)!
     */
    public static void castCombo4(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_4A, 20);
        long now = sw.getTime();

        Vec3d initialTarget = target.getEntityPos().add(0, target.getHeight() * 0.45, 0);
        LockAnchor marked = ACTIVE_LOCKS.remove(elara.getUuid());
        if (marked != null && now <= marked.expiresAtTick && !target.isAlive()) {
            initialTarget = marked.pos;
        }
        final Vec3d fallbackPos = initialTarget;

        Vec3d backDir = elara.getEntityPos().subtract(fallbackPos).multiply(1.0, 0.0, 1.0);
        if (backDir.lengthSquared() < 1e-3) backDir = new Vec3d(1, 0, 0);
        final Vec3d towardElara = backDir.normalize();
        final Vec3d sidePerp = new Vec3d(-towardElara.z, 0, towardElara.x).normalize();

        ElaraCombatEngine.playSfx(sw, fallbackPos.x, fallbackPos.y, fallbackPos.z,
            SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.85f, 1.75f);

        DustParticleEffect aimBlue   = new DustParticleEffect(CYAN_GLOW, 0.85f);
        DustParticleEffect aimBlack  = new DustParticleEffect(COSMIC_BLACK, 1.15f);
        DustParticleEffect goldDust  = new DustParticleEffect(STAR_GOLD, 1.65f);
        DustParticleEffect sapDust   = new DustParticleEffect(SAPPHIRE, 1.55f);
        DustParticleEffect sakDust   = new DustParticleEffect(NIGHT_SAKURA, 1.55f);
        DustParticleEffect whtDust   = new DustParticleEffect(PURE_WHT, 1.85f);

        final int lockTicks = 7;
        AbilityManager.schedule(sw, now + lockTicks - 1L, () -> {
            double u = Math.min(1.0, (sw.getTime() - now) / (double) lockTicks);
            Vec3d c = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.35, 0) : fallbackPos;
            Vec3d skyOrigin = c.add(towardElara.multiply(3.8)).add(0, 7.2, 0);
            for (int s = 0; s <= 14; s++) {
                Vec3d p = skyOrigin.lerp(c, s / 14.0);
                sw.spawnParticles((s % 3 == 0) ? aimBlack : aimBlue, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            }
            double r = Math.max(0.55, 2.3 * (1.0 - u * 0.72));
            for (int i = 0; i < 12; i++) {
                double a = u * Math.PI * 1.5 + i * (Math.PI * 2 / 12);
                sw.spawnParticles((i % 2 == 0) ? goldDust : sakDust,
                    c.x + Math.cos(a) * r, c.y + 0.15, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
            }
        });

        AbilityManager.delay(sw, now + lockTicks, () -> {
            Vec3d hit = target.isAlive() ? target.getEntityPos().add(0, 0.35, 0) : fallbackPos;
            Vec3d skyOrigin = hit.add(towardElara.multiply(3.8)).add(0, 7.2, 0);
            Vec3d overshot = hit.subtract(towardElara.multiply(0.45));

            int steps = 34;
            for (int i = 0; i <= steps; i++) {
                double frac = i / (double) steps;
                Vec3d p = skyOrigin.lerp(overshot, frac);
                sw.spawnParticles(whtDust, p.x, p.y, p.z, 2, 0.08, 0.08, 0.08, 0);
                Vec3d leftRail  = p.add(sidePerp.multiply(-0.32));
                Vec3d rightRail = p.add(sidePerp.multiply(0.32));
                sw.spawnParticles(goldDust, leftRail.x, leftRail.y, leftRail.z, 1, 0.05, 0.05, 0.05, 0);
                sw.spawnParticles((i % 2 == 0) ? sapDust : sakDust, rightRail.x, rightRail.y, rightRail.z, 1, 0.05, 0.05, 0.05, 0);
                if (i % 3 == 0) {
                    sw.spawnParticles(aimBlack, p.x, p.y, p.z, 2, 0.22, 0.22, 0.22, 0.01);
                    sw.spawnParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.16, 0.16, 0.16, 0.02);
                }
            }

            for (int i = 0; i < 30; i++) {
                double a = i * (Math.PI * 2 / 30);
                double px = hit.x + Math.cos(a) * 3.6;
                double pz = hit.z + Math.sin(a) * 3.6;
                DustParticleEffect ringCol = (i % 4 == 0) ? aimBlack : ((i % 4 == 1) ? goldDust : ((i % 4 == 2) ? sakDust : new DustParticleEffect(CYAN_GLOW, 1.55f)));
                sw.spawnParticles(ringCol, px, hit.y + 0.15, pz, 1, 0, 0.06, 0, 0.02);
                if (i % 3 == 0) {
                    sw.spawnParticles(ParticleTypes.END_ROD, hit.x + Math.cos(a) * 2.0, hit.y + 0.35, hit.z + Math.sin(a) * 2.0, 1, 0, 0.14, 0, 0.04);
                }
            }
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, hit.x, hit.y + 0.8, hit.z, 22, 1.2, 0.7, 1.2, 0.11);
            sw.spawnParticles(ParticleTypes.FIREWORK, hit.x, hit.y + 0.7, hit.z, 26, 1.1, 0.7, 1.1, 0.11);

            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z,
                SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.15f, 1.05f);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z,
                SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 1.0f, 1.45f);

            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 2.25f, null);
            StarlightAbilities.damageNearbyHostiles(sw, elara, hit.add(0, 0.6, 0), 4.0, 1.75f, target);
        });
        elara.addStarSigil(1);
    }

    /**
     * 5A (樱陨星环刃 · Boss Orbital Blossom Chakram):
     * Spreads 6 radiant spinning Sakura-Starlight Chakram blades orbiting outward around the target in a
     * high-speed petal cyclone, then snaps all 6 violently inward in a synchronized cross-cut implosion!
     */
    public static void castCombo5(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_5A, 20);
        long t0 = sw.getTime();
        Vec3d locked = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);

        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(),
            SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.05f, 1.65f);

        DustParticleEffect pinkDust = new DustParticleEffect(NIGHT_SAKURA, 1.35f);
        DustParticleEffect goldDust = new DustParticleEffect(STAR_GOLD, 1.25f);
        DustParticleEffect obsDust  = new DustParticleEffect(COSMIC_BLACK, 1.2f);

        final int orbitDur = 11;
        // Phase 1: 6 spinning chakram blades expand & orbit rapidly around the target!
        AbilityManager.schedule(sw, t0 + orbitDur - 1L, () -> {
            long age = sw.getTime() - t0;
            double u = age / (double) orbitDur;
            Vec3d c = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.55, 0) : locked;
            double r = 1.0 + Math.sin(u * Math.PI * 0.82) * 2.55;
            double spin = age * 0.42;

            for (int k = 0; k < 6; k++) {
                double a = spin + k * (Math.PI * 2.0 / 6.0);
                double px = c.x + Math.cos(a) * r;
                double pz = c.z + Math.sin(a) * r;
                double py = c.y + Math.sin(a * 2.0 + age * 0.3) * 0.35;
                // Blade tip + trailing wake
                sw.spawnParticles((k & 1) == 0 ? pinkDust : goldDust, px, py, pz, 2, 0.05, 0.05, 0.05, 0);
                double tailA = a - 0.24;
                sw.spawnParticles(obsDust, c.x + Math.cos(tailA) * r, py, c.z + Math.sin(tailA) * r, 1, 0, 0, 0, 0);
                if (age % 2 == 0) {
                    sw.spawnParticles(ParticleTypes.END_ROD, px, py, pz, 1, 0, 0, 0, 0);
                }
            }
            if (age % 2 == 0) {
                sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, c.x, c.y + 0.3, c.z, 5, r * 0.55, 0.35, r * 0.55, 0.05);
            }
            // Light grazing tick halfway through orbit
            if (age == 5) {
                StarlightAbilities.damageNearbyHostiles(sw, elara, c, 3.6, 0.55f, null);
                ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.85f, 1.85f);
            }
        });

        // Phase 2 (snap!): All 6 chakrams slice straight inward through the center in a starry petal explosion!
        AbilityManager.delay(sw, t0 + orbitDur, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.55, 0) : locked;
            for (int k = 0; k < 6; k++) {
                double a = k * (Math.PI * 2.0 / 6.0) + 0.3;
                Vec3d edge = c.add(Math.cos(a) * 3.4, (k % 2 == 0 ? 0.45 : -0.35), Math.sin(a) * 3.4);
                StarlightAbilities.drawStarBeam(sw, edge, c, (k & 1) == 0 ? NIGHT_SAKURA : CYAN_GLOW);
            }
            sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 4, 0.5, 0.35, 0.5, 0);
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, c.x, c.y, c.z, 28, 1.0, 0.7, 1.0, 0.14);
            sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.6f), c.x, c.y, c.z, 14, 0.7, 0.4, 0.7, 0.03);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.2f, 1.2f);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 1.1f, 1.55f);

            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.85f, null);
            StarlightAbilities.damageNearbyHostiles(sw, elara, c, 4.2, 1.45f, target);
        });
    }

    /**
     * 6A (终结·千樱星瀑 · Night-Sakura Cataclysm Finisher):
     * Signature Boss-Spec Form 2 finisher! Sweeps both hands skyward then plunges them down, calling
     * 3 converging high-energy diagonal Star-Sakura Spears (Cyan / Night-Sakura / White-Gold-Obsidian)
     * into a blooming 5-Petal Night-Sakura Mandala shockwave (+2 星辉印记)!
     */
    public static void castCombo6(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_6A, 24);
        long now = sw.getTime();
        Vec3d locked = target.getEntityPos();

        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(),
            SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 1.05f, 1.5f);

        // Telegraph: rising cherry-blossom vortex around Elara + tightening target ring
        AbilityManager.delay(sw, now + 2L, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos() : locked;
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, elara.getX(), elara.getY() + 1.2, elara.getZ(), 18, 0.85, 0.6, 0.85, 0.09);
            ElaraCombatEngine.spawnSakuraBlossom5Petal(sw, c, 2.2, NIGHT_SAKURA, STAR_GOLD, true);
        });

        // 3 staggered converging diagonal Boss spears (ticks +6, +8, +10)
        int[] spearColors = { CYAN_GLOW, NIGHT_SAKURA, STAR_GOLD };
        double[][] offsets = { { -3.6, 8.2, -2.0 }, { 3.6, 8.2, 2.0 }, { 0.0, 9.5, -2.4 } };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            AbilityManager.delay(sw, now + 6L + idx * 2L, () -> {
                Vec3d hit = target.isAlive() ? target.getEntityPos().add(0, 0.4, 0) : locked.add(0, 0.4, 0);
                Vec3d sky = hit.add(offsets[idx][0], offsets[idx][1], offsets[idx][2]);
                StarlightAbilities.drawStarBeam(sw, sky, hit, spearColors[idx]);
                // Twin obsidian/white accent streaks
                int steps = 22;
                DustParticleEffect obs = new DustParticleEffect(COSMIC_BLACK, 1.45f);
                DustParticleEffect wht = new DustParticleEffect(PURE_WHT, 1.65f);
                for (int s = 0; s <= steps; s++) {
                    Vec3d p = sky.lerp(hit, s / (double) steps);
                    if (idx == 2) sw.spawnParticles(wht, p.x, p.y, p.z, 1, 0.08, 0.08, 0.08, 0);
                    if (s % 4 == 0) sw.spawnParticles(obs, p.x, p.y, p.z, 1, 0.16, 0.16, 0.16, 0.01);
                }
                ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z,
                    SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 0.95f, 1.15f + idx * 0.2f);
                if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 0.95f, null);
                StarlightAbilities.damageNearbyHostiles(sw, elara, hit, 3.4, 0.72f, target);
            });
        }

        // Grand 5-Petal Night-Sakura Mandala Detonation at tick +11!
        AbilityManager.delay(sw, now + 11L, () -> {
            Vec3d hit = target.isAlive() ? target.getEntityPos() : locked;
            ElaraCombatEngine.spawnSakuraBlossom5Petal(sw, hit, 4.5, PETAL_ROSE, STAR_GOLD, true);
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, hit.x, hit.y + 1.0, hit.z, 42, 1.9, 1.0, 1.9, 0.14);
            sw.spawnParticles(ParticleTypes.FIREWORK, hit.x, hit.y + 0.9, hit.z, 32, 1.4, 0.9, 1.4, 0.13);
            sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.85f), hit.x, hit.y + 0.3, hit.z, 18, 1.3, 0.4, 1.3, 0.04);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z,
                SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.25f, 0.98f);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z,
                SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 1.1f, 1.35f);

            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.85f, null);
            StarlightAbilities.damageNearbyHostiles(sw, elara, hit.add(0, 0.6, 0), 4.8, 1.55f, target);
        });
        elara.addStarSigil(2);
    }

    /**
     * Form 2 Skill (奥义·星河夜樱审判 · Boss-Spec Night-Sakura Astral Judgment):
     * Consumes all held 星辉印记 (0..3) → briefly suspends crowding hostiles in sakura-starlight gravity,
     * unleashes {@code 5 + sigils*2} (5/7/9/11) spiraling orbital spears, and concludes with a colossal
     * 5-Petal Night-Sakura Supernova!
     */
    public static void castAstralJudgment(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_SKILL, 26);
        int sigils = elara.consumeAllStarSigils();
        int beamCount = 5 + sigils * 2; // 5 / 7 / 9 / 11 orbital spears!
        float scaleMult = 1.55f * (1.0f + sigils * 0.40f);
        Vec3d locked = target.getEntityPos();
        long now = sw.getTime();

        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.25f, 1.35f);
        sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, elara.getX(), elara.getY() + 1.4, elara.getZ(), 24, 1.2, 0.8, 1.2, 0.10);

        // Brief zero-G sakura suspension on nearby hostiles around target
        List<Entity> caught = sw.getOtherEntities(elara, Box.of(locked, 9.0, 6.0, 9.0),
            e -> e instanceof HostileEntity && e.isAlive());
        for (Entity e : caught) {
            if (e instanceof LivingEntity le) {
                le.addStatusEffect(new StatusEffectInstance(StatusEffects.LEVITATION, 9, 1, false, false));
                le.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 60, 0, false, false));
            }
        }

        for (int i = 0; i < beamCount; i++) {
            final int idx = i;
            AbilityManager.delay(sw, now + 4L + idx * 2L, () -> {
                if (!elara.isAlive()) return;
                Vec3d center = target.isAlive() ? target.getEntityPos() : locked;
                double ang = idx * (Math.PI * 2.0 / beamCount) + idx * 0.35;
                double rad = (idx == beamCount - 1) ? 0.0 : (1.3 + (idx % 2) * 1.45);
                Vec3d hit = center.add(Math.cos(ang) * rad, 0.3, Math.sin(ang) * rad);
                Vec3d sky = hit.add(Math.cos(ang) * 1.9, 9.4, Math.sin(ang) * 1.9);
                int col = (idx % 3 == 0) ? STAR_GOLD : ((idx % 3 == 1) ? NIGHT_SAKURA : CYAN_GLOW);
                StarlightAbilities.drawStarBeam(sw, sky, hit, col);
                sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.45f), hit.x, hit.y + 0.1, hit.z, 7, 0.45, 0.25, 0.45, 0.02);
                sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, hit.x, hit.y + 0.5, hit.z, 8, 0.45, 0.35, 0.45, 0.08);
                sw.spawnParticles(ParticleTypes.END_ROD, hit.x, hit.y, hit.z, 8, 0.3, 0.3, 0.3, 0.08);
                ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 0.8f, 1.15f + (idx % 4) * 0.15f);
                StarlightAbilities.damageNearbyHostiles(sw, elara, hit, 3.0, scaleMult * 0.42f, null);
            });
        }

        // Final colossal 5-Petal Night-Sakura Supernova!
        AbilityManager.delay(sw, now + 8L + beamCount * 2L, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos() : locked;
            ElaraCombatEngine.spawnSakuraBlossom5Petal(sw, c, 5.2, NIGHT_SAKURA, STAR_GOLD, true);
            sw.spawnParticles(ParticleTypes.CHERRY_LEAVES, c.x, c.y + 1.1, c.z, 54, 2.3, 1.2, 2.3, 0.16);
            sw.spawnParticles(ParticleTypes.FIREWORK, c.x, c.y + 0.7, c.z, 40, 1.6, 1.0, 1.6, 0.16);
            sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.85f), c.x, c.y + 0.5, c.z, 20, 1.3, 0.5, 1.3, 0.04);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.9f), c.x, c.y + 0.5, c.z, 28, 1.8, 0.6, 1.8, 0.05);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.35f, 1.05f);
            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, scaleMult * 0.95f, null);
            StarlightAbilities.damageNearbyHostiles(sw, elara, c.add(0, 0.6, 0), 5.4, scaleMult * 0.65f, target);
        });
    }
}
