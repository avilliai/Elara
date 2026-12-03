package xyz.apollodorus.elara.entity.projectile;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.projectile.thrown.ThrownItemEntity;
import net.minecraft.item.Item;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.util.CompanionFinder;

/** Thrown 「星标」 crystal: marks the landing spot and asks Elara to lead the way there. */
public class StarBeaconEntity extends ThrownItemEntity {
    public StarBeaconEntity(EntityType<? extends StarBeaconEntity> type, World world) {
        super(type, world);
    }

    public StarBeaconEntity(World world, LivingEntity owner) {
        super(ElaraEntities.STAR_BEACON, owner, world, ModItems.STAR_BEACON.getDefaultStack());
    }

    @Override
    protected Item getDefaultItem() {
        return ModItems.STAR_BEACON;
    }

    @Override
    protected void onCollision(HitResult hitResult) {
        super.onCollision(hitResult);
        if (!(getEntityWorld() instanceof ServerWorld sw)) return;
        BlockPos pos = BlockPos.ofFloored(hitResult.getPos());
        sw.spawnParticles(new DustParticleEffect(0x88D0FF, 1.2f), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 18, 0.35, 0.4, 0.35, 0.02);
        sw.spawnParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, 10, 0.25, 0.5, 0.25, 0.04);
        sw.playSound(null, pos, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.9f, 1.5f);
        if (getOwner() instanceof ServerPlayerEntity sp) {
            ElaraEntity elara = CompanionFinder.nearest(sp, 64.0);
            if (elara != null && elara.isOwner(sp)) {
                elara.setGuideTarget(pos);
                sp.sendMessage(Text.literal("星标落点已锁定，跟我走吧~"), true);
            }
        }
        discard();
    }
}
