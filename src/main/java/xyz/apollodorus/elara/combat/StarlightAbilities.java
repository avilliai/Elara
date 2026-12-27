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
import xyz.apollodorus.elara.entity.ArcaneGrimoireEntity;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.projectile.StarBoltEntity;
import xyz.apollodorus.elara.net.VfxEventPayload;

import java.util.List;

/**
 * Elara Form 1 (晨星法师 · Dawnstar Mage) — Pure Ice-Blue, Cloud-White &amp; Star-Gold Celestial Caster Kit!
 * Zero cherry blossoms, zero silly spinning — poised, graceful mage choreography with rich crowd-control skills:
 * <ul>
 *   <li><b>1A 星屑轻点</b> — graceful diagonal staff flick firing twin swift Starlight Bolts.</li>
 *   <li><b>2A 双星弧光</b> — reverse staff arc launching twin crossing Ice-Blue &amp; Gold crescent ribbons.</li>
 *   <li><b>3A 失重星锚</b> — delicate left-hand lift suspending a single target in Zero-Gravity before a crisp starbeam drop!</li>
 *   <li><b>4A 聚星牵引</b> — smooth arcane pull drawing nearby hostiles into a tight cluster before shattering them!</li>
 *   <li><b>5A 终结·坠星齐奏</b> — high skyward invocation raining 3 converging shooting stars (+1 星辉印记).</li>
 *   <li><b>Skill 1 星纱斥力 (Starveil Repulse)</b> — poised vertical staff-plant expanding triple Ice-Blue &amp; Gold knockback rings + ally Speed/Regen (+1 星辉印记).</li>
 *   <li><b>Skill 2 星缚失重 (Zero-G Starbind)</b> — locks a dangerous target high in Zero-Gravity stasis with rotating astrolabe rings, then pierces it!</li>
 *   <li><b>Skill 3 星潮聚引 (Starlight Vortex Pull)</b> — 2.2s luminous gravity well continuously pulling scattered hostiles together before an AoE chime burst (+1 星辉印记)!</li>
 * </ul>
 */
public final class StarlightAbilities {
    private StarlightAbilities() {}

    public static final int ICE_BLUE  = 0x7EC8FF;
    public static final int CLOUD_WHT = 0xF0F7FF;
    public static final int STAR_GOLD = 0xFFE28A;
    public static final int CYAN_MIST = 0x9BE5FF;

    /** Returns the live world-space position of Elara's independent Floating Grimoire entity! */
    public static Vec3d grimoireOrigin(ElaraEntity elara) {
        return ArcaneGrimoireEntity.primaryPosOf(elara);
    }

    private static Vec3d forwardFlank(ElaraEntity elara, double fwdDist, double rightDist, double upDist) {
        Vec3d fwd = elara.getRotationVector().multiply(1.0, 0.0, 1.0);
        if (fwd.lengthSquared() < 1e-4) fwd = new Vec3d(0, 0, 1);
        fwd = fwd.normalize();
        Vec3d right = new Vec3d(-fwd.z, 0.0, fwd.x).normalize();
        return elara.getEyePos().add(fwd.multiply(fwdDist)).add(right.multiply(rightDist)).add(0.0, upDist, 0.0);
    }

    /** 1A (星页连射): Swoops her floating Grimoire forward-right, bursts fluttering pages, and fires twin Starlight Bolts! */
    public static void castCombo1(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_1A, 12);
        ArcaneGrimoireEntity.commandPrimary(elara, forwardFlank(elara, 1.35, 0.85, 0.05), target, 14, 0.78f);
        float dmg = (float) (ConfigManager.get().behavior.rangedDamage * 0.72);
        spawnGrimoireSigilRing(sw, elara, 1.0);
        Vec3d slashOrigin = elara.getEntityPos().add(0, 1.15, 0);
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_SLASH_ARC,
            slashOrigin.x, slashOrigin.y, slashOrigin.z,
            target.getX(), target.getY() + target.getHeight() * 0.5, target.getZ(),
            0.82f, elara.getYaw(), ICE_BLUE, CLOUD_WHT, 0));
        fireBolt(sw, elara, target, dmg, false, false, 1.85f, 1.1f);
        AbilityManager.delay(sw, sw.getTime() + 3, () -> {
            if (elara.isAlive() && target.isAlive()) {
                fireBolt(sw, elara, target, dmg, false, false, 1.95f, 0.9f);
            }
        });
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.9f, 1.45f);
    }

    /** 2A (弧页双斩): Sweeps the Grimoire gracefully across to her left-front flank unleashing twin crossing arcane ribbons! */
    public static void castCombo2(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_2A, 14);
        ArcaneGrimoireEntity.commandPrimary(elara, forwardFlank(elara, 1.45, -0.95, 0.18), target, 16, 0.86f);
        Vec3d start = grimoireOrigin(elara);
        spawnGrimoireSigilRing(sw, elara, 1.15);
        Vec3d end = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_SLASH_ARC,
            elara.getX(), elara.getY() + 1.1, elara.getZ(),
            end.x, end.y, end.z,
            1.05f, elara.getYaw(), STAR_GOLD, ICE_BLUE, VfxEventPayload.FLAG_REVERSE_ARC));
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
            double spread = Math.sin(u * Math.PI) * 1.4;
            Vec3d pL = mid.add(right.multiply(-spread)).add(0, Math.sin(u * Math.PI) * 0.35, 0);
            Vec3d pR = mid.add(right.multiply(spread)).add(0, Math.sin(u * Math.PI) * 0.35, 0);
            sw.spawnParticles(new DustParticleEffect(ICE_BLUE, 1.3f), pL.x, pL.y, pL.z, 2, 0.04, 0.04, 0.04, 0);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.25f), pR.x, pR.y, pR.z, 2, 0.04, 0.04, 0.04, 0);
            sw.spawnParticles(ParticleTypes.END_ROD, pL.x, pL.y, pL.z, 1, 0, 0, 0, 0);
            sw.spawnParticles(ParticleTypes.END_ROD, pR.x, pR.y, pR.z, 1, 0, 0, 0, 0);
        });

        AbilityManager.delay(sw, t0 + dur, () -> {
            if (!target.isAlive()) return;
            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
            ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.22f, null);
            damageNearbyHostiles(sw, elara, c, 2.5, 1.22f * 0.5f, target);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.4f), c.x, c.y, c.z, 14, 0.4, 0.4, 0.4, 0.05);
            sw.spawnParticles(new DustParticleEffect(CLOUD_WHT, 1.2f), c.x, c.y, c.z, 10, 0.35, 0.35, 0.35, 0.05);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 0.9f, 1.6f);
        });
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.75f, 1.65f);
    }

    /** 3A (书狱失重 · Grimoire Zero-G Anchor): Rockets her Grimoire directly ABOVE the target with swirling pages, lifts high, then beams down! */
    public static void castCombo3(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_3A, 20);
        ArcaneGrimoireEntity.commandPrimary(elara, target.getEntityPos().add(0.0, target.getHeight() + 2.8, 0.0), target, 24, 0.96f);
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.LEVITATION, 22, 3, false, false));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 50, 0, false, false));
        target.setVelocity(target.getVelocity().x * 0.15, 0.52, target.getVelocity().z * 0.15);
        target.velocityDirty = true;

        final long t0 = sw.getTime();
        final int dur = 20;
        AbilityManager.schedule(sw, t0 + dur - 1L, () -> {
            if (!target.isAlive()) return;
            long age = sw.getTime() - t0;
            // Phase 1 (first 8 ticks): brisk upward lift (~5 blocks high); Phase 2: weightless hover at apex
            Vec3d v = target.getVelocity();
            double liftVy = (age < 8) ? 0.44 : 0.06;
            target.setVelocity(v.x * 0.45, liftVy, v.z * 0.45);
            target.velocityDirty = true;

            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
            double spin = age * 0.28;
            for (int i = 0; i < 10; i++) {
                double a = spin + i * (Math.PI * 2 / 10);
                double px = c.x + Math.cos(a) * 1.15;
                double pz = c.z + Math.sin(a) * 1.15;
                sw.spawnParticles(new DustParticleEffect((i % 2 == 0) ? STAR_GOLD : ICE_BLUE, 1.05f),
                    px, c.y + Math.sin(a * 2.0) * 0.2, pz, 1, 0, 0, 0, 0);
            }
            if (age % 3 == 0) {
                sw.spawnParticles(ParticleTypes.END_ROD, c.x, c.y - 0.3, c.z, 2, 0.35, 0.15, 0.35, 0.03);
            }
        });

        AbilityManager.delay(sw, t0 + dur, () -> {
            if (!target.isAlive()) return;
            target.removeStatusEffect(StatusEffects.LEVITATION);
            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
            drawStarBeam(sw, grimoireOrigin(elara), c, STAR_GOLD);
            ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.35f, null);
            target.setVelocity(0.0, -0.85, 0.0);
            target.velocityDirty = true;
            sw.spawnParticles(ParticleTypes.FIREWORK, c.x, c.y, c.z, 12, 0.35, 0.35, 0.35, 0.08);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.95f, 1.55f);
        });
        ElaraCombatEngine.playSfx(sw, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.35f);
    }

    /** 4A (聚页星漩 · Grimoire Gravity Pull): Sends the Grimoire into the center of the pull vortex swirling glowing pages as hostiles converge! */
    public static void castCombo4(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_4A, 18);
        final Vec3d anchor = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
        ArcaneGrimoireEntity.commandPrimary(elara, anchor.add(0.0, 1.75, 0.0), target, 22, 0.95f);
        final long t0 = sw.getTime();
        final int dur = 18;
        final double pullRadius = 6.5;

        ElaraCombatEngine.playSfx(sw, anchor.x, anchor.y, anchor.z, SoundEvents.BLOCK_BEACON_AMBIENT, SoundCategory.PLAYERS, 0.75f, 1.65f);

        AbilityManager.schedule(sw, t0 + dur - 1L, () -> {
            long age = sw.getTime() - t0;
            Vec3d c = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.5, 0) : anchor;
            double r = Math.max(0.7, 2.2 - (age / (double) dur) * 1.5);
            double spin = age * 0.36;
            for (int i = 0; i < 12; i++) {
                double a = spin + i * (Math.PI * 2 / 12);
                sw.spawnParticles(new DustParticleEffect((i % 3 == 0) ? STAR_GOLD : ICE_BLUE, 1.15f),
                    c.x + Math.cos(a) * r, c.y, c.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
            }
            if (age % 2 == 0) {
                pullHostilesToward(sw, elara, c, pullRadius, 0.24);
            }
        });

        AbilityManager.delay(sw, t0 + dur, () -> {
            Vec3d c = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.5, 0) : anchor;
            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.38f, null);
            damageNearbyHostiles(sw, elara, c, 3.4, 1.10f, target);
            sw.spawnParticles(new DustParticleEffect(ICE_BLUE, 1.45f), c.x, c.y, c.z, 18, 0.7, 0.5, 0.7, 0.04);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.35f), c.x, c.y, c.z, 14, 0.6, 0.4, 0.6, 0.04);
            sw.spawnParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 10, 0.4, 0.4, 0.4, 0.07);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 1.0f, 1.4f);
        });
    }

    /** 5A (终结·星典坠歌 · Starfall Cadence): Elevates the Grimoire high overhead blazing with fluttering pages calling 3 shooting stars (+1 星辉印记)! */
    public static void castCombo5(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_5A, 18);
        ArcaneGrimoireEntity.commandPrimary(elara, elara.getEntityPos().add(0.0, 2.55, 0.0), target, 22, 1.0f);
        long now = sw.getTime();
        Vec3d baseTarget = target.getEntityPos().add(0, target.getHeight() * 0.45, 0);

        for (int s = 0; s < 3; s++) {
            final int idx = s;
            AbilityManager.delay(sw, now + 3L + idx * 4L, () -> {
                Vec3d impact = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.4, 0) : baseTarget;
                double ox = (idx - 1) * 1.5;
                double oz = (idx == 1 ? 1.1 : -0.9);
                Vec3d skyStart = impact.add(ox, 7.0, oz);
                drawStarBeam(sw, skyStart, impact, idx == 1 ? STAR_GOLD : ICE_BLUE);
                VfxEventPayload.broadcast(sw, new VfxEventPayload(
                    elara.getId(), VfxEventPayload.VFX_VOLUMETRIC_BEAM,
                    skyStart.x, skyStart.y, skyStart.z,
                    impact.x, impact.y, impact.z,
                    idx == 1 ? 0.78f : 0.58f, elara.getYaw(),
                    idx == 1 ? STAR_GOLD : ICE_BLUE, CLOUD_WHT,
                    idx == 1 ? (VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_LIGHT) : 0));
                if (target.isAlive()) {
                    ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.05f, null);
                }
                damageNearbyHostiles(sw, elara, impact, 3.2, 0.85f, target);
                sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.5f), impact.x, impact.y, impact.z, 14, 0.6, 0.4, 0.6, 0.06);
                sw.spawnParticles(new DustParticleEffect(ICE_BLUE, 1.4f), impact.x, impact.y, impact.z, 14, 0.6, 0.4, 0.6, 0.06);
                sw.spawnParticles(ParticleTypes.END_ROD, impact.x, impact.y, impact.z, 10, 0.4, 0.3, 0.4, 0.08);
                ElaraCombatEngine.playSfx(sw, impact.x, impact.y, impact.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 0.9f, 1.25f + idx * 0.15f);
            });
        }
        elara.addStarSigil(1);
    }

    // ==================== FORM 1 MULTI-SKILL MAGE ARSENAL ====================

    /**
     * Form 1 Skill 1 (星纱斥力 · Starveil Repulse):
     * Poised vertical staff-plant (NO spinning!) expanding 3 crisp Ice-Blue &amp; Gold concentric rings
     * that knock crowding hostiles cleanly away, slow them, bless Elara &amp; owner with Speed + Regen, and grant +1 星辉印记!
     */
    public static void castStarveilRepulse(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_SKILL, 20);
        ArcaneGrimoireEntity.commandPrimary(elara, forwardFlank(elara, 1.25, 0.0, 0.25), target, 22, 0.92f);
        Vec3d origin = elara.getEntityPos().add(0, 0.7, 0);

        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 110, 0, false, false, true));
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 70, 0, false, false, true));
        PlayerEntity owner = elara.getOwner();
        if (owner != null && owner.squaredDistanceTo(elara) <= 144.0) {
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 110, 0, false, false, true));
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 70, 0, false, false, true));
        }

        ElaraCombatEngine.playSfx(sw, origin.x, origin.y, origin.z, SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 0.95f, 1.45f);
        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_SHOCKWAVE_BURST,
            origin.x, origin.y - 0.5, origin.z,
            origin.x, origin.y, origin.z,
            1.45f, elara.getYaw(), ICE_BLUE, STAR_GOLD,
            VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_LIGHT));

        long t0 = sw.getTime();
        for (int wave = 1; wave <= 3; wave++) {
            final double radius = wave * 2.15;
            AbilityManager.delay(sw, t0 + 4L + (wave - 1) * 3L, () -> {
                if (!elara.isAlive()) return;
                Vec3d c = elara.getEntityPos().add(0, 0.55, 0);
                int pts = 28;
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
                    ElaraCombatEngine.dealAbilityDamage(sw, elara, le, 0.95f, null);
                    Vec3d away = e.getEntityPos().subtract(c);
                    if (away.lengthSquared() > 1e-4) {
                        Vec3d push = away.normalize().multiply(0.85).add(0, 0.26, 0);
                        le.setVelocity(push);
                        le.velocityDirty = true;
                    }
                    le.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 60, 1));
                }
            });
        }
        elara.addStarSigil(1);
    }

    /**
     * Form 1 Skill 2 (星缚失重 · Zero-G Starbind):
     * Shared Zero-G concept (Form 1 elegant mage control!): lifts a single dangerous target high into
     * weightless stasis wrapped in dual counter-rotating Ice-Blue &amp; Gold rings for 1.6s, then pierces it!
     */
    public static void castZeroGStarbind(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        if (target == null || !target.isAlive()) return;
        elara.playAnim(ElaraEntity.ANIM_F1_ZEROG, 26);
        ArcaneGrimoireEntity.commandPrimary(elara, target.getEntityPos().add(0.0, 4.2, 0.0), target, 36, 1.0f);
        ElaraCombatEngine.playSfx(sw, target.getX(), target.getY(), target.getZ(), SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.9f, 1.75f);

        target.addStatusEffect(new StatusEffectInstance(StatusEffects.LEVITATION, 38, 4, false, false));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 70, 0, false, false));
        target.setVelocity(0.0, 0.68, 0.0);
        target.velocityDirty = true;

        final long t0 = sw.getTime();
        final int holdTicks = 34;
        AbilityManager.schedule(sw, t0 + holdTicks - 1L, () -> {
            if (!target.isAlive()) return;
            long age = sw.getTime() - t0;
            Vec3d v = target.getVelocity();
            // Phase 1 (first 12 ticks): soar ~8 blocks high into the sky; Phase 2: serene weightless suspension at peak!
            double liftVy = (age < 12) ? 0.56 : 0.05;
            target.setVelocity(v.x * 0.30, liftVy, v.z * 0.30);
            target.velocityDirty = true;

            Vec3d c = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
            double spin = age * 0.25;
            for (int i = 0; i < 12; i++) {
                double a = spin + i * (Math.PI * 2 / 12);
                sw.spawnParticles(new DustParticleEffect(i % 2 == 0 ? ICE_BLUE : CLOUD_WHT, 1.15f),
                    c.x + Math.cos(a) * 1.25, c.y - 0.35, c.z + Math.sin(a) * 1.25, 1, 0, 0, 0, 0);
                double a2 = -spin * 1.3 + i * (Math.PI * 2 / 12);
                sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.0f),
                    c.x + Math.cos(a2) * 0.95, c.y + 0.45, c.z + Math.sin(a2) * 0.95, 1, 0, 0, 0, 0);
            }
            if (age % 2 == 0) {
                sw.spawnParticles(ParticleTypes.END_ROD, c.x, c.y - 0.5, c.z, 2, 0.3, 0.6, 0.3, 0.03);
            }
        });

        AbilityManager.delay(sw, t0 + holdTicks, () -> {
            if (!target.isAlive()) return;
            target.removeStatusEffect(StatusEffects.LEVITATION);
            Vec3d hit = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
            Vec3d sky = hit.add(0, 8.5, 0);
            drawStarBeam(sw, sky, hit, STAR_GOLD);
            ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 2.05f, null);
            target.setVelocity(0.0, -1.15, 0.0);
            target.velocityDirty = true;
            sw.spawnParticles(ParticleTypes.FIREWORK, hit.x, hit.y, hit.z, 18, 0.5, 0.5, 0.5, 0.1);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z, SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.0f, 1.35f);
        });
        elara.addStarSigil(1);
    }

    /**
     * Form 1 Skill 3 (星潮聚引 · Starlight Vortex Pull):
     * Shared Pull/Group concept (Form 1 elegant mage support!): projects a 2.2s luminous Ice-Blue &amp; Gold
     * Convergence Beacon that continuously pulls surrounding hostiles within 8.5 blocks into a tight cluster!
     */
    public static void castStarlightVortexPull(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        elara.playAnim(ElaraEntity.ANIM_F1_VORTEX, 22);
        final Vec3d center = target.getEntityPos().add(0, 0.85, 0);
        ArcaneGrimoireEntity.commandPrimary(elara, center.add(0.0, 2.05, 0.0), target, 46, 1.0f);
        final long t0 = sw.getTime();
        final int dur = 44; // 2.2 seconds continuous grouping!
        final double radius = 8.5;

        ElaraCombatEngine.playSfx(sw, center.x, center.y, center.z, SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 0.9f, 1.6f);

        AbilityManager.schedule(sw, t0 + dur - 1L, () -> {
            long age = sw.getTime() - t0;
            double spin = age * 0.30;
            // Spiral converging ice-blue & gold rings
            for (int arm = 0; arm < 3; arm++) {
                double baseA = spin + arm * (Math.PI * 2.0 / 3.0);
                for (int step = 1; step <= 4; step++) {
                    double frac = step / 4.0;
                    double r = 0.4 + frac * 3.4;
                    double a = baseA + frac * 1.4;
                    sw.spawnParticles(new DustParticleEffect(step % 2 == 0 ? STAR_GOLD : ICE_BLUE, 1.15f),
                        center.x + Math.cos(a) * r, center.y + (1.0 - frac) * 0.35, center.z + Math.sin(a) * r, 1, 0, 0, 0, 0);
                }
            }
            if (age % 2 == 0) {
                pullHostilesToward(sw, elara, center, radius, 0.28);
            }
            if (age % 10 == 0 && age > 0) {
                damageNearbyHostiles(sw, elara, center, 3.6, 0.45f, null);
                sw.spawnParticles(ParticleTypes.END_ROD, center.x, center.y, center.z, 6, 0.45, 0.35, 0.45, 0.04);
                ElaraCombatEngine.playSfx(sw, center.x, center.y, center.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.8f, 1.5f);
            }
        });

        AbilityManager.delay(sw, t0 + dur, () -> {
            damageNearbyHostiles(sw, elara, center, 4.2, 1.55f, null);
            sw.spawnParticles(ParticleTypes.FIREWORK, center.x, center.y, center.z, 22, 0.9, 0.6, 0.9, 0.11);
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.6f), center.x, center.y, center.z, 22, 1.1, 0.5, 1.1, 0.05);
            ElaraCombatEngine.playSfx(sw, center.x, center.y, center.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 1.05f, 1.5f);
        });
        elara.addStarSigil(1);
    }

    /**
     * Form 1 Skill 4 (折光星镜 · Prism Mirror Stasis — Phoebe-inspired):
     * Manifests an octagonal rotating 3D Prismatic Mirror Ring around the target, locking nearby hostiles
     * in 1.6s Temporal Stasis while refracting 4 consecutive Ice-Blue &amp; Star-Gold beams through the prism facets!
     */
    public static void castPrismMirrorStasis(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        if (target == null || !target.isAlive()) return;
        elara.playAnim(ElaraEntity.ANIM_F1_PRISM_MIRROR, 26);
        Vec3d src = grimoireOrigin(elara);
        Vec3d anchor = target.getEntityPos();
        ArcaneGrimoireEntity.commandPrimary(elara, anchor.add(0.0, 2.8, 0.0), target, 34, 1.0f);

        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_PRISM_MIRROR,
            src.x, src.y, src.z,
            anchor.x, anchor.y, anchor.z,
            1.15f, elara.getYaw(), ICE_BLUE, STAR_GOLD, VfxEventPayload.FLAG_SHAKE_LIGHT));
        ElaraCombatEngine.playSfx(sw, anchor.x, anchor.y, anchor.z, SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 1.05f, 1.75f);

        // Impose 1.6s Temporal Prism Stasis on hostiles inside the Mirror Ring
        List<Entity> trapped = sw.getOtherEntities(elara, Box.of(anchor.add(0, 1.0, 0), 7.4, 4.5, 7.4),
            e -> e instanceof HostileEntity && e.isAlive());
        for (Entity e : trapped) {
            if (e instanceof LivingEntity le) {
                le.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 36, 4, false, false));
                le.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 60, 0, false, false));
                le.setVelocity(0.0, Math.min(0.0, le.getVelocity().y * 0.1), 0.0);
                le.velocityDirty = true;
            }
        }

        long t0 = sw.getTime();
        // 3 staggered refracted prism hits culminating in a bright crystalline burst
        for (int b = 0; b < 3; b++) {
            final int beat = b;
            AbilityManager.delay(sw, t0 + 5L + beat * 4L, () -> {
                if (!elara.isAlive()) return;
                Vec3d c = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.5, 0) : anchor.add(0, 0.8, 0);
                if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, beat == 2 ? 1.35f : 0.72f, null);
                damageNearbyHostiles(sw, elara, c, 3.6, beat == 2 ? 1.05f : 0.52f, target);
                sw.spawnParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 8, 0.45, 0.35, 0.45, 0.05);
                ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z,
                    beat == 2 ? SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK : SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME,
                    SoundCategory.PLAYERS, 0.95f, 1.45f + beat * 0.18f);
            });
        }
        elara.addStarSigil(1);
    }

    /**
     * Form 1 Skill 5 (星蝶徊光 · Starlight Butterflies — Shorekeeper-inspired):
     * Graceful double-hand conductor sweep releasing a flock of real 3D flapping Starlight Butterflies along
     * curved Bezier ribbons that weave into hostiles (AoE damage) while restoring health to Elara &amp; her owner!
     */
    public static void castStarlightButterflies(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        if (target == null || !target.isAlive()) return;
        elara.playAnim(ElaraEntity.ANIM_F1_BUTTERFLY_WALTZ, 24);
        Vec3d src = elara.getEntityPos().add(0, 1.15, 0);
        Vec3d dst = target.getEntityPos().add(0, target.getHeight() * 0.45, 0);
        ArcaneGrimoireEntity.commandPrimary(elara, forwardFlank(elara, 1.4, 0.0, 0.35), target, 28, 1.0f);

        VfxEventPayload.broadcast(sw, new VfxEventPayload(
            elara.getId(), VfxEventPayload.VFX_STAR_BUTTERFLIES,
            src.x, src.y, src.z,
            dst.x, dst.y, dst.z,
            1.15f, elara.getYaw(), ICE_BLUE, STAR_GOLD, 0));
        ElaraCombatEngine.playSfx(sw, src.x, src.y, src.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.65f);

        // Gentle Shorekeeper healing resonance for Elara and nearby owner
        elara.heal(3.0f);
        PlayerEntity owner = elara.getOwner();
        if (owner != null && owner.isAlive() && owner.squaredDistanceTo(elara) <= 256.0) {
            owner.heal(3.0f);
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 60, 0, false, false, true));
        }

        long t0 = sw.getTime();
        AbilityManager.delay(sw, t0 + 11L, () -> {
            if (!elara.isAlive()) return;
            Vec3d c = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.5, 0) : dst;
            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, 1.65f, null);
            damageNearbyHostiles(sw, elara, c, 4.2, 1.25f, target);
            sw.spawnParticles(ParticleTypes.FIREWORK, c.x, c.y, c.z, 16, 0.65, 0.5, 0.65, 0.08);
            ElaraCombatEngine.playSfx(sw, c.x, c.y, c.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 0.95f, 1.55f);
        });
        elara.addStarSigil(1);
    }

    /**
     * Form 1 Full-Forte Finisher (满回路·星枢裁决 · Dawnstar Forte Beam):
     * Consumes held 星辉印记 (&ge;2) in an elegant conductor release firing a blazing 3D Volumetric Prismatic
     * Beam straight through the battlefield with Hitstop &amp; impact pulse!
     */
    public static void castDawnstarForteBeam(ServerWorld sw, ElaraEntity elara, LivingEntity target) {
        if (target == null || !target.isAlive()) return;
        int sigils = Math.max(1, elara.consumeAllStarSigils());
        elara.playAnim(ElaraEntity.ANIM_F1_HEAVY_FORTE, 26);
        Vec3d src = grimoireOrigin(elara);
        Vec3d dst = target.getEntityPos().add(0, target.getHeight() * 0.5, 0);
        ArcaneGrimoireEntity.commandPrimary(elara, forwardFlank(elara, 1.5, 0.0, 0.5), target, 30, 1.0f);

        ElaraCombatEngine.playSfx(sw, src.x, src.y, src.z, SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.05f, 1.65f);
        long t0 = sw.getTime();
        AbilityManager.delay(sw, t0 + 6L, () -> {
            if (!elara.isAlive()) return;
            Vec3d from = grimoireOrigin(elara);
            Vec3d hit = target.isAlive() ? target.getEntityPos().add(0, target.getHeight() * 0.5, 0) : dst;
            float mult = 1.85f + sigils * 0.42f;
            VfxEventPayload.broadcast(sw, new VfxEventPayload(
                elara.getId(), VfxEventPayload.VFX_VOLUMETRIC_BEAM,
                from.x, from.y, from.z,
                hit.x, hit.y, hit.z,
                1.25f + sigils * 0.14f, elara.getYaw(), ICE_BLUE, STAR_GOLD,
                VfxEventPayload.FLAG_HITSTOP | VfxEventPayload.FLAG_SHAKE_LIGHT | VfxEventPayload.FLAG_FOV_PUNCH));
            drawStarBeam(sw, from, hit, STAR_GOLD);
            if (target.isAlive()) ElaraCombatEngine.dealAbilityDamage(sw, elara, target, mult, null);
            damageNearbyHostiles(sw, elara, hit, 4.4, mult * 0.72f, target);
            sw.spawnParticles(ParticleTypes.FIREWORK, hit.x, hit.y, hit.z, 22, 0.75, 0.55, 0.75, 0.11);
            ElaraCombatEngine.playSfx(sw, hit.x, hit.y, hit.z, SoundEvents.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, SoundCategory.PLAYERS, 1.05f, 1.35f);
        });
    }

    // ---- Shared Starlight Helpers ----

    /** Smoothly pulls all living hostiles within {@code radius} toward {@code center} (never affects players/allies!). */
    static void pullHostilesToward(ServerWorld sw, ElaraEntity elara, Vec3d center, double radius, double strength) {
        List<Entity> mobs = sw.getOtherEntities(elara, Box.of(center, radius * 2, radius * 1.4, radius * 2),
            e -> e instanceof HostileEntity && e.isAlive());
        double r2 = radius * radius;
        for (Entity e : mobs) {
            Vec3d pos = e.getEntityPos().add(0, e.getHeight() * 0.4, 0);
            Vec3d diff = center.subtract(pos);
            double d2 = diff.lengthSquared();
            if (d2 > r2 || d2 < 0.36) continue;
            Vec3d pull = diff.normalize().multiply(strength);
            Vec3d cur = e.getVelocity();
            e.setVelocity(cur.x * 0.45 + pull.x, Math.min(0.24, cur.y * 0.5 + pull.y * 0.45 + 0.04), cur.z * 0.45 + pull.z);
            e.velocityDirty = true;
            if (e instanceof LivingEntity le) {
                le.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 25, 1, false, false));
            }
        }
    }

    static void fireBolt(ServerWorld sw, ElaraEntity elara, LivingEntity target, float dmg,
                         boolean slow, boolean astralGold, float speed, float divergence) {
        StarBoltEntity bolt = new StarBoltEntity(sw, elara);
        bolt.configure(dmg, slow, astralGold);
        double homing = ConfigManager.get().behavior.starBoltHoming;
        if (astralGold && homing > 0.0) bolt.setHoming(target, homing);
        Vec3d origin = elara.isFormTwo()
            ? new Vec3d(elara.getX(), elara.getEyeY() - 0.15, elara.getZ())
            : grimoireOrigin(elara);
        double sx = origin.x, sy = origin.y, sz = origin.z;
        bolt.setPosition(sx, sy, sz);
        double tx = target.getX() - sx;
        double ty = (target.getY() + target.getHeight() * 0.5) - sy;
        double tz = target.getZ() - sz;
        bolt.setVelocity(tx, ty, tz, speed, divergence);
        sw.spawnEntity(bolt);
    }

    public static void drawStarBeam(ServerWorld sw, Vec3d from, Vec3d to, int color) {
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

    /** Draws a luminous mini magic sigil ring right in front of the Floating Grimoire's open pages when casting! */
    private static void spawnGrimoireSigilRing(ServerWorld sw, ElaraEntity elara, double scale) {
        Vec3d bookPos = grimoireOrigin(elara);
        Vec3d fwd = elara.getRotationVector().normalize();
        Vec3d right = new Vec3d(-fwd.z, 0, fwd.x);
        if (right.lengthSquared() < 1e-4) right = new Vec3d(1, 0, 0);
        right = right.normalize();
        Vec3d up = right.crossProduct(fwd).normalize();
        Vec3d center = bookPos.add(fwd.multiply(0.32));
        double r = 0.42 * scale;
        for (int i = 0; i < 10; i++) {
            double a = i * (Math.PI * 2.0 / 10.0);
            Vec3d p = center.add(right.multiply(Math.cos(a) * r)).add(up.multiply(Math.sin(a) * r));
            sw.spawnParticles(new DustParticleEffect(i % 2 == 0 ? ICE_BLUE : STAR_GOLD, 0.95f), p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
        sw.spawnParticles(ParticleTypes.ENCHANT, bookPos.x, bookPos.y + 0.1, bookPos.z, 6, 0.25, 0.2, 0.25, 0.3);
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
