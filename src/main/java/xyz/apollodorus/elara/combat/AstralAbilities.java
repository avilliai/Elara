package xyz.apollodorus.elara.combat;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.Brightness;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.AffineTransformation;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import xyz.apollodorus.elara.block.ModBlocks;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ArcaneGrimoireEntity;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.net.VfxEventPayload;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Elara Form 2 (星穹觉醒 · Violent Astral Sovereign) — High-Contrast Sapphire, Star-Gold, Pure-White &amp; Cosmic-Obsidian Boss Arsenal:
 * <p><b>Normal 6-Hit Violent Combo:</b></p>
 * <ul>
 *   <li><b>1A 星芒齐射</b> — 4 homing golden-sapphire Astral Daggers with dark-star wakes.</li>
 *   <li><b>2A 星轨交叉斩</b> — violent 2-beat X-slash carving a Golden-Cyan-Obsidian Rift + sweep burst.</li>
 *   <li><b>3A 三连星矛</b> — 3 staggered flanking Star Lances marking &amp; slowing the target.</li>
 *   <li><b>4A 苍穹星枪</b> — razor targeting laser into an angled White-Gold + Sapphire + Obsidian Celestial Railgun (+1 星辉印记).</li>
 *   <li><b>5A 星环陨刃</b> — 6 orbital Astral Blades expand around the enemy pack and snap violently inward!</li>
 *   <li><b>6A 终结·陨晶坠爆</b> — summons real 3D Form-2 {@link ModBlocks#ASTRAL_METEOR_BLOCK} cubes plummeting from the sky &amp; violently detonating on impact (+2 星辉印记)!</li>
 * </ul>
 * <p><b>5-Skill Violent Sovereign Arsenal:</b></p>
 * <ul>
 *   <li><b>Skill A 星穹华尔兹 (Form 2 Exclusive Wide-Area Waltz)</b> — 8.5-block sweeping radial storm of blade waves tearing through crowds!</li>
 *   <li><b>Skill B 失重星刑 (Zero-G Execution)</b> — suspends a priority target mid-air, impales it with 3 spears, then slams it into the earth with a blast!</li>
 *   <li><b>Skill C 星渊聚爆 (Gravity Pull + Meteor Crush)</b> — continuously pulls all hostiles within 9.5 blocks into one spot, then drops 3 explosive Astral Meteor Blocks right onto the pile!</li>
 *   <li><b>Skill D 天陨星落 (Astral Meteor Bombardment)</b> — rains 5 staggered spinning Form-2 Astral Meteor Blocks from the sky, exploding one after another!</li>
 *   <li><b>Skill E 奥义·星河审判 (Astral Judgment)</b> — consumes held 星辉印记 (0..3) for 5/7/9/11 orbital spears + a colossal 2.1× Giant Astral Meteor Block Supernova!</li>
 * </ul>
 */
public final class AstralAbilities {
    private AstralAbilities() {}

    public static final int SAPPHIRE     = 0x4E92FF;
    public static final int CYAN_GLOW    = 0x8CE2FF;
    public static final int STAR_GOLD    = 0xFFE082;
    public static final int PURE_WHT     = 0xFFFFFF;
    /** Deep cosmic obsidian black accents giving Form 2 starlight razor-sharp void contrast. */
    public static final int COSMIC_BLACK = 0x0C0E17;

    private record LockAnchor(Vec3d pos, long expiresAtTick) {}
    private static final Map<UUID, LockAnchor> ACTIVE_LOCKS = new ConcurrentHashMap<>();

    // ==================== 6-HIT VIOLENT COMBO ====================

    /** 1A (星芒齐射): Fan of 4 rapid homing golden-sapphire Astral Daggers with dark-star wakes. */
    public static void castCombo1(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_1A, 12);
        float perDmg = (float) (ConfigManager.get().behavior.rangedDamage * 0.62);
        Vec3d hand = elara.getEyePos().add(elara.getRotationVector().multiply(0.6));
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_SLASH_ARC,
            elara.getX(), elara.getY() + 1.15, elara.getZ(),
            target.getX(), target.getY() + target.getHeight() * 0.5, target.getZ(),
            0.95f, elara.getYaw(), STAR_GOLD, CYAN_GLOW, VfxEventPayload.FLAG_FORM_TWO));
        sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.2f), hand.x, hand.y, hand.z, 6, 0.22, 0.18, 0.22, 0.02);
        sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.15f), hand.x, hand.y, hand.z, 6, 0.24, 0.2, 0.24, 0.03);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            AbilityManager.delay(sw, sw.getTime() + idx * 2L, () -> {
                if (elara.isAlive() && target.isAlive()) {
                    StarlightAbilities.fireBolt(sw, elara, target, perDmg, false, true, 2.0f, 3.0f);
                }
            });
        }
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.65f);
    }

    /** 2A (星轨交叉斩): Violent 2-beat X-slash carving a Golden-Cyan-Obsidian Rift + cleave! */
    public static void castCombo2(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_2A, 16);
        Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
        Vec3d dir = c.subtract(elara.getEntityPos());
        Vec3d right = new Vec3d(-dir.z, 0, dir.x);
        if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
        final Vec3d rVec = right.normalize();

        double len = 2.6;
        Vec3d a1 = c.add(rVec.multiply(-len)).add(0, len * 0.65, 0);
        Vec3d b1 = c.add(rVec.multiply(len)).add(0, -len * 0.65, 0);
        Vec3d a2 = c.add(rVec.multiply(-len)).add(0, -len * 0.65, 0);
        Vec3d b2 = c.add(rVec.multiply(len)).add(0, len * 0.65, 0);

        StarlightAbilities.drawStarBeam(sw, a1, b1, STAR_GOLD);
        StarlightAbilities.drawStarBeam(sw, a2, b2, CYAN_GLOW);
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_X_SLASH,
            c.x, c.y, c.z, c.x, c.y, c.z,
            1.15f, elara.getYaw(), STAR_GOLD, CYAN_GLOW,
            VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_LIGHT));
        sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 3, 0.4, 0.3, 0.4, 0);
        sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.65f), c.x, c.y, c.z, 16, 0.6, 0.45, 0.6, 0.02);

        ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.15f, 1.35f);
        ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 1.0f, 1.65f);

        if (target.isAlive()) {
            ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.78f, null);
        }
        StarlightAbilities.damageNearbyHostiles(sw, elara, c, 3.6, 1.32f, target);
        sw.spawnParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 14, 0.6, 0.6, 0.6, 0.08);
    }

    /** 3A (三连星矛 · Tri-Lance Volley): 3 staggered flanking starlight lances marking &amp; slowing the target for 4A! */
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
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_ORBITAL_BLADES,
            eye.x, eye.y, eye.z,
            lockedPos.x, lockedPos.y, lockedPos.z,
            0.95f, elara.getYaw(), CYAN_GLOW, STAR_GOLD, VfxEventPayload.FLAG_FORM_TWO));
        for (int i = 0; i < 3; i++) {
            Vec3d lp = launchPts[i];
            sw.spawnParticles(ParticleTypes.END_ROD, lp.x, lp.y, lp.z, 4, 0.08, 0.08, 0.08, 0.01);
            sw.spawnParticles(blackEdge, lp.x, lp.y, lp.z, 3, 0.10, 0.10, 0.10, 0);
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

                int beamColor = (idx == 1) ? STAR_GOLD : ((idx == 0) ? CYAN_GLOW : SAPPHIRE);
                StarlightAbilities.drawStarBeam(sw, startPt, hitPt, beamColor);
                sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.35f), hitPt.x, hitPt.y, hitPt.z, 7, 0.30, 0.30, 0.30, 0.02);
                sw.spawnParticles(ParticleTypes.END_ROD, hitPt.x, hitPt.y, hitPt.z, 6, 0.22, 0.22, 0.22, 0.05);
                ElaraCombatEngine.playSfx(sw, startPt.x, startPt.y, startPt.z,
                    SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH, SoundCategory.PLAYERS, 0.78f, 1.55f + idx * 0.15f);

                if (target.isAlive()) {
                    ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 0.78f, null);
                    target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 55, 1, false, false));
                    target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 55, 0, false, false));
                }
                StarlightAbilities.damageNearbyHostiles(sw, elara, hitPt, 2.4, 0.48f, target);
            });
        }
    }

    /** 4A (苍穹星枪 · Celestial Railgun): Razor targeting laser -> angled White-Gold + Sapphire + Obsidian railgun lance (+1 星辉印记)! */
    public static void castCombo4(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_4A, 20);
        ArcaneGrimoireEntity.surgeFleetFlurry(elara, 24);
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
                sw.spawnParticles((i % 2 == 0) ? goldDust : aimBlue,
                    c.x + Math.cos(a) * r, c.y + 0.15, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
            }
        });

        AbilityManager.delay(sw, now + lockTicks, () -> {
            Vec3d hit = target.isAlive() ? target.getEntityPos().add(0, 0.35, 0) : fallbackPos;
            Vec3d skyOrigin = hit.add(towardElara.multiply(3.8)).add(0, 7.2, 0);
            Vec3d overshot = hit.subtract(towardElara.multiply(0.45));
            VfxEventPayload.broadcast(sw, new VfxEventPayload(
                elara.getId(), VfxEventPayload.VFX_VOLUMETRIC_BEAM,
                skyOrigin.x, skyOrigin.y, skyOrigin.z,
                overshot.x, overshot.y, overshot.z,
                1.45f, elara.getYaw(), SAPPHIRE, STAR_GOLD,
                VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_LIGHT));

            int steps = 34;
            for (int i = 0; i <= steps; i++) {
                double frac = i / (double) steps;
                Vec3d p = skyOrigin.lerp(overshot, frac);
                sw.spawnParticles(whtDust, p.x, p.y, p.z, 2, 0.08, 0.08, 0.08, 0);
                Vec3d leftRail  = p.add(sidePerp.multiply(-0.32));
                Vec3d rightRail = p.add(sidePerp.multiply(0.32));
                sw.spawnParticles(goldDust, leftRail.x, leftRail.y, leftRail.z, 1, 0.05, 0.05, 0.05, 0);
                sw.spawnParticles(sapDust, rightRail.x, rightRail.y, rightRail.z, 1, 0.05, 0.05, 0.05, 0);
                if (i % 3 == 0) {
                    sw.spawnParticles(aimBlack, p.x, p.y, p.z, 2, 0.22, 0.22, 0.22, 0.01);
                    sw.spawnParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.16, 0.16, 0.16, 0.02);
                }
            }

            for (int i = 0; i < 30; i++) {
                double a = i * (Math.PI * 2 / 30);
                double px = hit.x + Math.cos(a) * 3.8;
                double pz = hit.z + Math.sin(a) * 3.8;
                DustParticleEffect ringCol = (i % 3 == 0) ? aimBlack : ((i % 3 == 1) ? goldDust : new DustParticleEffect(CYAN_GLOW, 1.55f));
                sw.spawnParticles(ringCol, px, hit.y + 0.15, pz, 1, 0, 0.06, 0, 0.02);
            }
            sw.spawnParticles(ParticleTypes.EXPLOSION, hit.x, hit.y + 0.6, hit.z, 2, 0.5, 0.3, 0.5, 0);
            sw.spawnParticles(ParticleTypes.FIREWORK, hit.x, hit.y + 0.7, hit.z, 26, 1.1, 0.7, 1.1, 0.11);

            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z,
                SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.2f, 1.0f);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z,
                SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 1.0f, 1.45f);

            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 2.35f, null);
            StarlightAbilities.damageNearbyHostiles(sw, elara, hit.add(0, 0.6, 0), 4.2, 1.85f, target);
        });
        elara.addStarSigil(1);
    }

    /** 5A (星环陨刃 · Orbital Astral Blades): 6 spinning Gold-Cyan-Obsidian blades expand &amp; snap violently inward! */
    public static void castCombo5(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_5A, 20);
        ArcaneGrimoireEntity.surgeFleetFlurry(elara, 24);
        long t0 = sw.getTime();
        Vec3d locked = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);

        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(),
            SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.1f, 1.55f);

        DustParticleEffect cyanDust = new DustParticleEffect(CYAN_GLOW, 1.35f);
        DustParticleEffect goldDust = new DustParticleEffect(STAR_GOLD, 1.3f);
        DustParticleEffect obsDust  = new DustParticleEffect(COSMIC_BLACK, 1.25f);

        final int orbitDur = 10;
        AbilityManager.schedule(sw, t0 + orbitDur - 1L, () -> {
            long age = sw.getTime() - t0;
            double u = age / (double) orbitDur;
            Vec3d c = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.55, 0) : locked;
            double r = 1.1 + Math.sin(u * Math.PI * 0.85) * 2.75;
            double spin = age * 0.45;

            for (int k = 0; k < 6; k++) {
                double a = spin + k * (Math.PI * 2.0 / 6.0);
                double px = c.x + Math.cos(a) * r;
                double pz = c.z + Math.sin(a) * r;
                double py = c.y + Math.sin(a * 2.0 + age * 0.3) * 0.35;
                sw.spawnParticles((k & 1) == 0 ? cyanDust : goldDust, px, py, pz, 2, 0.05, 0.05, 0.05, 0);
                double tailA = a - 0.24;
                sw.spawnParticles(obsDust, c.x + Math.cos(tailA) * r, py, c.z + Math.sin(tailA) * r, 1, 0, 0, 0, 0);
                if (age % 2 == 0) sw.spawnParticles(ParticleTypes.END_ROD, px, py, pz, 1, 0, 0, 0, 0);
            }
            if (age == 5) {
                StarlightAbilities.damageNearbyHostiles(sw, elara, c, 3.8, 0.62f, null);
                ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.85f, 1.85f);
            }
        });

        AbilityManager.delay(sw, t0 + orbitDur, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.55, 0) : locked;
            VfxEventPayload.broadcast(sw, new VfxEventPayload(
                elara.getId(), VfxEventPayload.VFX_ORBITAL_BLADES,
                elara.getX(), elara.getY() + 1.2, elara.getZ(),
                c.x, c.y, c.z,
                1.25f, elara.getYaw(), STAR_GOLD, CYAN_GLOW,
                VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_LIGHT));
            for (int k = 0; k < 6; k++) {
                double a = k * (Math.PI * 2.0 / 6.0) + 0.3;
                Vec3d edge = c.add(Math.cos(a) * 3.6, (k % 2 == 0 ? 0.5 : -0.35), Math.sin(a) * 3.6);
                StarlightAbilities.drawStarBeam(sw, edge, c, (k & 1) == 0 ? STAR_GOLD : CYAN_GLOW);
            }
            sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 5, 0.55, 0.35, 0.55, 0);
            sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.7f), c.x, c.y, c.z, 16, 0.7, 0.4, 0.7, 0.03);
            sw.spawnParticles(ParticleTypes.EXPLOSION, c.x, c.y, c.z, 1, 0.3, 0.2, 0.3, 0);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.25f, 1.15f);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 1.1f, 1.5f);

            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.98f, null);
            StarlightAbilities.damageNearbyHostiles(sw, elara, c, 4.4, 1.55f, target);
        });
    }

    /**
     * 6A (终结·陨晶坠爆 · Astral Meteor Block Crash):
     * Violent Form 2 Finisher! Materializes 1 giant (1.55x) + 2 flanking (0.95x) real 3D Form-2
     * {@link ModBlocks#ASTRAL_METEOR_BLOCK} obsidian-gold crystals high above the target, slams them
     * crashing down from the sky, and violently detonates them on impact (+2 星辉印记)!
     */
    public static void castCombo6(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_6A, 24);
        ArcaneGrimoireEntity.surgeFleetFlurry(elara, 30);
        long now = sw.getTime();
        Vec3d impact = target.getEntityPos();

        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(),
            SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.15f, 1.25f);

        // Two flanking spinning meteor blocks first, then a giant centerpiece meteor block right on the target!
        dropAstralMeteorBlock(sw, elara, impact.add(-2.8, 10.5, -1.8), impact.add(-1.5, 0.2, -1.0), null, 0.95f, 1.15f, 1.15f, 3.6);
        AbilityManager.delay(sw, now + 3L, () -> {
            Vec3d p = target.isAlive() ? target.getEntityPos() : impact;
            dropAstralMeteorBlock(sw, elara, p.add(2.8, 10.5, 1.8), p.add(1.5, 0.2, 1.0), null, 0.95f, 1.15f, 1.15f, 3.6);
        });
        AbilityManager.delay(sw, now + 5L, () -> {
            Vec3d p = target.isAlive() ? target.getEntityPos() : impact;
            dropAstralMeteorBlock(sw, elara, p.add(0.0, 12.2, 0.0), p.add(0.0, 0.25, 0.0), target, 1.60f, 2.55f, 1.95f, 5.2);
        });
        elara.addStarSigil(2);
    }

    // ==================== FORM 2 5-SKILL VIOLENT SOVEREIGN ARSENAL ====================

    /**
     * Form 2 EXCLUSIVE Skill A (星穹华尔兹 · Astral Sovereign Waltz):
     * Wide-area airborne carnage (8.5-block radius!): Elara conducts 3 escalating violent sweeping blade
     * waves radiating across the battlefield with Star-Gold, Sapphire, and Cosmic-Black arcs!
     */
    public static void castAstralWaltz(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_WALTZ, 26);
        ArcaneGrimoireEntity.surgeFleetFlurry(elara, 32);
        long t0 = sw.getTime();
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(),
            SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 1.2f, 1.4f);
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_WALTZ_STORM,
            elara.getX(), elara.getY(), elara.getZ(),
            elara.getX(), elara.getY(), elara.getZ(),
            1.35f, elara.getYaw(), CYAN_GLOW, STAR_GOLD,
            VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_SHAKE_LIGHT));

        double[] radii = { 4.2, 6.4, 8.5 };
        float[] mults  = { 1.45f, 1.85f, 2.35f };
        for (int w = 0; w < 3; w++) {
            final int wIdx = w;
            final double rad = radii[w];
            final float mult = mults[w];
            AbilityManager.delay(sw, t0 + 3L + w * 6L, () -> {
                if (!elara.isAlive()) return;
                Vec3d c = elara.getEntityPos().add(0, 0.65, 0);
                int pts = 36 + wIdx * 10;
                DustParticleEffect gold = new DustParticleEffect(STAR_GOLD, 1.55f);
                DustParticleEffect cyan = new DustParticleEffect(CYAN_GLOW, 1.45f);
                DustParticleEffect obs  = new DustParticleEffect(COSMIC_BLACK, 1.65f);
                for (int i = 0; i < pts; i++) {
                    double a = i * (Math.PI * 2.0 / pts) + wIdx * 0.4;
                    double px = c.x + Math.cos(a) * rad;
                    double pz = c.z + Math.sin(a) * rad;
                    double py = c.y + Math.sin(a * 4.0) * 0.35;
                    DustParticleEffect col = (i % 3 == 0) ? gold : ((i % 3 == 1) ? cyan : obs);
                    sw.spawnParticles(col, px, py, pz, 2, 0.08, 0.08, 0.08, 0.01);
                    if (i % 6 == 0) {
                        sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, px, py + 0.1, pz, 1, 0.1, 0.1, 0.1, 0);
                        sw.spawnParticles(ParticleTypes.END_ROD, px, py + 0.2, pz, 1, 0, 0.06, 0, 0.03);
                    }
                }
                ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.25f, 1.25f - wIdx * 0.12f);
                if (wIdx == 2) {
                    ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.25f, 1.0f);
                }

                List<Entity> mobs = sw.getOtherEntities(elara, Box.of(c, rad * 2 + 1.0, 5.5, rad * 2 + 1.0),
                    e -> e instanceof HostileEntity && e.isAlive());
                for (Entity e : mobs) {
                    LivingEntity le = (LivingEntity) e;
                    if (le.squaredDistanceTo(c) <= (rad + 1.2) * (rad + 1.2)) {
                        ElaraCombatEngine.dealAbilityDamage(sw, elara, le, mult, null);
                        Vec3d away = le.getEntityPos().subtract(c).multiply(1.0, 0.0, 1.0);
                        if (away.lengthSquared() > 1e-4) {
                            Vec3d push = away.normalize().multiply(0.55 + wIdx * 0.25).add(0, 0.28, 0);
                            le.setVelocity(push);
                            le.velocityDirty = true;
                        }
                    }
                }
            });
        }
        elara.addStarSigil(1);
    }

    /**
     * Form 2 Skill B (失重星刑 · Astral Zero-G Execution):
     * Shared Zero-G concept (Form 2 violent version!): yanks a priority target high into Zero-Gravity,
     * pierces it mid-air with 3 staggered Star-Gold &amp; Obsidian spears, then violently slams it down into a blast!
     */
    public static void castAstralZeroGExecution(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        if (target == null || !target.isAlive()) return;
        elara.playAnim(ElaraEntity.ANIM_F2_4A, 30);
        ArcaneGrimoireEntity.surgeFleetFlurry(elara, 34);
        ElaraCombatEngine.playSfx(sw, target.getX(), target.getY(), target.getZ(),
            SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.05f, 1.5f);

        target.addStatusEffect(new StatusEffectInstance(StatusEffects.LEVITATION, 34, 5, false, false));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 75, 0, false, false));
        target.setVelocity(0.0, 0.85, 0.0);
        target.velocityDirty = true;

        final long t0 = sw.getTime();
        final int suspendTicks = 30;
        AbilityManager.schedule(sw, t0 + suspendTicks - 1L, () -> {
            if (!target.isAlive()) return;
            long age = sw.getTime() - t0;
            Vec3d v = target.getVelocity();
            // Phase 1 (first 12 ticks): violent high-altitude launch (~10-11 blocks!); Phase 2: locked suspension at peak
            double liftVy = (age < 12) ? 0.72 : 0.06;
            target.setVelocity(v.x * 0.20, liftVy, v.z * 0.20);
            target.velocityDirty = true;
            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
            double spin = age * 0.35;
            for (int i = 0; i < 12; i++) {
                double a = spin + i * (Math.PI * 2 / 12);
                sw.spawnParticles(new DustParticleEffect((i % 2 == 0) ? STAR_GOLD : COSMIC_BLACK, 1.35f),
                    c.x + Math.cos(a) * 1.35, c.y, c.z + Math.sin(a) * 1.35, 1, 0, 0, 0, 0);
            }
            if (age < 12 && age % 2 == 0) {
                sw.spawnParticles(ParticleTypes.END_ROD, c.x, c.y - 0.6, c.z, 3, 0.35, 0.4, 0.35, 0.04);
            }
        });

        // 3 rapid mid-air execution spears at high altitude (ticks +12, +17, +22)
        double[][] angles = { { -3.5, 1.5, -2.0 }, { 3.5, 1.5, -2.0 }, { 0.0, 2.0, 3.8 } };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            AbilityManager.delay(sw, t0 + 12L + idx * 5L, () -> {
                if (!target.isAlive()) return;
                Vec3d hit = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
                Vec3d orig = hit.add(angles[idx][0], angles[idx][1], angles[idx][2]);
                StarlightAbilities.drawStarBeam(sw, orig, hit, idx == 2 ? STAR_GOLD : CYAN_GLOW);
                sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.45f), hit.x, hit.y, hit.z, 8, 0.35, 0.35, 0.35, 0.02);
                ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.05f, null);
                ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z, SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH, SoundCategory.PLAYERS, 0.9f, 1.5f + idx * 0.15f);
            });
        }

        // Violent downward slam + detonation from high altitude at tick +30!
        AbilityManager.delay(sw, t0 + suspendTicks, () -> {
            if (!target.isAlive()) return;
            target.removeStatusEffect(StatusEffects.LEVITATION);
            Vec3d hit = target.getEntityPos();
            target.setVelocity(0.0, -1.65, 0.0);
            target.velocityDirty = true;
            StarlightAbilities.drawStarBeam(sw, hit.add(0, 9.5, 0), hit, PURE_WHT);
            sw.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, hit.x, hit.y + 0.5, hit.z, 1, 0, 0, 0, 0);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.8f), hit.x, hit.y + 0.4, hit.z, 26, 1.2, 0.4, 1.2, 0.06);
            sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.75f), hit.x, hit.y + 0.4, hit.z, 18, 1.0, 0.3, 1.0, 0.04);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z, SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 0.95f, 1.2f);
            ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 2.45f, null);
            StarlightAbilities.damageNearbyHostiles(sw, elara, hit, 4.2, 1.45f, target);
        });
        elara.addStarSigil(1);
    }

    /**
     * Form 2 Skill C (星渊聚爆 · Astral Gravity Pull + Meteor Crush):
     * Shared Pull concept (Form 2 violent version!): continuously drags ALL hostiles within 9.5 blocks into
     * one dense kill-zone for 1.6s, then drops 3 real {@link ModBlocks#ASTRAL_METEOR_BLOCK} cubes onto the pile!
     */
    public static void castAstralPullCrush(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_5A, 24);
        ArcaneGrimoireEntity.surgeFleetFlurry(elara, 36);
        final Vec3d center = target.getEntityPos().add(0, 0.65, 0);
        final long t0 = sw.getTime();
        final int pullDur = 30;

        ElaraCombatEngine.playSfx(sw, center.x, center.y, center.z, SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 1.05f, 1.35f);

        AbilityManager.schedule(sw, t0 + pullDur - 1L, () -> {
            long age = sw.getTime() - t0;
            double spin = age * 0.40;
            for (int arm = 0; arm < 4; arm++) {
                double baseA = spin + arm * (Math.PI * 0.5);
                for (int s = 1; s <= 4; s++) {
                    double frac = s / 4.0;
                    double r = 0.45 + frac * 4.2;
                    double a = baseA + frac * 1.5;
                    int col = (s == 1) ? COSMIC_BLACK : ((s % 2 == 0) ? STAR_GOLD : SAPPHIRE);
                    sw.spawnParticles(new DustParticleEffect(col, 1.3f),
                        center.x + Math.cos(a) * r, center.y + 0.15, center.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
                }
            }
            if (age % 2 == 0) {
                StarlightAbilities.pullHostilesToward(sw, elara, center, 9.5, 0.36);
            }
        });

        // Drop 3 explosive Astral Meteor Blocks right onto the clustered enemies!
        AbilityManager.delay(sw, t0 + 18L, () ->
            dropAstralMeteorBlock(sw, elara, center.add(-3.0, 11.5, -2.0), center.add(-1.0, 0.1, -0.8), null, 1.1f, 1.45f, 1.45f, 4.2));
        AbilityManager.delay(sw, t0 + 21L, () ->
            dropAstralMeteorBlock(sw, elara, center.add(3.0, 11.5, 2.0), center.add(1.0, 0.1, 0.8), null, 1.1f, 1.45f, 1.45f, 4.2));
        AbilityManager.delay(sw, t0 + 24L, () ->
            dropAstralMeteorBlock(sw, elara, center.add(0.0, 13.0, 0.0), center, target, 1.75f, 2.65f, 2.15f, 5.6));
        elara.addStarSigil(1);
    }

    /**
     * Form 2 Skill D (天陨星落 · Astral Meteor Bombardment):
     * Signature violent block-drop barrage! Summons 5 real spinning Form-2 {@link ModBlocks#ASTRAL_METEOR_BLOCK}
     * cubes raining from the sky onto hostiles across the battlefield and detonating violently one after another!
     */
    public static void castMeteorBombardment(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_METEOR_RAIN, 28);
        ArcaneGrimoireEntity.surgeFleetFlurry(elara, 34);
        long now = sw.getTime();
        Vec3d locked = target.getEntityPos();

        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(),
            SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.25f, 1.15f);

        List<Entity> nearby = sw.getOtherEntities(elara, Box.of(locked, 16.0, 8.0, 16.0),
            e -> e instanceof HostileEntity && e.isAlive());

        for (int i = 0; i < 5; i++) {
            final int idx = i;
            AbilityManager.delay(sw, now + idx * 4L, () -> {
                if (!elara.isAlive()) return;
                LivingEntity chosen = null;
                if (idx == 4 && target.isAlive()) {
                    chosen = target;
                } else if (!nearby.isEmpty()) {
                    Entity cand = nearby.get(idx % nearby.size());
                    if (cand instanceof LivingEntity le && le.isAlive()) chosen = le;
                }
                double ang = idx * (Math.PI * 2.0 / 5.0);
                Vec3d impact = (chosen != null)
                    ? chosen.getEntityPos()
                    : locked.add(Math.cos(ang) * (idx == 4 ? 0.0 : 2.8), 0.1, Math.sin(ang) * (idx == 4 ? 0.0 : 2.8));
                Vec3d sky = impact.add(Math.cos(ang) * 2.6, 10.5 + (idx == 4 ? 2.5 : 0.0), Math.sin(ang) * 2.6);
                float scale = (idx == 4) ? 1.85f : (1.05f + (idx % 2) * 0.25f);
                float dmg = (idx == 4) ? 2.55f : 1.55f;
                dropAstralMeteorBlock(sw, elara, sky, impact, chosen, scale, dmg, dmg * 0.85f, idx == 4 ? 5.4 : 4.0);
            });
        }
        elara.addStarSigil(1);
    }

    /**
     * Form 2 Resonance Liberation (奥义·星海终末域 · Stellarealm Judgment — Shorekeeper × Jinhsi):
     * Consumes all held 星辉印记 (0..3) to unfold a colossal 3D Volumetric Stellarealm Event Horizon,
     * rain 5/7/9/11 orbital White-Gold/Sapphire/Obsidian spears + Helical Liberation Beam + a 2.1× Giant Meteor Supernova!
     */
    public static void castAstralJudgment(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_STAR_DOMAIN, 32);
        ArcaneGrimoireEntity.surgeFleetFlurry(elara, 44);
        int sigils = elara.consumeAllStarSigils();
        int beamCount = 5 + sigils * 2; // 5 / 7 / 9 / 11 orbital spears!
        float scaleMult = 1.65f * (1.0f + sigils * 0.40f);
        Vec3d locked = target.getEntityPos();
        long now = sw.getTime();

        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_STAR_DOMAIN,
            elara.getX(), elara.getY(), elara.getZ(),
            locked.x, locked.y, locked.z,
            1.05f + sigils * 0.12f, elara.getYaw(), SAPPHIRE, STAR_GOLD,
            VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_HEAVY
                | VfxEventPayload.FLAG_DODGE_FLASH | VfxEventPayload.FLAG_FOV_PUNCH));
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.25f, 1.3f);

        for (int i = 0; i < beamCount; i++) {
            final int idx = i;
            AbilityManager.delay(sw, now + 3L + idx * 2L, () -> {
                if (!elara.isAlive()) return;
                Vec3d center = target.isAlive() ? target.getEntityPos() : locked;
                double ang = idx * (Math.PI * 2.0 / beamCount) + idx * 0.35;
                double rad = (idx == beamCount - 1) ? 0.0 : (1.4 + (idx % 2) * 1.6);
                Vec3d hit = center.add(Math.cos(ang) * rad, 0.3, Math.sin(ang) * rad);
                Vec3d sky = hit.add(Math.cos(ang) * 1.9, 9.6, Math.sin(ang) * 1.9);
                int col = (idx % 3 == 0) ? STAR_GOLD : ((idx % 3 == 1) ? CYAN_GLOW : SAPPHIRE);
                StarlightAbilities.drawStarBeam(sw, sky, hit, col);
                sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.5f), hit.x, hit.y + 0.1, hit.z, 8, 0.45, 0.25, 0.45, 0.02);
                sw.spawnParticles(ParticleTypes.END_ROD, hit.x, hit.y, hit.z, 8, 0.3, 0.3, 0.3, 0.08);
                ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 0.85f, 1.15f + (idx % 4) * 0.15f);
                StarlightAbilities.damageNearbyHostiles(sw, elara, hit, 3.2, scaleMult * 0.45f, null);
            });
        }

        // Colossal 2.1× Giant Form-2 Astral Meteor Block crashing down as the Supernova finale!
        AbilityManager.delay(sw, now + 4L + beamCount * 2L, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos() : locked;
            dropAstralMeteorBlock(sw, elara, c.add(0.0, 13.5, 0.0), c, target, 2.10f, scaleMult * 1.35f, scaleMult * 1.0f, 6.2);
        });
    }

    /**
     * Form 2 Skill F (共鸣回路·裂穹星斩 · Dimension Rift Slash — Jinhsi × Cartethyia):
     * Motion-warped triple-blink assault! Leaves frozen skeletal afterimages at each slash vertex, carves
     * 3 intersecting 3D space-tearing slash ribbons &amp; suspended cosmic void rifts, then snaps to detonate all 3!
     */
    public static void castDimensionRiftSlash(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        if (target == null || !target.isAlive()) return;
        elara.playAnim(ElaraEntity.ANIM_F2_DIMENSION_RIFT, 26);
        ArcaneGrimoireEntity.surgeFleetFlurry(elara, 34);
        long t0 = sw.getTime();
        Vec3d center = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
        Vec3d origin = elara.getEntityPos();

        // Broadcast full 3-stage 3D Dimension Rift choreography + initial departure ghost!
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_DIMENSION_RIFT,
            origin.x, origin.y, origin.z,
            center.x, center.y, center.z,
            1.22f, elara.getYaw(), STAR_GOLD, CYAN_GLOW,
            VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_AFTERIMAGE | VfxEventPayload.FLAG_SHAKE_LIGHT));

        Vec3d toTgt = center.subtract(origin).multiply(1.0, 0.0, 1.0);
        Vec3d fwd = toTgt.lengthSquared() > 1e-4 ? toTgt.normalize() : new Vec3d(1, 0, 0);
        Vec3d right = new Vec3d(-fwd.z, 0, fwd.x).normalize();

        // Motion-warped double flank blink leaving luminous frozen skeletal afterimages!
        Vec3d[] warpPoints = {
            target.getEntityPos().add(right.multiply(3.1)).add(0, 1.2, 0),
            target.getEntityPos().add(right.multiply(-3.1)).add(fwd.multiply(1.8)).add(0, 1.4, 0)
        };
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            final Vec3d dest = warpPoints[i];
            AbilityManager.delay(sw, t0 + 3L + idx * 4L, () -> {
                if (!elara.isAlive() || !elara.isFormTwo()) return;
                Vec3d depart = elara.getEntityPos();
                VfxEventPayload.broadcast(sw, new VfxEventPayload(
                    elara.getId(), VfxEventPayload.VFX_AFTERIMAGE_ONLY,
                    depart.x, depart.y, depart.z,
                    depart.x, depart.y, depart.z,
                    1.0f, elara.getYaw(), CYAN_GLOW, STAR_GOLD,
                    VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_AFTERIMAGE));
                if (sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(dest))) {
                    elara.requestTeleport(dest.x, dest.y, dest.z);
                    elara.setVelocity(Vec3d.ZERO);
                }
                if (target.isAlive()) {
                    ElaraCombatEngine.facePoint(elara, target.getEntityPos());
                    ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.15f, null);
                }
                ElaraCombatEngine.playSfx(sw, center.x, center.y, center.z,
                    SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.15f, 1.45f + idx * 0.2f);
            });
        }

        // Simultaneous snap-detonation of all 3 suspended dimensional rifts at tick +11 (Hitstop + Heavy Shake, no extra circle clutter!)
        AbilityManager.delay(sw, t0 + 11L, () -> {
            if (!elara.isAlive()) return;
            Vec3d hit = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.5, 0) : center;
            VfxEventPayload.broadcast(sw, new VfxEventPayload(
                elara.getId(), VfxEventPayload.VFX_AFTERIMAGE_ONLY,
                hit.x, hit.y, hit.z, hit.x, hit.y, hit.z,
                1.0f, elara.getYaw(), STAR_GOLD, CYAN_GLOW,
                VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_HEAVY | VfxEventPayload.FLAG_FOV_PUNCH));
            sw.spawnParticles(ParticleTypes.EXPLOSION, hit.x, hit.y, hit.z, 2, 0.5, 0.4, 0.5, 0);
            sw.spawnParticles(ParticleTypes.FIREWORK, hit.x, hit.y, hit.z, 28, 1.0, 0.7, 1.0, 0.12);
            sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.75f), hit.x, hit.y, hit.z, 22, 0.9, 0.5, 0.9, 0.04);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z, SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 1.2f, 1.35f);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z, SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.25f, 1.0f);
            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 2.55f, null);
            StarlightAbilities.damageNearbyHostiles(sw, elara, hit, 5.0, 1.95f, target);
        });
        elara.addStarSigil(2);
    }

    /**
     * Form 2 Skill G (空中下劈·陨星裂地斩 · Aerial Plunge Breaker):
     * Rockets briefly skyward then warps straight down onto the target pack with a blazing vertical spiral
     * ribbon + double ground shockwave dome, launching nearby hostiles skyward!
     */
    public static void castPlungeBreaker(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        if (target == null || !target.isAlive()) return;
        elara.playAnim(ElaraEntity.ANIM_F2_PLUNGE_BREAKER, 22);
        ArcaneGrimoireEntity.surgeFleetFlurry(elara, 28);
        long t0 = sw.getTime();
        Vec3d tgtGround = target.getEntityPos();
        Vec3d apex = tgtGround.add(0, 5.2, 0);

        Vec3d start = elara.getEntityPos();
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_AFTERIMAGE_ONLY,
            start.x, start.y, start.z, apex.x, apex.y, apex.z,
            1.0f, elara.getYaw(), STAR_GOLD, CYAN_GLOW,
            VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_AFTERIMAGE));
        if (sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(apex))) {
            elara.requestTeleport(apex.x, apex.y, apex.z);
            elara.setVelocity(Vec3d.ZERO);
        }
        ElaraCombatEngine.playSfx(sw, apex.x, apex.y, apex.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.85f);

        AbilityManager.delay(sw, t0 + 6L, () -> {
            if (!elara.isAlive() || !elara.isFormTwo()) return;
            Vec3d hit = target.isAlive() ? target.getEntityPos() : tgtGround;
            Vec3d land = hit.add(0, 1.15, 0);
            if (sw.isSpaceEmpty(elara, elara.getDimensions(elara.getPose()).getBoxAt(land))) {
                elara.requestTeleport(land.x, land.y, land.z);
                elara.setVelocity(Vec3d.ZERO);
            }
            VfxEventPayload.broadcast(sw, new VfxEventPayload(
                elara.getId(), VfxEventPayload.VFX_PLUNGE_BREAKER,
                apex.x, apex.y, apex.z, hit.x, hit.y, hit.z,
                1.25f, elara.getYaw(), STAR_GOLD, CYAN_GLOW,
                VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_HEAVY | VfxEventPayload.FLAG_FOV_PUNCH));
            sw.spawnParticles(ParticleTypes.EXPLOSION_EMITTER, hit.x, hit.y + 0.3, hit.z, 1, 0, 0, 0, 0);
            sw.spawnParticles(new DustParticleEffect(COSMIC_BLACK, 1.7f), hit.x, hit.y + 0.3, hit.z, 20, 1.1, 0.3, 1.1, 0.04);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z, SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 1.0f, 1.15f);

            if (target.isAlive()) {
                ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 2.35f, null);
                target.setVelocity(target.getVelocity().x * 0.3, 0.62, target.getVelocity().z * 0.3);
                target.velocityDirty = true;
            }
            List<Entity> mobs = sw.getOtherEntities(elara, Box.of(hit, 11.0, 5.0, 11.0),
                e -> e instanceof HostileEntity && e.isAlive() && e != target);
            for (Entity e : mobs) {
                if (e.squaredDistanceTo(hit) <= 5.2 * 5.2 && e instanceof LivingEntity le) {
                    ElaraCombatEngine.dealAbilityDamage(sw, elara, le, 1.75f, null);
                    le.setVelocity(le.getVelocity().x * 0.4, 0.56, le.getVelocity().z * 0.4);
                    le.velocityDirty = true;
                }
            }
        });
        elara.addStarSigil(1);
    }

    // ==================== REAL 3D FALLING ASTRAL METEOR BLOCK ENGINE ====================

    /**
     * Spawns a real 3D translucent Deep-Obsidian + Star-Gold {@link ModBlocks#ASTRAL_METEOR_BLOCK} cube
     * via vanilla {@link DisplayEntity.BlockDisplayEntity} high in the sky, spins it violently as it
     * plummets onto enemies with blazing starlight-obsidian contrails, swells critically, and detonates
     * in a thunderous AoE explosion (with ZERO block/terrain destruction!).
     */
    public static void dropAstralMeteorBlock(ServerWorld sw, ElaraEntity elara, Vec3d skyOrigin, Vec3d fallbackImpact,
                                             LivingEntity trackTarget, float cubeScale,
                                             float directMult, float aoeMult, double aoeRadius) {
        DisplayEntity.BlockDisplayEntity blockDisp = new DisplayEntity.BlockDisplayEntity(EntityType.BLOCK_DISPLAY, sw);
        blockDisp.setBlockState(ModBlocks.ASTRAL_METEOR_BLOCK.getDefaultState());
        blockDisp.setBrightness(Brightness.FULL);
        blockDisp.setTeleportDuration(2);
        blockDisp.setInterpolationDuration(2);
        blockDisp.setViewRange(2.5f);
        blockDisp.setPosition(skyOrigin.x, skyOrigin.y, skyOrigin.z);
        blockDisp.setTransformation(centeredCubeTransform(0.22f, 0f, 0f, 0f));
        sw.spawnEntity(blockDisp);

        ElaraCombatEngine.playSfx(sw, skyOrigin.x, skyOrigin.y, skyOrigin.z,
            SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.65f);

        final long t0 = sw.getTime();
        final int chargeTicks = 4;
        final int fallTicks = 8;
        final int totalFlight = chargeTicks + fallTicks;
        final float spinDir = (elara.getRandom().nextBoolean() ? 1.0f : -1.0f);

        DustParticleEffect goldDust = new DustParticleEffect(STAR_GOLD, 1.55f);
        DustParticleEffect sapDust  = new DustParticleEffect(SAPPHIRE, 1.45f);
        DustParticleEffect obsDust  = new DustParticleEffect(COSMIC_BLACK, 1.65f);

        // Animate materialize + violent tumbling plummet every tick
        AbilityManager.schedule(sw, t0 + totalFlight - 1L, () -> {
            if (blockDisp.isRemoved()) return;
            long age = sw.getTime() - t0;
            Vec3d ground = (trackTarget != null && trackTarget.isAlive()) ? trackTarget.getEntityPos().add(0, 0.4, 0) : fallbackImpact;

            if (age < chargeTicks) {
                float u = (age + 1) / (float) chargeTicks;
                float s = 0.25f + (cubeScale - 0.25f) * u;
                blockDisp.setTransformation(centeredCubeTransform(s, age * 0.45f * spinDir, age * 0.6f, age * 0.3f));
                // Glowing ground warning ring directly below meteor
                for (int i = 0; i < 12; i++) {
                    double a = age * 0.35 + i * (Math.PI * 2.0 / 12.0);
                    double r = aoeRadius * (0.45 + 0.55 * (1.0 - u));
                    sw.spawnParticles((i % 2 == 0) ? goldDust : obsDust,
                        ground.x + Math.cos(a) * r, ground.y + 0.12, ground.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
                }
            } else {
                float f = Math.min(1.0f, (age - chargeTicks + 1) / (float) fallTicks);
                double easeFall = f * f; // accelerating gravity crash!
                Vec3d pos = skyOrigin.lerp(ground, easeFall);
                blockDisp.setPosition(pos.x, pos.y, pos.z);
                float rot = age * 0.65f * spinDir;
                float s = (f > 0.85f) ? cubeScale * 1.28f : cubeScale;
                blockDisp.setTransformation(centeredCubeTransform(s, rot, rot * 1.35f, rot * 0.7f));

                // Blazing golden-sapphire-obsidian falling meteor wake!
                sw.spawnParticles(goldDust, pos.x, pos.y + 0.3, pos.z, 4, 0.35 * cubeScale, 0.35, 0.35 * cubeScale, 0.02);
                sw.spawnParticles(sapDust,  pos.x, pos.y + 0.5, pos.z, 3, 0.30 * cubeScale, 0.35, 0.30 * cubeScale, 0.02);
                sw.spawnParticles(obsDust,  pos.x, pos.y + 0.4, pos.z, 4, 0.40 * cubeScale, 0.35, 0.40 * cubeScale, 0.02);
                sw.spawnParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.2, pos.z, 2, 0.25, 0.25, 0.25, 0.04);
            }
        });

        // Violent Impact Detonation!
        AbilityManager.delay(sw, t0 + totalFlight, () -> {
            Vec3d hit = (trackTarget != null && trackTarget.isAlive()) ? trackTarget.getEntityPos().add(0, 0.4, 0) : fallbackImpact;
            if (!blockDisp.isRemoved()) blockDisp.discard();

            // Subtle single ripple only on giant centerpiece meteors (zero ring spam during 5-meteor barrages!)
            if (cubeScale >= 1.5f) {
                VfxEventPayload.broadcast(sw, new VfxEventPayload(
                    elara.getId(), VfxEventPayload.VFX_SHOCKWAVE_BURST,
                    hit.x, hit.y + 0.15, hit.z, hit.x, hit.y + 0.15, hit.z,
                    1.15f, elara.getYaw(), STAR_GOLD, SAPPHIRE,
                    VfxEventPayload.FLAG_FORM_TWO | VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_HEAVY));
            }
            sw.spawnParticles(cubeScale >= 1.5f ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION,
                hit.x, hit.y + 0.4, hit.z, cubeScale >= 1.5f ? 1 : 3, 0.5, 0.3, 0.5, 0.0);
            sw.spawnParticles(ParticleTypes.FIREWORK, hit.x, hit.y + 0.7, hit.z, (int) (22 * cubeScale),
                aoeRadius * 0.32, 0.8, aoeRadius * 0.32, 0.14);

            int ringPts = (int) (24 + aoeRadius * 5);
            for (int i = 0; i < ringPts; i++) {
                double a = i * (Math.PI * 2.0 / ringPts);
                double px = hit.x + Math.cos(a) * aoeRadius;
                double pz = hit.z + Math.sin(a) * aoeRadius;
                DustParticleEffect col = (i % 3 == 0) ? obsDust : ((i % 3 == 1) ? goldDust : new DustParticleEffect(CYAN_GLOW, 1.55f));
                sw.spawnParticles(col, px, hit.y + 0.2, pz, 2, 0.08, 0.12, 0.08, 0.03);
            }
            sw.spawnParticles(obsDust, hit.x, hit.y + 0.6, hit.z, 20, aoeRadius * 0.35, 0.6, aoeRadius * 0.35, 0.04);

            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z,
                SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, Math.min(1.4f, 0.75f * cubeScale), 1.1f);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z,
                SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.15f, 0.95f);

            if (trackTarget != null && trackTarget.isAlive() && trackTarget.squaredDistanceTo(hit) <= (aoeRadius + 1.5) * (aoeRadius + 1.5)) {
                ElaraCombatEngine.dealAbilityDamage(sw, elara, trackTarget, directMult, null);
                trackTarget.setVelocity(trackTarget.getVelocity().x * 0.3, 0.45, trackTarget.getVelocity().z * 0.3);
                trackTarget.velocityDirty = true;
            }
            List<Entity> mobs = sw.getOtherEntities(elara, Box.of(hit, aoeRadius * 2, aoeRadius * 1.5, aoeRadius * 2),
                e -> e instanceof HostileEntity && e.isAlive());
            double r2 = aoeRadius * aoeRadius;
            for (Entity e : mobs) {
                if (e == trackTarget) continue;
                if (e.squaredDistanceTo(hit) <= r2) {
                    LivingEntity le = (LivingEntity) e;
                    ElaraCombatEngine.dealAbilityDamage(sw, elara, le, aoeMult, null);
                    Vec3d away = le.getEntityPos().subtract(hit).multiply(1.0, 0.0, 1.0);
                    Vec3d kb = (away.lengthSquared() > 1e-4 ? away.normalize().multiply(0.55) : Vec3d.ZERO).add(0, 0.38, 0);
                    le.setVelocity(kb);
                    le.velocityDirty = true;
                }
            }
        });
    }

    /** Creates a rotation-centered {@link AffineTransformation} so a BlockDisplay cube spins cleanly around its center. */
    private static AffineTransformation centeredCubeTransform(float scale, float rx, float ry, float rz) {
        Quaternionf rot = new Quaternionf().rotateXYZ(rx, ry, rz);
        Vector3f half = new Vector3f(-0.5f * scale, -0.5f * scale, -0.5f * scale);
        rot.transform(half);
        return new AffineTransformation(half, rot, new Vector3f(scale, scale, scale), null);
    }
}
