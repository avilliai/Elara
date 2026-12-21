package xyz.apollodorus.elara.entity.work;

import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import xyz.apollodorus.elara.combat.AbilityManager;
import xyz.apollodorus.elara.combat.ElaraCombatEngine;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.CompanionImmersionManager;
import xyz.apollodorus.elara.entity.ElaraEntity;

/**
 * 3D Vertical-Aware Terrain Assist (Overworld Caves &amp; Nether Cliffs):
 * <ul>
 *   <li><b>Target BELOW ({@code dy <= -3})</b>: NEVER builds a useless horizontal skybridge over the player's head!
 *       Walks/steps off the ledge and relies on {@link ElaraEntity}'s universal mid-air Fall-Clutch reflex
 *       (auto-placing a stepping block every ~2.5 blocks fallen) to descend 5–80 block cliffs safely with zero fall damage!</li>
 *   <li><b>Target ABOVE ({@code dy >= 2})</b>: Pillars straight UP vertically under her own feet (clearing ceiling
 *       headroom when not near home) until matching the target's Y-level, then walks/bridges across!</li>
 *   <li><b>Same Level ({@code |dy| <= 2})</b>: Chips walls or lays a horizontal bridge across gaps/lava.</li>
 * </ul>
 */
public final class PathAssist {
    private static final long TRANSIENT_LIFETIME = 1600L;

    private BlockPos breaking;
    private float progress;
    private int blocksUsed;
    private int placeCooldown;

    public void reset() {
        breaking = null;
        progress = 0f;
        blocksUsed = 0;
        placeCooldown = 0;
    }

    public boolean tick(ServerWorld world, ElaraEntity elara, ElaraConfig.Behavior b) {
        if (!b.allowOwnerPathAssist) return false;
        PlayerEntity owner = elara.getOwner();
        if (owner == null) return false;
        return tickToward(world, elara, b, owner.getBlockPos());
    }

    public boolean tickToward(ServerWorld world, ElaraEntity elara, ElaraConfig.Behavior b, BlockPos target) {
        if (blocksUsed >= b.pathAssistBlocksMax) return false;
        if (elara.isFormTwo()) return false;
        // NEVER place stepping/pillar/bridge blocks while swimming or underwater!
        if (elara.isTouchingWater() || elara.isSubmergedInWater() || elara.isFreeSwimming()) return false;
        BlockPos foot = elara.getBlockPos();
        if (world.getFluidState(foot).isIn(FluidTags.WATER) || world.getFluidState(foot.down()).isIn(FluidTags.WATER)) {
            return false;
        }
        if (world.getFluidState(target).isIn(FluidTags.WATER)) return false;

        BlockPos home = elara.getHomePos();
        boolean nearHome = home != null
            && home.getSquaredDistance(foot) <= b.homeProtectRadius * b.homeProtectRadius;
        int dy = target.getY() - foot.getY();
        int hdx = target.getX() - foot.getX();
        int hdz = target.getZ() - foot.getZ();
        int horizSq = hdx * hdx + hdz * hdz;

        Direction dir = horizontalToward(foot, target);
        BlockPos stepFoot = foot.offset(dir);
        BlockPos stepHead = stepFoot.up();
        BlockPos stepGround = stepFoot.down();

        // =====================================================================
        // CASE A: TARGET IS WELL BELOW HER (dy <= -3) -> DESCEND, NEVER SKYBRIDGE!
        // =====================================================================
        if (dy <= -3) {
            // If standing on a transient clutch block she just placed mid-air and still above target, step off!
            if (!nearHome) {
                if (blocksStep(world, stepHead)) return chip(world, elara, stepHead);
                if (blocksStep(world, stepFoot)) return chip(world, elara, stepFoot);
            }
            // If the space ahead is open drop (air/replaceable) and doesn't drop into the void/uncovered lava: hop off!
            if (world.getBlockState(stepFoot).isReplaceable() && world.getBlockState(stepHead).isReplaceable()) {
                DropSafety safety = checkDropColumn(world, stepFoot);
                if (safety == DropSafety.SAFE_GROUND || safety == DropSafety.DEEP_AIR) {
                    elara.getNavigation().stop();
                    double vx = dir.getOffsetX() * 0.26;
                    double vz = dir.getOffsetZ() * 0.26;
                    elara.setVelocity(vx, Math.min(elara.getVelocity().y, -0.05), vz);
                    elara.velocityDirty = true;
                    return true;
                } else if (safety == DropSafety.LAVA_BELOW) {
                    // Lava lake directly below -> bridge horizontally past the lava until over solid ground!
                    if (!world.getBlockState(stepGround).isSolidBlock(world, stepGround)) {
                        if (placeCooldown > 0) { placeCooldown--; return true; }
                        return placeSteppingBlock(world, elara, stepGround);
                    }
                }
            }
            // If directly above target on solid ground (horizSq <= 2) and not near home, dig a safe side-step down
            if (!nearHome && horizSq <= 2 && blocksStep(world, stepGround)) {
                return chip(world, elara, stepGround);
            }
            return false;
        }

        // =====================================================================
        // CASE B: TARGET IS ABOVE HER (dy >= 2) -> VERTICAL PILLAR UNDER FEET!
        // =====================================================================
        if (dy >= 2 && horizSq <= 144) {
            // If she can't walk forward into a cliff wall (or is already close horizontally), pillar straight UP!
            boolean blockedAhead = blocksStep(world, stepFoot) || blocksStep(world, stepHead) || horizSq <= 9;
            if (blockedAhead) {
                if (!nearHome && blocksStep(world, foot.up(2))) {
                    return chip(world, elara, foot.up(2));
                }
                if (hasHeadroom(world, foot)) {
                    if (placeCooldown > 0) { placeCooldown--; return true; }
                    if (placeSteppingBlock(world, elara, foot)) {
                        elara.getNavigation().stop();
                        elara.setVelocity(0, 0, 0);
                        elara.requestTeleport(foot.getX() + 0.5, foot.getY() + 1.02, foot.getZ() + 0.5);
                        // Hand-in-Hand Dual Starlight Lift! When holding the player's hand, raise a matching
                        // Starlight pillar block right beneath the player so BOTH rise smoothly together hands-free!
                        if (CompanionImmersionManager.isHoldingHands(elara)
                                && elara.getOwner() instanceof ServerPlayerEntity owner
                                && owner.isAlive() && !owner.isSleeping() && !owner.hasVehicle()) {
                            liftHandHeldOwnerUp(world, elara, owner, foot, nearHome);
                        }
                        return true;
                    }
                }
            }
        }

        // =====================================================================
        // CASE C: ROUGHLY SAME LEVEL (or approaching cliff) -> CHIP WALL OR BRIDGE GAP
        // =====================================================================
        if (!nearHome) {
            if (blocksStep(world, stepHead)) return chip(world, elara, stepHead);
            if (blocksStep(world, stepFoot)) return chip(world, elara, stepFoot);
            if (dy >= 1) {
                if (blocksStep(world, foot.up(2))) return chip(world, elara, foot.up(2));
                if (blocksStep(world, stepHead.up())) return chip(world, elara, stepHead.up());
            }
        }

        if (!world.getBlockState(stepGround).isSolidBlock(world, stepGround)
                && world.getBlockState(stepFoot).isReplaceable()) {
            if (placeCooldown > 0) { placeCooldown--; return true; }
            boolean ok = placeSteppingBlock(world, elara, stepGround);
            // While holding hands, widen the bridge by 1 adjacent block so the hands-free player glides cleanly beside her!
            if (ok && CompanionImmersionManager.isHoldingHands(elara)) {
                BlockPos sideGround = stepGround.offset(dir.rotateYClockwise());
                if (!world.getBlockState(sideGround).isSolidBlock(world, sideGround)
                        && world.getFluidState(sideGround).isEmpty()
                        && world.getBlockState(sideGround.up()).isReplaceable()) {
                    AbilityManager.blocks().place(world, sideGround, world.getTime() + TRANSIENT_LIFETIME, null);
                }
            }
            return ok;
        }

        return false;
    }

    /**
     * Twin Starlight Pillar Lift while holding hands: places a matching transient Starlight Block right underneath
     * the player (or beside Elara's pillar if slightly trailing) and lifts the player smoothly up in unison with Elara!
     */
    private void liftHandHeldOwnerUp(ServerWorld world, ElaraEntity elara, ServerPlayerEntity owner,
                                     BlockPos elaraPillarFoot, boolean nearHome) {
        BlockPos ownerFoot = owner.getBlockPos();
        // If player is close & roughly on the same elevation, place a twin pillar right under their own feet!
        if (ownerFoot.getSquaredDistance(elaraPillarFoot) <= 10.0 && Math.abs(ownerFoot.getY() - elaraPillarFoot.getY()) <= 1) {
            if (!nearHome && blocksStep(world, ownerFoot.up(2))) {
                BlockState st = world.getBlockState(ownerFoot.up(2));
                if (!isProtected(st)) WorkUtil.breakBlock(world, elara, ownerFoot.up(2));
            }
            if (hasHeadroom(world, ownerFoot)) {
                if (!ownerFoot.equals(elaraPillarFoot)
                        && (world.getBlockState(ownerFoot).isAir() || world.getBlockState(ownerFoot).isReplaceable())
                        && !world.getFluidState(ownerFoot).isIn(FluidTags.WATER)) {
                    AbilityManager.blocks().place(world, ownerFoot, world.getTime() + TRANSIENT_LIFETIME, null);
                }
                double liftY = ownerFoot.getY() + 1.02;
                owner.requestTeleport(owner.getX(), liftY, owner.getZ());
                owner.fallDistance = 0.0f;
                spawnTwinLiftFx(world, owner.getX(), liftY, owner.getZ());
                return;
            }
        }
        // Fallback if player trailed slightly behind or had an overhead block: gently lift onto an adjacent twin block right beside Elara!
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos sideFoot = elaraPillarFoot.offset(d);
            if (!nearHome && blocksStep(world, sideFoot.up(2))) {
                BlockState st = world.getBlockState(sideFoot.up(2));
                if (!isProtected(st)) WorkUtil.breakBlock(world, elara, sideFoot.up(2));
            }
            if (hasHeadroom(world, sideFoot) && !world.getFluidState(sideFoot).isIn(FluidTags.WATER)) {
                if (world.getBlockState(sideFoot).isAir() || world.getBlockState(sideFoot).isReplaceable()) {
                    AbilityManager.blocks().place(world, sideFoot, world.getTime() + TRANSIENT_LIFETIME, null);
                }
                double lx = sideFoot.getX() + 0.5;
                double ly = sideFoot.getY() + 1.02;
                double lz = sideFoot.getZ() + 0.5;
                owner.requestTeleport(lx, ly, lz);
                owner.fallDistance = 0.0f;
                spawnTwinLiftFx(world, lx, ly, lz);
                return;
            }
        }
        // Last resort: share Elara's exact pillar top cleanly
        double lx = elaraPillarFoot.getX() + 0.5;
        double ly = elaraPillarFoot.getY() + 1.02;
        double lz = elaraPillarFoot.getZ() + 0.5;
        owner.requestTeleport(lx, ly, lz);
        owner.fallDistance = 0.0f;
        spawnTwinLiftFx(world, lx, ly, lz);
    }

    private static void spawnTwinLiftFx(ServerWorld world, double x, double y, double z) {
        world.spawnParticles(new DustParticleEffect(0x8CE2FF, 1.0f), x, y + 0.05, z, 6, 0.3, 0.05, 0.3, 0.02);
        world.spawnParticles(ParticleTypes.END_ROD, x, y + 0.1, z, 3, 0.25, 0.05, 0.25, 0.03);
        ElaraCombatEngine.playSfx(world, x, y, z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.45f, 1.65f);
    }

    private enum DropSafety { SAFE_GROUND, DEEP_AIR, LAVA_BELOW, VOID_BELOW }

    private static DropSafety checkDropColumn(ServerWorld world, BlockPos start) {
        int bottomY = world.getBottomY();
        for (int i = 1; i <= 64; i++) {
            BlockPos p = start.down(i);
            if (p.getY() <= bottomY) return DropSafety.VOID_BELOW;
            var fluid = world.getFluidState(p);
            if (fluid.isIn(FluidTags.LAVA)) return DropSafety.LAVA_BELOW;
            if (fluid.isIn(FluidTags.WATER)) return DropSafety.SAFE_GROUND;
            if (world.getBlockState(p).isSolidBlock(world, p)) return DropSafety.SAFE_GROUND;
        }
        return DropSafety.DEEP_AIR; // Mid-air Fall-Clutch in ElaraEntity will catch her every 2.5 blocks!
    }

    private boolean placeSteppingBlock(ServerWorld world, ElaraEntity elara, BlockPos pos) {
        if (elara.isTouchingWater() || elara.isSubmergedInWater()) return false;
        if (world.getFluidState(pos).isIn(FluidTags.WATER)) return false;
        AbilityManager.blocks().place(world, pos, world.getTime() + TRANSIENT_LIFETIME, null);
        elara.swingHand(Hand.MAIN_HAND);
        blocksUsed++;
        placeCooldown = 5;
        return true;
    }

    private static boolean hasHeadroom(ServerWorld world, BlockPos foot) {
        BlockState above = world.getBlockState(foot.up());
        BlockState above2 = world.getBlockState(foot.up(2));
        return (above.isAir() || above.isReplaceable()) && (above2.isAir() || above2.isReplaceable());
    }

    private boolean chip(ServerWorld world, ElaraEntity elara, BlockPos pos) {
        BlockState st = world.getBlockState(pos);
        if (isProtected(st)) return false;
        WorkUtil.equipBestForBlock(elara, st);
        float delta = WorkUtil.breakDelta(world, elara, pos);
        if (delta <= 0f) return false;
        if (!pos.equals(breaking)) { breaking = pos; progress = 0f; }
        progress += delta;
        elara.swingHand(Hand.MAIN_HAND);
        if (progress >= 1f) {
            WorkUtil.breakBlock(world, elara, pos);
            breaking = null;
            progress = 0f;
            blocksUsed++;
        }
        return true;
    }

    private static boolean blocksStep(ServerWorld world, BlockPos pos) {
        BlockState st = world.getBlockState(pos);
        if (st.isAir() || st.isReplaceable()) return false;
        return st.isSolidBlock(world, pos);
    }

    private static boolean isProtected(BlockState st) {
        return st.getBlock() instanceof BlockEntityProvider;
    }

    private static Direction horizontalToward(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX();
        int dz = to.getZ() - from.getZ();
        if (Math.abs(dx) >= Math.abs(dz)) return dx >= 0 ? Direction.EAST : Direction.WEST;
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }
}
