package xyz.apollodorus.elara.entity.projectile;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.projectile.thrown.ThrownItemEntity;
import net.minecraft.item.Item;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.item.ModItems;

/**
 * Elara's starlight projectile (星辉光矢 / Astral Dagger): leaves an ice-blue & gold starlight trail,
 * optionally homes onto aerial/mobile targets in Form 2, and bursts into celestial sparkles on hit.
 */
public class StarBoltEntity extends ThrownItemEntity {
    private static final int ICE_BLUE = 0x7EC8FF;
    private static final int STAR_GOLD = 0xFFE28A;

    private float damage = 5.0f;
    private boolean applySlow = false;
    private boolean astralGold = false;
    private LivingEntity homingTarget;
    private double homingTurn = 0.0;

    public StarBoltEntity(EntityType<? extends StarBoltEntity> type, World world) {
        super(type, world);
    }

    public StarBoltEntity(World world, LivingEntity owner) {
        super(ElaraEntities.STAR_BOLT, owner, world, ModItems.STAR_BEACON.getDefaultStack());
    }

    public void configure(float damage, boolean applySlow, boolean astralGold) {
        this.damage = damage;
        this.applySlow = applySlow;
        this.astralGold = astralGold;
        this.setNoGravity(true);
    }

    public void setHoming(LivingEntity target, double turnRate) {
        this.homingTarget = target;
        this.homingTurn = turnRate;
    }

    @Override
    protected Item getDefaultItem() {
        return ModItems.STAR_BEACON;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(getEntityWorld() instanceof ServerWorld sw)) return;
        if (this.age > 70) { discard(); return; }

        if (homingTarget != null && homingTarget.isAlive() && homingTurn > 0.0) {
            Vec3d desired = homingTarget.getEntityPos().add(0, homingTarget.getHeight() * 0.5, 0)
                .subtract(getEntityPos());
            if (desired.lengthSquared() > 1.0e-4) {
                double speed = Math.max(0.75, getVelocity().length());
                Vec3d curDir = getVelocity().lengthSquared() > 1.0e-4 ? getVelocity().normalize() : desired.normalize();
                Vec3d nextDir = curDir.lerp(desired.normalize(), homingTurn).normalize();
                setVelocity(nextDir.multiply(speed));
            }
        }

        int primary = astralGold ? STAR_GOLD : ICE_BLUE;
        int secondary = astralGold ? ICE_BLUE : STAR_GOLD;
        sw.spawnParticles(new DustParticleEffect(primary, astralGold ? 1.15f : 0.95f),
            getX(), getY(), getZ(), 1, 0.02, 0.02, 0.02, 0.0);
        if (this.age % 2 == 0) {
            sw.spawnParticles(new DustParticleEffect(secondary, 0.75f),
                getX(), getY(), getZ(), 1, 0.04, 0.04, 0.04, 0.0);
            sw.spawnParticles(ParticleTypes.END_ROD, getX(), getY(), getZ(), 1, 0.01, 0.01, 0.01, 0.0);
        }
    }

    @Override
    protected void onEntityHit(EntityHitResult hit) {
        super.onEntityHit(hit);
        if (!(getEntityWorld() instanceof ServerWorld sw)) return;
        Entity e = hit.getEntity();
        Entity shooter = getOwner();
        if (e == shooter) return;
        if (shooter instanceof ElaraEntity elara && (elara.isOwner(e instanceof net.minecraft.entity.player.PlayerEntity p ? p : null))) return;
        if (e instanceof LivingEntity living && (e instanceof HostileEntity || (shooter instanceof ElaraEntity elara2 && living == elara2.getTarget()))) {
            if (shooter instanceof ElaraEntity elaraShooter) {
                float base = Math.max(1.0f, (float) xyz.apollodorus.elara.config.ConfigManager.get().behavior.rangedDamage);
                xyz.apollodorus.elara.combat.ElaraCombatEngine.dealAbilityDamage(sw, elaraShooter, living, damage / base, this);
            } else {
                living.damage(sw, sw.getDamageSources().indirectMagic(this, shooter), damage);
            }
            if (applySlow) {
                living.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 50, 1));
            }
            sw.spawnParticles(new DustParticleEffect(STAR_GOLD, 1.3f), getX(), getY(), getZ(), 8, 0.25, 0.25, 0.25, 0.04);
            sw.spawnParticles(new DustParticleEffect(ICE_BLUE, 1.2f), getX(), getY(), getZ(), 8, 0.25, 0.25, 0.25, 0.04);
            sw.spawnParticles(ParticleTypes.END_ROD, getX(), getY(), getZ(), 5, 0.15, 0.15, 0.15, 0.06);
            sw.playSound(null, getX(), getY(), getZ(), SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 0.7f, 1.6f);
        }
        discard();
    }

    @Override
    protected void onCollision(HitResult hitResult) {
        super.onCollision(hitResult);
        if (!getEntityWorld().isClient() && hitResult.getType() != HitResult.Type.ENTITY) {
            if (getEntityWorld() instanceof ServerWorld sw) {
                sw.spawnParticles(new DustParticleEffect(ICE_BLUE, 1.0f), getX(), getY(), getZ(), 6, 0.15, 0.15, 0.15, 0.02);
            }
            discard();
        }
    }
}
