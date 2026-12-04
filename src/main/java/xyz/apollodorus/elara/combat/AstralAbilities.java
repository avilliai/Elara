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
 * Elara Form 2 (星穹觉醒 · Astral Sovereign Form) — cohesive cosmic starlight &amp; gravity combat kit:
 * <ul>
 *   <li><b>1A 星芒齐射</b> — sweeping hand fan firing 3 homing golden-sapphire Astral Daggers with dark-star wakes.</li>
 *   <li><b>2A 星轨交叉</b> — diagonal slash carving a radiant X-shaped Star Rift with a dark cosmic core.</li>
 *   <li><b>3A 奇点牵引 (Event Horizon)</b> — summons a hovering or grounded Black Hole singularity (dynamic height)
 *       wrapped in a golden-sapphire accretion disk that continuously pulls nearby hostiles inward!</li>
 *   <li><b>4A 引力坍缩 (Gravitational Collapse)</b> — logically chains off 3A's singularity: violently implodes
 *       all surrounding gravity inward before snapping in a dark-core relativistic shockwave (+1 星辉印记)!</li>
 *   <li><b>Skill E 星河审判 (Astral Judgment)</b> — consumes all held 星辉印记 (0..3) for an orbital constellation barrage!</li>
 * </ul>
 */
public final class AstralAbilities {
    private AstralAbilities() {}

    public static final int SAPPHIRE     = 0x4E92FF;
    public static final int CYAN_GLOW    = 0x8CE2FF;
    public static final int STAR_GOLD    = 0xFFE082;
    public static final int PURE_WHT     = 0xFFFFFF;
    /** Deep cosmic obsidian black accents giving Form 2 starlight crisp high-contrast void depth. */
    public static final int COSMIC_BLACK = 0x0C0E17;
    public static final int VOID_UMBRA   = 0x1D2238;

    private record SingularityAnchor(Vec3d pos, long expiresAtTick) {}
    private static final Map<UUID, SingularityAnchor> ACTIVE_SINGULARITIES = new ConcurrentHashMap<>();

    /** 1A (星芒齐射): Fan of 3 homing golden-sapphire Astral Daggers with subtle cosmic-black spark wakes. */
    public static void castCombo1(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_1A, 12);
        float perDmg = (float) (ConfigManager.get().behavior.rangedDamage * 0.55);
        Vec3d hand = elara.getEyePos().add(elara.getRotationVector().multiply(0.6));
        sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.15f), hand.x, hand.y, hand.z, 6, 0.22, 0.18, 0.22, 0.02);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            AbilityManager.delay(sw, sw.getTime() + idx * 2L, () -> {
                if (elara.isAlive() && target.isAlive()) {
                    StarlightAbilities.fireBolt(sw, elara, target, perDmg, false, true, 1.9f, 3.2f);
                }
            });
        }
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.65f);
    }

    /** 2A (星轨交叉): Cross-arm slash carving an X-shaped Golden-Sapphire Star Rift with a cosmic-black core. */
    public static void castCombo2(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_2A, 16);
        Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
        Vec3d dir = c.subtract(elara.getEntityPos());
        Vec3d right = new Vec3d(-dir.z, 0, dir.x);
        if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
        right = right.normalize();

        double len = 2.2;
        Vec3d a1 = c.add(right.multiply(-len)).add(0, len * 0.65, 0);
        Vec3d b1 = c.add(right.multiply(len)).add(0, -len * 0.65, 0);
        Vec3d a2 = c.add(right.multiply(-len)).add(0, -len * 0.65, 0);
        Vec3d b2 = c.add(right.multiply(len)).add(0, len * 0.65, 0);

        StarlightAbilities.drawStarBeam(sw, a1, b1, STAR_GOLD);
        StarlightAbilities.drawStarBeam(sw, a2, b2, CYAN_GLOW);
        // Subtle dark cosmic rift seam along the center intersection
        sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.55f), c.x, c.y, c.z, 14, 0.55, 0.45, 0.55, 0.02);

        ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.1f, 1.4f);
        ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 1.0f, 1.7f);

        if (target.isAlive()) {
            ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.65f, null);
        }
        StarlightAbilities.damageNearbyHostiles(sw, elara, c, 3.2, 1.65f * 0.7f, target);
        sw.spawnParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 14, 0.6, 0.6, 0.6, 0.08);
    }

    /**
     * 3A (三连星矛 · Tri-Lance Volley):
     * Materializes 3 crisp floating starlight lances flanking Elara (left, high-center, right) and fires them
     * in rapid 3-tick (0.15s) staggered piercing shots, marking &amp; slowing the target for 4A's Celestial Railgun!
     */
    public static void castCombo3(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_3A, 18);
        long t0 = sw.getTime();
        Vec3d lockedPos = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
        ACTIVE_SINGULARITIES.put(elara.getUuid(), new SingularityAnchor(lockedPos, t0 + 55L));

        Vec3d eye = elara.getEyePos();
        Vec3d toTgt = lockedPos.subtract(eye);
        Vec3d fwd = toTgt.lengthSquared() < 1e-4 ? elara.getRotationVector().normalize() : toTgt.normalize();
        Vec3d right = new Vec3d(-fwd.z, 0, fwd.x);
        if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
        right = right.normalize();

        Vec3d[] launchPts = {
            eye.add(right.multiply(-1.15)).add(0, 0.55, 0).add(fwd.multiply(0.35)),
            eye.add(0, 1.05, 0).add(fwd.multiply(0.45)),
            eye.add(right.multiply(1.15)).add(0, 0.45, 0).add(fwd.multiply(0.35))
        };

        // Manifest the 3 floating lance focal sparks beside Elara
        DustParticleEffect blackEdge = new DustParticleEffect(COSMIC_BLACK, 1.15f);
        for (int i = 0; i < 3; i++) {
            Vec3d lp = launchPts[i];
            sw.spawnParticles(ParticleTypes.END_ROD, lp.x, lp.y, lp.z, 4, 0.08, 0.08, 0.08, 0.01);
            sw.spawnParticles(blackEdge, lp.x, lp.y, lp.z, 3, 0.10, 0.10, 0.10, 0);
        }

        // Fire the 3 lances in crisp staggered 0.15s intervals (ticks +2, +5, +8)
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            final Vec3d startPt = launchPts[i];
            AbilityManager.delay(sw, t0 + 2L + idx * 3L, () -> {
                if (!elara.isAlive()) return;
                Vec3d hitPt = target.isAlive()
                    ? target.getEntityPos().add(0, target.getHeight() * 0.52, 0)
                    : lockedPos;
                ACTIVE_SINGULARITIES.put(elara.getUuid(), new SingularityAnchor(hitPt, sw.getTime() + 50L));

                int beamColor = (idx == 1) ? STAR_GOLD : CYAN_GLOW;
                StarlightAbilities.drawStarBeam(sw, startPt, hitPt, beamColor);
                // Subtle dark-star contrast sparks along the impact point
                sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.35f), hitPt.x, hitPt.y, hitPt.z, 6, 0.30, 0.30, 0.30, 0.02);
                sw.spawnParticles(ParticleTypes.END_ROD, hitPt.x, hitPt.y, hitPt.z, 5, 0.22, 0.22, 0.22, 0.05);
                ElaraCombatEngine.playSfx(sw, startPt.x, startPt.y, startPt.z,
                    SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH, SoundCategory.PLAYERS, 0.72f, 1.55f + idx * 0.15f);

                if (target.isAlive()) {
                    ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 0.68f, null);
                    target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 55, 1, false, false));
                    target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 55, 0, false, false));
                }
                StarlightAbilities.damageNearbyHostiles(sw, elara, hitPt, 2.2, 0.42f, target);
            });
        }
    }

    /**
     * 4A (苍穹星枪 · Celestial Railgun):
     * Logically locks onto 3A's marked target, draws a razor-thin 0.35s targeting laser line, and blasts an angled
     * ultra-crisp White-Gold + Sapphire + Obsidian high-energy Celestial Railgun lance through the battlefield (+1 星辉印记)!
     */
    public static void castCombo4(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_4A, 20);
        long now = sw.getTime();

        Vec3d initialTarget = target.getEntityPos().add(0, target.getHeight() * 0.45, 0);
        SingularityAnchor marked = ACTIVE_SINGULARITIES.remove(elara.getUuid());
        if (marked != null && now <= marked.expiresAtTick && !target.isAlive()) {
            initialTarget = marked.pos;
        }
        final Vec3d fallbackPos = initialTarget;

        // Compute an angled high-sky origin slightly toward Elara so the diagonal railgun reads dramatically in 3D!
        Vec3d backDir = elara.getEntityPos().subtract(fallbackPos).multiply(1.0, 0.0, 1.0);
        if (backDir.lengthSquared() < 1e-3) backDir = new Vec3d(1, 0, 0);
        final Vec3d towardElara = backDir.normalize();
        final Vec3d sidePerp = new Vec3d(-towardElara.z, 0, towardElara.x).normalize();

        ElaraCombatEngine.playSfx(sw, fallbackPos.x, fallbackPos.y, fallbackPos.z,
            SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.85f, 1.75f);

        DustParticleEffect aimBlue  = new DustParticleEffect(CYAN_GLOW, 0.85f);
        DustParticleEffect aimBlack = new DustParticleEffect(COSMIC_BLACK, 1.15f);
        DustParticleEffect goldDust = new DustParticleEffect(STAR_GOLD, 1.65f);
        DustParticleEffect sapDust  = new DustParticleEffect(SAPPHIRE, 1.55f);
        DustParticleEffect whtDust  = new DustParticleEffect(PURE_WHT, 1.85f);

        // Phase 1: 7-tick (0.35s) razor-sharp diagonal targeting laser + tightening golden reticle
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
                sw.spawnParticles((i % 2 == 0) ? goldDust : aimBlue,
                    c.x + Math.cos(a) * r, c.y + 0.15, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
            }
        });

        // Phase 2: High-energy angled Celestial Railgun impact!
        AbilityManager.delay(sw, now + lockTicks, () -> {
            Vec3d hit = target.isAlive() ? target.getEntityPos().add(0, 0.35, 0) : fallbackPos;
            Vec3d skyOrigin = hit.add(towardElara.multiply(3.8)).add(0, 7.2, 0);
            Vec3d overshot = hit.subtract(towardElara.multiply(0.45));

            // Thick multi-rail diagonal lance: pure-white core + gold/sapphire twin rails + obsidian edge sparks
            int steps = 34;
            for (int i = 0; i <= steps; i++) {
                double frac = i / (double) steps;
                Vec3d p = skyOrigin.lerp(overshot, frac);
                sw.spawnParticles(whtDust, p.x, p.y, p.z, 2, 0.08, 0.08, 0.08, 0);
                Vec3d leftRail = p.add(sidePerp.multiply(-0.30));
                Vec3d rightRail = p.add(sidePerp.multiply(0.30));
                sw.spawnParticles(goldDust, leftRail.x, leftRail.y, leftRail.z, 1, 0.05, 0.05, 0.05, 0);
                sw.spawnParticles(sapDust,  rightRail.x, rightRail.y, rightRail.z, 1, 0.05, 0.05, 0.05, 0);
                if (i % 3 == 0) {
                    sw.spawnParticles(aimBlack, p.x, p.y, p.z, 2, 0.22, 0.22, 0.22, 0.01);
                    sw.spawnParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.16, 0.16, 0.16, 0.02);
                }
            }

            // Crisp ground impact shockwave ring
            for (int i = 0; i < 30; i++) {
                double a = i * (Math.PI * 2 / 30);
                double px = hit.x + Math.cos(a) * 3.6;
                double pz = hit.z + Math.sin(a) * 3.6;
                DustParticleEffect ringCol = (i % 3 == 0) ? aimBlack : ((i % 3 == 1) ? goldDust : new DustParticleEffect(CYAN_GLOW, 1.55f));
                sw.spawnParticles(ringCol, px, hit.y + 0.15, pz, 1, 0, 0.06, 0, 0.02);
                if (i % 3 == 0) {
                    sw.spawnParticles(ParticleTypes.END_ROD, hit.x + Math.cos(a) * 2.0, hit.y + 0.35, hit.z + Math.sin(a) * 2.0, 1, 0, 0.14, 0, 0.04);
                }
            }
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
     * Form 2 Skill E (星河审判 · Astral Judgment): Consumes all held 星辉印记 (Star Sigils, 0..3)
     * to unleash a dramatic orbital Constellation Beam Barrage with dark-star impact rings!
     */
    public static void castAstralJudgment(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_SKILL, 24);
        int sigils = elara.consumeAllStarSigils();
        int beamCount = 3 + sigils * 2; // 3 / 5 / 7 / 9 orbital beams!
        float scaleMult = 1.45f * (1.0f + sigils * 0.42f);
        Vec3d locked = target.getEntityPos();
        long now = sw.getTime();

        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.2f, 1.3f);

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
                sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.45f), hit.x, hit.y + 0.1, hit.z, 8, 0.45, 0.25, 0.45, 0.02);
                sw.spawnParticles(ParticleTypes.END_ROD, hit.x, hit.y, hit.z, 8, 0.3, 0.3, 0.3, 0.08);
                ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 0.8f, 1.15f + (idx % 4) * 0.15f);
                StarlightAbilities.damageNearbyHostiles(sw, elara, hit, 2.8, scaleMult * 0.45f, null);
            });
        }
        // Final grand golden + dark-star burst
        AbilityManager.delay(sw, now + 8L + beamCount * 2L, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos().add(0, 0.6, 0) : locked.add(0, 0.6, 0);
            sw.spawnParticles(ParticleTypes.FIREWORK, c.x, c.y, c.z, 36, 1.5, 1.0, 1.5, 0.15);
            sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.8f), c.x, c.y, c.z, 18, 1.2, 0.5, 1.2, 0.04);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.9f), c.x, c.y, c.z, 30, 1.8, 0.6, 1.8, 0.05);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.3f, 1.1f);
            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, scaleMult * 0.9f, null);
        });
    }
}
