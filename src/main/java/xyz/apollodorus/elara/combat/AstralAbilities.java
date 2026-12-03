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
     * 3A (奇点牵引 · Event Horizon):
     * Summons a Black Hole singularity either grounded (~+0.65m) or hovering in mid-air (~+1.6~2.3m),
     * continuously pulling nearby hostiles smoothly inward for 36 ticks to set up 4A's Gravitational Collapse!
     */
    public static void castCombo3(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_3A, 18);
        // Dynamic height: ~55% mid-air hovering singularity, ~45% low/ground-hugging singularity (never rigidly fixed!)
        double heightOffset = elara.getRandom().nextFloat() < 0.55f
            ? (1.55 + elara.getRandom().nextDouble() * 0.75)
            : (0.55 + elara.getRandom().nextDouble() * 0.25);
        Vec3d singularity = target.getEntityPos().add(0, heightOffset, 0);
        long t0 = sw.getTime();
        int dur = 36;
        ACTIVE_SINGULARITIES.put(elara.getUuid(), new SingularityAnchor(singularity, t0 + dur + 35L));

        ElaraCombatEngine.playSfx(sw, singularity.x, singularity.y, singularity.z,
            SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.8f, 0.65f);
        ElaraCombatEngine.playSfx(sw, singularity.x, singularity.y, singularity.z,
            SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 0.65f, 0.55f);

        DustParticleEffect blackCore = new DustParticleEffect(COSMIC_BLACK, 1.85f);
        DustParticleEffect darkHalo  = new DustParticleEffect(VOID_UMBRA, 1.35f);
        DustParticleEffect goldDisk  = new DustParticleEffect(STAR_GOLD, 1.05f);
        DustParticleEffect cyanDisk  = new DustParticleEffect(CYAN_GLOW, 0.95f);

        AbilityManager.schedule(sw, t0 + dur, () -> {
            long age = sw.getTime() - t0;
            double spin = age * 0.24;

            // 1. Dense obsidian-black event horizon sphere
            sw.spawnParticles(blackCore, singularity.x, singularity.y, singularity.z, 7, 0.24, 0.24, 0.24, 0.0);
            if (age % 2 == 0) {
                sw.spawnParticles(darkHalo, singularity.x, singularity.y, singularity.z, 5, 0.42, 0.36, 0.42, 0.01);
                // Tilted spinning relativistic accretion disk (gold inner rim + cyan/sapphire outer wisps)
                for (int i = 0; i < 12; i++) {
                    double a = spin + i * (Math.PI * 2 / 12);
                    double rx = Math.cos(a) * 1.45;
                    double rz = Math.sin(a) * 1.45;
                    double ry = Math.sin(a + 0.6) * 0.35; // gentle cosmic tilt
                    sw.spawnParticles(i % 3 == 0 ? goldDisk : cyanDisk,
                        singularity.x + rx, singularity.y + ry, singularity.z + rz, 1, 0, 0, 0, 0);
                }
                // Inward-spiraling gravity stream motes being drawn into the core
                for (int k = 0; k < 3; k++) {
                    double a = -spin * 1.5 + k * (Math.PI * 2 / 3);
                    double rIn = 3.2 - ((age * 0.16 + k * 0.9) % 2.6);
                    double py = singularity.y + Math.sin(a) * 0.45;
                    sw.spawnParticles(k == 0 ? ParticleTypes.PORTAL : ParticleTypes.END_ROD,
                        singularity.x + Math.cos(a) * rIn, py, singularity.z + Math.sin(a) * rIn,
                        1, 0, 0, 0, 0);
                }
            }

            // 2. Continuous gravitational pull on all hostiles within 5.6 blocks!
            if (age % 3 == 0) {
                List<Entity> mobs = sw.getOtherEntities(elara, Box.of(singularity, 11.2, 7.5, 11.2),
                    e -> e instanceof HostileEntity && e.isAlive());
                for (Entity e : mobs) {
                    LivingEntity le = (LivingEntity) e;
                    Vec3d mobCenter = le.getEntityPos().add(0, le.getHeight() * 0.5, 0);
                    Vec3d toCore = singularity.subtract(mobCenter);
                    double dist = toCore.length();
                    if (dist > 0.65 && dist <= 5.8) {
                        double pullStrength = Math.min(0.28, 0.10 + (dist / 5.8) * 0.16);
                        Vec3d pull = toCore.normalize().multiply(pullStrength);
                        Vec3d curV = le.getVelocity();
                        // Blend smoothly toward the singularity so enemies cluster tightly for 4A!
                        le.setVelocity(curV.x * 0.55 + pull.x, Math.max(-0.25, Math.min(0.32, curV.y * 0.5 + pull.y + 0.04)), curV.z * 0.55 + pull.z);
                        le.velocityDirty = true;
                    }
                    le.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 25, 1, false, false));
                }
            }

            // 3. Two gentle gravitational crush ticks during the pull
            if (age == 14 || age == 30) {
                StarlightAbilities.damageNearbyHostiles(sw, elara, singularity, 4.2, 0.72f, null);
                ElaraCombatEngine.playSfx(sw, singularity.x, singularity.y, singularity.z,
                    SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.75f, 0.72f);
            }
        });
    }

    /**
     * 4A (引力坍缩 · Gravitational Collapse):
     * Logically detonates 3A's active Singularity (or collapses directly on target):
     * <ol>
     *   <li><b>Implosion Phase (0–9 ticks)</b>: rapidly shrinks a dark+sapphire+gold gravity shell inward
     *       from radius 4.4 → 0.2 while yanking every enemy dead-center;</li>
     *   <li><b>Collapse Detonation (tick 9)</b>: violent black-core + white-gold relativistic shockwave ring
     *       &amp; brief polar jets (zero terrain destruction), dealing heavy AoE collapse damage + {@code +1 星辉印记}!</li>
     * </ol>
     */
    public static void castCombo4(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F2_4A, 20);
        long now = sw.getTime();

        // Chain logically onto 3A's active singularity if it's still live & near the target!
        Vec3d anchor = target.getEntityPos().add(0, target.getHeight() * 0.55, 0);
        SingularityAnchor activeSing = ACTIVE_SINGULARITIES.remove(elara.getUuid());
        if (activeSing != null && now <= activeSing.expiresAtTick && activeSing.pos.squaredDistanceTo(anchor) <= 49.0) {
            anchor = activeSing.pos;
        }
        final Vec3d collapseCore = anchor;

        ElaraCombatEngine.playSfx(sw, collapseCore.x, collapseCore.y, collapseCore.z,
            SoundEvents.BLOCK_BEACON_AMBIENT, SoundCategory.PLAYERS, 1.0f, 0.55f);

        DustParticleEffect blackDust = new DustParticleEffect(COSMIC_BLACK, 1.95f);
        DustParticleEffect umbraDust = new DustParticleEffect(VOID_UMBRA, 1.55f);
        DustParticleEffect goldDust  = new DustParticleEffect(STAR_GOLD, 1.5f);
        DustParticleEffect sapDust   = new DustParticleEffect(SAPPHIRE, 1.45f);
        DustParticleEffect whtDust   = new DustParticleEffect(PURE_WHT, 1.65f);

        // Phase 1: 9-tick rapid inward gravitational implosion (radius 4.4 -> 0.25)
        final int windup = 9;
        AbilityManager.schedule(sw, now + windup - 1L, () -> {
            double u = Math.min(1.0, (sw.getTime() - now) / (double) windup);
            double r = Math.max(0.25, 4.4 * (1.0 - u * u));
            double spin = u * Math.PI * 2.5;
            sw.spawnParticles(blackDust, collapseCore.x, collapseCore.y, collapseCore.z, 8, 0.18 + (1.0 - u) * 0.25, 0.18 + (1.0 - u) * 0.25, 0.18 + (1.0 - u) * 0.25, 0);
            for (int i = 0; i < 16; i++) {
                double a = spin + i * (Math.PI * 2 / 16);
                double elev = ((i % 4) - 1.5) * 0.45 * (1.0 - u * 0.7);
                DustParticleEffect p = (i % 3 == 0) ? blackDust : ((i % 3 == 1) ? sapDust : goldDust);
                sw.spawnParticles(p, collapseCore.x + Math.cos(a) * r, collapseCore.y + elev, collapseCore.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
            }
            // Final tight pinch-inward pull right before collapse detonation!
            if (sw.getTime() == now + 3 || sw.getTime() == now + 6) {
                List<Entity> mobs = sw.getOtherEntities(elara, Box.of(collapseCore, 9.6, 7.0, 9.6),
                    e -> e instanceof HostileEntity && e.isAlive());
                for (Entity e : mobs) {
                    LivingEntity le = (LivingEntity) e;
                    Vec3d toC = collapseCore.subtract(le.getEntityPos().add(0, le.getHeight() * 0.5, 0));
                    if (toC.lengthSquared() > 0.36) {
                        Vec3d pinch = toC.normalize().multiply(0.38);
                        le.setVelocity(pinch.x, Math.max(-0.2, Math.min(0.35, pinch.y + 0.08)), pinch.z);
                        le.velocityDirty = true;
                    }
                }
            }
        });

        // Phase 2: Singularity Gravitational Collapse Detonation!
        AbilityManager.delay(sw, now + windup, () -> {
            // Compressed black core flash + relativistic polar jets (up & down)
            sw.spawnParticles(blackDust, collapseCore.x, collapseCore.y, collapseCore.z, 26, 0.75, 0.65, 0.75, 0.04);
            sw.spawnParticles(whtDust,   collapseCore.x, collapseCore.y, collapseCore.z, 18, 0.45, 0.45, 0.45, 0.05);
            for (double dy = -3.0; dy <= 5.5; dy += 0.45) {
                sw.spawnParticles(Math.abs(dy) < 1.2 ? blackDust : (dy > 0 ? goldDust : sapDust),
                    collapseCore.x, collapseCore.y + dy, collapseCore.z, 2, 0.16, 0.05, 0.16, 0);
            }
            // Expanding obsidian + star-gold + cyan equatorial shockwave ring
            for (int i = 0; i < 34; i++) {
                double a = i * (Math.PI * 2 / 34);
                double cx = collapseCore.x + Math.cos(a) * 3.9;
                double cz = collapseCore.z + Math.sin(a) * 3.9;
                sw.spawnParticles((i % 3 == 0) ? blackDust : ((i % 3 == 1) ? goldDust : new DustParticleEffect(CYAN_GLOW, 1.55f)),
                    cx, collapseCore.y, cz, 1, 0, 0.06, 0, 0.02);
                if (i % 2 == 0) {
                    sw.spawnParticles(umbraDust, collapseCore.x + Math.cos(a) * 2.2, collapseCore.y + 0.15, collapseCore.z + Math.sin(a) * 2.2, 1, 0, 0.04, 0, 0.01);
                }
            }
            sw.spawnParticles(ParticleTypes.END_ROD, collapseCore.x, collapseCore.y, collapseCore.z, 22, 1.1, 0.8, 1.1, 0.11);
            sw.spawnParticles(ParticleTypes.SMOKE,   collapseCore.x, collapseCore.y, collapseCore.z, 18, 0.9, 0.6, 0.9, 0.06);

            ElaraCombatEngine.playSfx(sw, collapseCore.x, collapseCore.y, collapseCore.z,
                SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 0.85f, 1.35f);
            ElaraCombatEngine.playSfx(sw, collapseCore.x, collapseCore.y, collapseCore.z,
                SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 1.0f, 0.8f);

            // Heavy collapse AoE damage + brief shock impulse on all gathered hostiles!
            List<Entity> victims = sw.getOtherEntities(elara, Box.of(collapseCore, 9.2, 6.5, 9.2),
                e -> e instanceof HostileEntity && e.isAlive());
            for (Entity e : victims) {
                LivingEntity le = (LivingEntity) e;
                float mult = (le == target) ? 2.25f : 1.90f;
                ElaraCombatEngine.dealAbilityDamage(sw, elara, le, mult, null);
                Vec3d out = le.getEntityPos().subtract(collapseCore);
                Vec3d dir = out.horizontalLengthSquared() < 1e-4 ? new Vec3d(0, 0.35, 0) : out.multiply(1, 0, 1).normalize().multiply(0.55).add(0, 0.32, 0);
                le.setVelocity(dir);
                le.velocityDirty = true;
            }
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
