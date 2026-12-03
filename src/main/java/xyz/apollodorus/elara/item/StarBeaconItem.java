package xyz.apollodorus.elara.item;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.world.World;
import xyz.apollodorus.elara.entity.projectile.StarBeaconEntity;

/** 「星标」 (Star Beacon) — thrown to mark a destination for Elara to guide the way. */
public class StarBeaconItem extends Item {
    public StarBeaconItem(Settings settings) {
        super(settings);
    }

    @Override
    public ActionResult use(World world, PlayerEntity player, Hand hand) {
        ItemStack stack = player.getStackInHand(hand);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.NEUTRAL, 0.7f, 1.35f);
        if (!world.isClient()) {
            StarBeaconEntity proj = new StarBeaconEntity(world, player);
            proj.setItem(stack);
            proj.setVelocity(player, player.getPitch(), player.getYaw(), 0.0f, 1.5f, 1.0f);
            world.spawnEntity(proj);
        }
        player.getItemCooldownManager().set(stack, 15);
        return ActionResult.SUCCESS;
    }
}
