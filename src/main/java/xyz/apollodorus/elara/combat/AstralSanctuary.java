package xyz.apollodorus.elara.combat;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.List;

/**
 * 「星穹圣域」 (Astral Sanctuary) — Elara's original Form 2 celestial domain!
 * Draws a crisp rotating Golden-Sapphire 8-Point Astrolabe Compass on the ground, drifting
 * starlight canopy motes above, empowers Elara &amp; her owner with Speed/Regen/Attack bonus,
 * and calls periodic Starfall Lance strikes onto hostiles inside the sanctuary.
 * Zero terrain destruction; pure celestial starlight aesthetics.
 */
public final class AstralSanctuary {
    private static final Identifier ATK_ID = Identifier.of(ElaraMod.MOD_ID, "sanctuary_atk");
    private static final int PULSE_INTERVAL = 70;    // ~3.5s Starfall Lance cadence
    private static final int REFRESH_INTERVAL = 20;

    private static final int GOLD     = 0xFFE082;
    private static final int ICE_BLUE = 0x82D4FF;
    private static final int SAPPHIRE = 0x4E8BFF;

    private final ServerWorld world;
    private final ElaraEntity elara;
    private final Vec3d centerVec;
    private final int radius;
    private final long startTick;
    private final long endTick;

    private AstralSanctuary(ServerWorld world, ElaraEntity elara, BlockPos center, int radius, long start, long end) {
        this.world = world;
        this.elara = elara;
        this.centerVec = Vec3d.ofCenter(center);
        this.radius = radius;
        this.startTick = start;
        this.endTick = end;
    }

    public static AstralSanctuary create(ServerWorld world, ElaraEntity elara) {
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        long now = world.getTime();
        AstralSanctuary d = new AstralSanctuary(world, elara, elara.getBlockPos(), Math.max(4, b.domainRadius),
            now, now + Math.max(5, b.domainSeconds) * 20L);
        d.deploy(b);
        return d;
    }

    private void deploy(ElaraConfig.Behavior b) {
        elara.setFormTwo(true);
        elara.setNoGravity(true);
        elara.getNavigation().stop();
        elara.setVelocity(0.0, 0.13, 0.0);
        elara.velocityDirty = true;
        elara.playAnim(ElaraEntity.ANIM_ULT_AWAKEN, 26);
        ElaraCombatEngine.markFormTwoAscensionGrace(elara, startTick, 30L);
        addDamageBonus(elara, b.domainDamageBonus);
        // Free-look 2077 sapphire-gold cinema letterbox flash on Form 2 Awakening (ZERO camera lock!)
        if (elara.getOwner() instanceof net.minecraft.server.network.ServerPlayerEntity sp
                && sp.getEntityWorld() == world && sp.squaredDistanceTo(elara) <= 48.0 * 48.0) {
            xyz.apollodorus.elara.platform.ElaraPlatform.sendToPlayer(sp, new xyz.apollodorus.elara.net.CinematicPayload(
                elara.getId(), xyz.apollodorus.elara.net.CinematicPayload.SCENE_FORM2_AWAKEN, 38, 1.48f, -3.5f, 0.0f, true));
        }

        ElaraCombatEngine.playSfx(world, centerVec.x, centerVec.y, centerVec.z, SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.9f, 1.35f);
        ElaraCombatEngine.playSfx(world, centerVec.x, centerVec.y, centerVec.z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.1f, 1.2f);
        // Opening Starlight Crown Burst + smooth in-place ascending star ring!
        int burstPts = Math.min(64, Math.max(36, radius + 18));
        for (int i = 0; i < burstPts; i++) {
            double a = i * (Math.PI * 2 / burstPts);
            double px = centerVec.x + Math.cos(a) * (radius * 0.55);
            double pz = centerVec.z + Math.sin(a) * (radius * 0.55);
            world.spawnParticles(new DustParticleEffect(i % 2 == 0 ? GOLD : ICE_BLUE, 1.5f), px, centerVec.y + 0.5, pz, 1, 0, 0.15, 0, 0.02);
        }
        world.spawnParticles(ParticleTypes.FIREWORK, centerVec.x, centerVec.y + 1.5, centerVec.z, 24, 1.5, 1.0, 1.5, 0.1);

        AbilityManager.schedule(world, startTick + 18L, () -> {
            if (!elara.isAlive() || !elara.isFormTwo()) return;
            long age = world.getTime() - startTick;
            double spin = age * 0.35;
            double r = 0.85 + Math.sin(age * 0.18) * 0.2;
            for (int k = 0; k < 8; k++) {
                double a = spin + k * (Math.PI * 2 / 8);
                world.spawnParticles(new DustParticleEffect((k & 1) == 0 ? GOLD : ICE_BLUE, 1.15f),
                    elara.getX() + Math.cos(a) * r, elara.getY() + 0.15, elara.getZ() + Math.sin(a) * r, 1, 0, 0.04, 0, 0.01);
            }
            if (age % 2 == 0) {
                world.spawnParticles(ParticleTypes.END_ROD, elara.getX(), elara.getY() + 0.2, elara.getZ(), 2, 0.35, 0.1, 0.35, 0.04);
            }
        });
    }

    public boolean tick() {
        long now = world.getTime();
        if (now >= endTick || elara.isRemoved() || !elara.isAlive()) return true;

        long elapsed = now - startTick;
        drawAstrolabeVisuals(elapsed);
        if (elapsed % REFRESH_INTERVAL == 0) refreshBuffs();
        if (elapsed > 0 && elapsed % PULSE_INTERVAL == 0) starfallPulse();
        return false;
    }

    public void end() {
        AbilityManager.blocks().restoreOwned(this);
        removeDamageBonus(elara);
        PlayerEntity owner = elara.getOwner();
        if (owner != null) removeDamageBonus(owner);

        elara.setFormTwo(false);
        elara.setNoGravity(false);
        elara.fallDistance = 0.0;
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 100, 0, false, false, true));
        ElaraCombatEngine.playSfx(world, centerVec.x, centerVec.y, centerVec.z, SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 0.85f, 1.2f);
        world.spawnParticles(ParticleTypes.END_ROD, centerVec.x, centerVec.y + 1.2, centerVec.z, 30, radius * 0.35, 0.8, radius * 0.35, 0.05);

        if (!elara.isRemoved()) {
            xyz.apollodorus.elara.ai.MoodManager.tryEventProactive(elara,
                ElaraConfig.pickOne(ConfigManager.get().prompts.domainEnd));
        }
    }

    private void refreshBuffs() {
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        applyAllyBlessing(elara, b, b.domainHealthAmplifierSelf);
        PlayerEntity owner = elara.getOwner();
        if (owner != null) {
            boolean inside = owner.squaredDistanceTo(centerVec) <= (double) radius * radius;
            EntityAttributeInstance atk = owner.getAttributeInstance(EntityAttributes.ATTACK_DAMAGE);
            if (inside) {
                applyAllyBlessing(owner, b, b.domainHealthAmplifierOwner);
                if (atk != null && !atk.hasModifier(ATK_ID)) {
                    atk.addTemporaryModifier(new EntityAttributeModifier(ATK_ID, b.domainDamageBonus,
                        EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
                }
            } else if (atk != null) {
                atk.removeModifier(ATK_ID);
            }
        }
    }

    private static void applyAllyBlessing(LivingEntity e, ElaraConfig.Behavior b, int healthAmp) {
        e.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 40, b.domainSpeedAmplifier, false, false, true));
        e.addStatusEffect(new StatusEffectInstance(StatusEffects.JUMP_BOOST, 40, b.domainJumpAmplifier, false, false, true));
        e.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 40, b.domainResistanceAmplifier, false, false, true));
        e.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 40, 0, false, false, true));
        if (healthAmp >= 0) {
            e.addStatusEffect(new StatusEffectInstance(StatusEffects.HEALTH_BOOST, 40, healthAmp, false, false, true));
        }
    }

    private static void addDamageBonus(LivingEntity e, double bonus) {
        EntityAttributeInstance atk = e.getAttributeInstance(EntityAttributes.ATTACK_DAMAGE);
        if (atk != null && !atk.hasModifier(ATK_ID)) {
            atk.addTemporaryModifier(new EntityAttributeModifier(ATK_ID, bonus,
                EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private static void removeDamageBonus(LivingEntity e) {
        EntityAttributeInstance atk = e.getAttributeInstance(EntityAttributes.ATTACK_DAMAGE);
        if (atk != null) atk.removeModifier(ATK_ID);
    }

    /** Calls radiant Starfall Lances down onto up to 4 hostiles inside the Sanctuary. */
    private void starfallPulse() {
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        List<Entity> mobs = world.getOtherEntities(elara, Box.of(centerVec, radius * 2.0, radius * 1.5, radius * 2.0),
            e -> e instanceof HostileEntity && e.isAlive());
        int struck = 0;
        int maxStrikes = radius >= 24 ? 6 : 4;
        for (Entity e : mobs) {
            if (struck >= maxStrikes) break;
            LivingEntity living = (LivingEntity) e;
            Vec3d p = living.getEntityPos();
            StarlightAbilities.drawStarBeam(world, p.add(0, 8.0, 0), p.add(0, 0.3, 0), GOLD);
            float pulseMult = (float) (b.domainPulseDamage / Math.max(1.0, b.rangedDamage));
            ElaraCombatEngine.dealAbilityDamage(world, elara, living, pulseMult, null);
            living.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 60, 0, false, false));
            world.spawnParticles(ParticleTypes.END_ROD, p.x, p.y + 0.6, p.z, 8, 0.3, 0.3, 0.3, 0.06);
            struck++;
        }
        if (struck > 0) {
            ElaraCombatEngine.playSfx(world, centerVec.x, centerVec.y, centerVec.z, SoundEvents.ENTITY_FIREWORK_ROCKET_TWINKLE, SoundCategory.PLAYERS, 0.9f, 1.4f);
        }
    }

    /** Draws the translucent Golden-Sapphire 8-Point Astrolabe Compass & drifting sky starlight motes. */
    private void drawAstrolabeVisuals(long elapsed) {
        if (elapsed % 2 != 0) return;
        double outerSpin = elapsed * 0.02;
        double innerSpin = -elapsed * 0.035;
        DustParticleEffect goldDust = new DustParticleEffect(GOLD, 0.6f);
        DustParticleEffect iceDust  = new DustParticleEffect(ICE_BLUE, 0.55f);
        DustParticleEffect sapDust  = new DustParticleEffect(SAPPHIRE, 0.55f);

        // Outer compass perimeter (scales smoothly to doubled 30-block radius)
        int pts = Math.min(48, Math.max(24, (int) Math.round(radius * 1.5)));
        for (int i = 0; i < pts; i++) {
            double a = outerSpin + (Math.PI * 2 / pts) * i;
            double px = centerVec.x + Math.cos(a) * radius;
            double pz = centerVec.z + Math.sin(a) * radius;
            world.spawnParticles(i % 3 == 0 ? goldDust : iceDust, px, centerVec.y + 0.05, pz, 1, 0, 0, 0, 0);
        }

        // Inner rotating 8-point Astrolabe Star + mid ring
        if (elapsed % 4 == 0) {
            double rMid = radius * 0.55;
            for (int k = 0; k < 12; k++) {
                double a = innerSpin + k * (Math.PI * 2 / 12);
                double tipR = (k % 2 == 0) ? rMid : rMid * 0.68;
                double px = centerVec.x + Math.cos(a) * tipR;
                double pz = centerVec.z + Math.sin(a) * tipR;
                world.spawnParticles(k % 2 == 0 ? goldDust : sapDust, px, centerVec.y + 0.04, pz, 1, 0, 0, 0, 0);
            }
            // Gentle drifting golden starlight canopy overhead across the enlarged sanctuary
            for (int m = 0; m < 2; m++) {
                double ang = ((elapsed + m * 17) * 0.37) % (Math.PI * 2);
                double rr = (((elapsed + m * 43) * 19) % 100) / 100.0 * (radius * 0.90);
                world.spawnParticles(ParticleTypes.END_ROD,
                    centerVec.x + Math.cos(ang) * rr,
                    centerVec.y + 4.5 + Math.sin((elapsed + m * 9) * 0.1) * 1.4,
                    centerVec.z + Math.sin(ang) * rr,
                    1, 0.1, 0.1, 0.1, 0.01);
            }
        }
    }
}
