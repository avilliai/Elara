package xyz.apollodorus.elara.modpack;

import com.mojang.authlib.GameProfile;
import net.minecraft.block.BlockState;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.platform.ElaraPlatform;

import java.util.UUID;

/**
 * Multi-loader FakePlayer bridge (Fabric / NeoForge / Forge) allowing {@link ElaraEntity} to natively
 * operate player-only modded blocks (Create {@code create:hand_crank}, valves, Farmers Delight skillets, Waystones)
 * AND fire/use modded guns, wands, bows, and gadgets!
 */
public final class FakePlayerBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/fakeplayer");
    private static final UUID FALLBACK_UUID = UUID.fromString("7e4a9c12-51b0-4d38-9a21-e1a7a0000001");

    private FakePlayerBridge() {}

    public static ServerPlayerEntity acquire(ServerWorld world, ElaraEntity elara) {
        PlayerEntity owner = elara.getOwner();
        UUID profileUuid = owner != null ? owner.getUuid() : (elara.getOwnerUuid() != null ? elara.getOwnerUuid() : FALLBACK_UUID);
        String tag = owner != null ? "[Elara-" + owner.getName().getString() + "]" : "[Elara]";
        if (tag.length() > 16) tag = tag.substring(0, 16);
        ServerPlayerEntity fp = ElaraPlatform.acquireFakePlayer(world, new GameProfile(profileUuid, tag));
        if (fp == null) return null;

        fp.setPos(elara.getX(), elara.getY(), elara.getZ());
        fp.setYaw(elara.getYaw());
        fp.setPitch(elara.getPitch());
        fp.setHeadYaw(elara.getHeadYaw());
        fp.setBodyYaw(elara.bodyYaw);
        fp.setOnGround(elara.isOnGround());
        return fp;
    }

    /** Right-clicks a block in the world as a real ServerPlayerEntity (works with Create Hand Crank, levers, modded machines!). */
    public static boolean interactBlock(ServerWorld world, ElaraEntity elara, BlockPos pos, Direction face, boolean sneak) {
        try {
            ServerPlayerEntity fp = acquire(world, elara);
            if (fp == null) return false;
            Vec3d center = Vec3d.ofCenter(pos);
            aimAt(fp, elara.getEyePos(), center);
            fp.setSneaking(sneak);

            syncToFakeInventory(elara, fp);
            try {
                ItemStack held = fp.getMainHandStack();
                BlockHitResult hit = new BlockHitResult(center, face == null ? Direction.UP : face, pos, false);
                ActionResult res = fp.interactionManager.interactBlock(fp, world, held, Hand.MAIN_HAND, hit);
                elara.swingHand(Hand.MAIN_HAND);
                return res.isAccepted() || res == ActionResult.SUCCESS || res == ActionResult.CONSUME;
            } finally {
                fp.setSneaking(false);
                syncBackFromFakeInventory(elara, fp);
            }
        } catch (Throwable t) {
            LOGGER.debug("[elara/fakeplayer] interactBlock {} error: {}", pos, t.toString());
            return false;
        }
    }

    /** Punches / left-clicks a block (e.g. note block, dragon egg, Create punchable). */
    public static boolean attackBlock(ServerWorld world, ElaraEntity elara, BlockPos pos, Direction face) {
        try {
            ServerPlayerEntity fp = acquire(world, elara);
            if (fp == null) return false;
            BlockState st = world.getBlockState(pos);
            st.onBlockBreakStart(world, pos, fp);
            elara.swingHand(Hand.MAIN_HAND);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Aims at {@code target} (or forward if null) and uses Elara's held modded gun / wand / gadget with full ammo inventory sync! */
    public static boolean useHeldItem(ServerWorld world, ElaraEntity elara, LivingEntity target, boolean sneak, boolean releaseAfterUse) {
        try {
            ServerPlayerEntity fp = acquire(world, elara);
            if (fp == null) return false;
            if (target != null) {
                Vec3d aim = target.getEntityPos().add(0, target.getHeight() * 0.65, 0);
                aimAt(fp, elara.getEyePos(), aim);
                elara.getLookControl().lookAt(aim);
            }
            fp.setSneaking(sneak);
            syncToFakeInventory(elara, fp);
            try {
                ItemStack held = fp.getMainHandStack();
                if (held.isEmpty()) return false;
                ActionResult res = fp.interactionManager.interactItem(fp, world, held, Hand.MAIN_HAND);
                if (releaseAfterUse && fp.isUsingItem()) {
                    held.usageTick(world, fp, held.getMaxUseTime(fp) - 10);
                    fp.stopUsingItem();
                }
                elara.swingHand(Hand.MAIN_HAND);
                return res.isAccepted() || res == ActionResult.SUCCESS || res == ActionResult.CONSUME;
            } finally {
                fp.setSneaking(false);
                syncBackFromFakeInventory(elara, fp);
            }
        } catch (Throwable t) {
            LOGGER.debug("[elara/fakeplayer] useHeldItem error: {}", t.toString());
            return false;
        }
    }

    private static void aimAt(ServerPlayerEntity fp, Vec3d fromEyes, Vec3d target) {
        double dx = target.x - fromEyes.x;
        double dy = target.y - fromEyes.y;
        double dz = target.z - fromEyes.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (MathHelper.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        float pitch = (float) (-(MathHelper.atan2(dy, horiz) * (180.0 / Math.PI)));
        fp.setYaw(yaw);
        fp.setHeadYaw(yaw);
        fp.setBodyYaw(yaw);
        fp.setPitch(pitch);
    }

    private static void syncToFakeInventory(ElaraEntity elara, ServerPlayerEntity fp) {
        PlayerInventory pinv = fp.getInventory();
        pinv.clear();
        fp.equipStack(EquipmentSlot.MAINHAND, elara.getEquippedStack(EquipmentSlot.MAINHAND).copy());
        fp.equipStack(EquipmentSlot.OFFHAND, elara.getEquippedStack(EquipmentSlot.OFFHAND).copy());
        SimpleInventory einv = elara.getInventory();
        int limit = Math.min(einv.size(), 27);
        for (int i = 0; i < limit; i++) {
            pinv.setStack(i + 9, einv.getStack(i).copy());
        }
    }

    private static void syncBackFromFakeInventory(ElaraEntity elara, ServerPlayerEntity fp) {
        PlayerInventory pinv = fp.getInventory();
        elara.equipStack(EquipmentSlot.MAINHAND, fp.getMainHandStack().copy());
        elara.equipStack(EquipmentSlot.OFFHAND, fp.getOffHandStack().copy());

        SimpleInventory einv = elara.getInventory();
        int limit = Math.min(einv.size(), 27);
        for (int i = 0; i < limit; i++) {
            einv.setStack(i, pinv.getStack(i + 9).copy());
        }
        // Any extra items placed into hotbar slots 1..8 (slot 0 is mainhand!) go into Elara's backpack
        for (int i = 1; i < 9; i++) {
            ItemStack extra = pinv.getStack(i);
            if (!extra.isEmpty()) {
                elara.addToInventory(extra.copy());
            }
        }
        pinv.clear();
    }
}
