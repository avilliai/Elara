package xyz.apollodorus.elara.entity.goal;

import net.minecraft.block.BlockState;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.combat.AbilityManager;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.EnumSet;

/**
 * Form-2 emergency 「星晶护盾」 (Starlight Barrier): when low HP inside her Astral Sanctuary,
 * she briefly shields herself in translucent Starlight Crystals to recover safely (10min cooldown).
 */
public class StarShieldGoal extends Goal {
    private static final long DURATION = 100L;
    private static final long COOLDOWN = 12000L;
    private static final float HEALTH_THRESHOLD = 0.35f;

    private final ElaraEntity elara;
    private long lastTrigger = Long.MIN_VALUE / 2;
    private long endTime;
    private BlockPos center;

    public StarShieldGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK, Control.JUMP));
    }

    @Override
    public boolean canStart() {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return false;
        if (!elara.isFormTwo() || !AbilityManager.hasDomain(elara)) return false;
        if (elara.getHealth() / elara.getMaxHealth() > HEALTH_THRESHOLD) return false;
        if (sw.getTime() - lastTrigger < COOLDOWN) return false;
        return elara.getTarget() != null;
    }

    @Override
    public boolean shouldContinue() {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return false;
        if (!elara.isInStarShield()) return false;
        if (!elara.isFormTwo() || !AbilityManager.hasDomain(elara)) return false;
        return sw.getTime() < endTime;
    }

    @Override
    public void start() {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return;
        lastTrigger = sw.getTime();
        endTime = sw.getTime() + DURATION;
        elara.setTarget(null);
        elara.getNavigation().stop();
        elara.setInStarShield(true);
        elara.setVelocity(Vec3d.ZERO);
        center = elara.getBlockPos();
        buildBarrier(sw);
        sw.playSound(null, center, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, elara.getSoundCategory(), 1.0f, 1.2f);
        elara.heal(4.0f);
        elara.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, (int) DURATION, 2, false, true, true));
    }

    @Override
    public void tick() {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw) || center == null) return;
        double cx = center.getX() + 0.5, cz = center.getZ() + 0.5;
        Vec3d v = elara.getVelocity();
        elara.setVelocity((cx - elara.getX()) * 0.2, Math.min(0.0, v.y), (cz - elara.getZ()) * 0.2);
        if (sw.getTime() % 4 == 0) {
            double a = (sw.getTime() % 60) / 60.0 * Math.PI * 2;
            sw.spawnParticles(new DustParticleEffect(0xFFE082, 1.0f), cx + Math.cos(a) * 0.65, center.getY() + 1.0, cz + Math.sin(a) * 0.65, 1, 0, 0, 0, 0);
        }
    }

    @Override
    public void stop() {
        if (elara.getEntityWorld() instanceof ServerWorld sw) {
            sw.playSound(null, elara.getBlockPos(), SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, elara.getSoundCategory(), 0.8f, 1.4f);
            sw.spawnParticles(ParticleTypes.END_ROD, elara.getX(), elara.getY() + 1, elara.getZ(), 18, 0.4, 0.5, 0.4, 0.08);
        }
        AbilityManager.blocks().restoreOwned(this);
        elara.setInStarShield(false);
        center = null;
    }

    private void buildBarrier(ServerWorld sw) {
        long expiry = endTime + 20;
        placeIfAir(sw, center.down(), expiry);
        placeIfAir(sw, center.up(3), expiry);
        for (Direction d : Direction.Type.HORIZONTAL) {
            placeIfAir(sw, center.offset(d), expiry);
            placeIfAir(sw, center.up().offset(d), expiry);
            placeIfAir(sw, center.up(2).offset(d), expiry);
        }
    }

    private void placeIfAir(ServerWorld sw, BlockPos pos, long expiry) {
        BlockState st = sw.getBlockState(pos);
        if (st.isAir() || st.isReplaceable()) {
            AbilityManager.blocks().place(sw, pos, expiry, this);
        }
    }
}
