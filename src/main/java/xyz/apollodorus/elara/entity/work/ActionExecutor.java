package xyz.apollodorus.elara.entity.work;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.consume.UseAction;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.entity.ElaraEntity;

public final class ActionExecutor {
    private ActionExecutor() {}

    public static boolean useItem(ElaraEntity elara, Item item) {
        if (elara == null || item == null) return false;
        int slot = -1;
        for (int i = 0; i < elara.getInventory().size(); i++) {
            if (elara.getInventory().getStack(i).isOf(item)) {
                slot = i;
                break;
            }
        }
        if (slot < 0) return false;

        ItemStack st = elara.getInventory().getStack(slot);
        ServerWorld sw = (ServerWorld) elara.getEntityWorld();

        if (st.contains(DataComponentTypes.FOOD) || st.contains(DataComponentTypes.CONSUMABLE)
                || st.isOf(Items.POTION) || st.isOf(Items.SPLASH_POTION) || st.isOf(Items.MILK_BUCKET)) {
            if (elara.consumeInventorySlot(sw, slot)) {
                SpeechBus.speak(elara, "用上啦~ 状态舒服多了！");
                return true;
            }
        }

        if (st.isOf(Items.WATER_BUCKET)) {
            BlockPos bp = elara.getBlockPos();
            if (sw.getBlockState(bp).isAir()) {
                sw.setBlockState(bp, Blocks.WATER.getDefaultState(), 3);
                elara.getInventory().setStack(slot, new ItemStack(Items.BUCKET));
                SpeechBus.speak(elara, "倒水灭火/阻挡！");
                return true;
            }
        }

        return false;
    }

    public static boolean placeBlockAt(ElaraEntity elara, BlockPos pos, Item item) {
        if (elara == null || pos == null || item == null) return false;
        if (!(item instanceof BlockItem bi)) return false;
        ServerWorld sw = (ServerWorld) elara.getEntityWorld();

        if (!sw.getBlockState(pos).isAir() && !sw.getBlockState(pos).isLiquid()) {
            return false;
        }

        int slot = -1;
        for (int i = 0; i < elara.getInventory().size(); i++) {
            if (elara.getInventory().getStack(i).isOf(item)) {
                slot = i;
                break;
            }
        }
        if (slot < 0) return false;

        BlockState state = bi.getBlock().getDefaultState();
        sw.setBlockState(pos, state, 3);
        sw.playSound(null, pos, SoundEvents.BLOCK_STONE_PLACE, SoundCategory.BLOCKS, 1.0f, 0.8f);
        sw.spawnParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 6, 0.2, 0.2, 0.2, 0.02);
        elara.getInventory().removeStack(slot, 1);
        return true;
    }

    public static boolean scaffoldPillar(ElaraEntity elara, int height) {
        if (elara == null) return false;
        ServerWorld sw = (ServerWorld) elara.getEntityWorld();
        Item blockItem = null;
        for (int i = 0; i < elara.getInventory().size(); i++) {
            ItemStack st = elara.getInventory().getStack(i);
            if (!st.isEmpty() && st.getItem() instanceof BlockItem bi) {
                if (bi.getBlock().getDefaultState().isOpaque()) {
                    blockItem = st.getItem();
                    break;
                }
            }
        }
        if (blockItem == null) return false;

        BlockPos base = elara.getBlockPos();
        int built = 0;
        for (int i = 0; i < height; i++) {
            BlockPos target = base.up(i);
            if (placeBlockAt(elara, target, blockItem)) {
                built++;
            }
        }
        if (built > 0) {
            elara.requestTeleport(elara.getX(), base.getY() + built, elara.getZ());
            SpeechBus.speak(elara, "搭建好垫脚石了，视野真开阔！");
            return true;
        }
        return false;
    }

    /**
     * Rapidly builds a cozy, monster-proof emergency shelter!
     * Automatically converts wood logs in inventory into 4x matching Planks first so even a handful of logs yields
     * abundant building blocks, installs a proper 2-block Wooden Door when possible, and lights the interior with a Torch!
     */
    public static boolean buildSimpleShelter(ElaraEntity elara) {
        if (elara == null || !(elara.getEntityWorld() instanceof ServerWorld sw)) return false;

        // 1. Convert raw wood logs -> 4x matching planks so every log gives 4 building blocks!
        convertLogsToPlanksForShelter(elara, 12);

        // 2. Count total opaque solid building blocks available (preferring planks & stone)
        int totalBlocks = countShelterBlocks(elara);
        if (totalBlocks < 12) return false;

        // Upgrade to spacious 5x5 shelter if we have >= 48 blocks, else compact 3x3 emergency cube!
        int half = (totalBlocks >= 48) ? 2 : 1;
        BlockPos center = elara.getBlockPos();
        Direction facing = elara.getHorizontalFacing();
        int placed = 0;

        // Floor (fill any holes directly beneath shelter so mobs can't come from below)
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                BlockPos floorPos = center.add(dx, -1, dz);
                if (!sw.getBlockState(floorPos).isSolidBlock(sw, floorPos)) {
                    Item mat = pickNextShelterBlock(elara);
                    if (mat != null && placeBlockAt(elara, floorPos, mat)) placed++;
                }
            }
        }

        // Walls (3 blocks tall, leaving clean 2-block doorway facing forward!)
        BlockPos doorPos = center.offset(facing, half);
        for (int dy = 0; dy <= 2; dy++) {
            for (int dx = -half; dx <= half; dx++) {
                for (int dz = -half; dz <= half; dz++) {
                    boolean edge = (Math.abs(dx) == half || Math.abs(dz) == half);
                    if (!edge) continue;
                    BlockPos p = center.add(dx, dy, dz);
                    if (p.getX() == doorPos.getX() && p.getZ() == doorPos.getZ() && dy <= 1) continue;
                    Item mat = pickNextShelterBlock(elara);
                    if (mat != null && placeBlockAt(elara, p, mat)) placed++;
                }
            }
        }

        // Solid Roof
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                BlockPos p = center.add(dx, 3, dz);
                Item mat = pickNextShelterBlock(elara);
                if (mat != null && placeBlockAt(elara, p, mat)) placed++;
            }
        }

        // Auto-craft & install a proper 2-block Wooden Door!
        if (elara.countItem(Items.OAK_DOOR) == 0) {
            CraftUtil.craft(elara, Items.OAK_DOOR, 1);
        }
        Item doorItem = findDoorItem(elara);
        if (doorItem instanceof BlockItem bi && bi.getBlock() instanceof net.minecraft.block.DoorBlock doorBlock) {
            if (sw.getBlockState(doorPos).isReplaceable() && sw.getBlockState(doorPos.up()).isReplaceable()) {
                takeOneFromInventory(elara, doorItem);
                BlockState lower = doorBlock.getDefaultState()
                    .with(net.minecraft.state.property.Properties.HORIZONTAL_FACING, facing)
                    .with(net.minecraft.state.property.Properties.DOUBLE_BLOCK_HALF, net.minecraft.block.enums.DoubleBlockHalf.LOWER);
                BlockState upper = lower.with(net.minecraft.state.property.Properties.DOUBLE_BLOCK_HALF, net.minecraft.block.enums.DoubleBlockHalf.UPPER);
                sw.setBlockState(doorPos, lower, net.minecraft.block.Block.NOTIFY_ALL);
                sw.setBlockState(doorPos.up(), upper, net.minecraft.block.Block.NOTIFY_ALL);
                placed += 2;
            }
        }

        // Auto-craft & place an interior Torch so monsters never spawn inside!
        if (elara.countItem(Items.TORCH) == 0) {
            CraftUtil.craft(elara, Items.TORCH, 4);
        }
        if (elara.countItem(Items.TORCH) > 0) {
            BlockPos torchPos = center.offset(facing.getOpposite(), Math.max(0, half - 1));
            if (sw.getBlockState(torchPos).isAir() && Blocks.TORCH.getDefaultState().canPlaceAt(sw, torchPos)) {
                takeOneFromInventory(elara, Items.TORCH);
                sw.setBlockState(torchPos, Blocks.TORCH.getDefaultState(), net.minecraft.block.Block.NOTIFY_ALL);
                placed++;
            }
        }

        if (placed > 0) {
            String sizeLabel = (half == 2) ? "5x5 临时庇护所" : "3x3 紧急避难小屋";
            SpeechBus.speak(elara, "把原木劈成木板搭好「" + sizeLabel + "」啦（装好门和照明），快进来避避风头~");
            return true;
        }
        return false;
    }

    /** Converts up to {@code maxLogs} wood logs of ANY species in inventory into 4x matching planks! */
    public static int convertLogsToPlanksForShelter(ElaraEntity elara, int maxLogs) {
        int converted = 0;
        var inv = elara.getInventory();
        for (int i = 0; i < inv.size() && converted < maxLogs; i++) {
            ItemStack st = inv.getStack(i);
            if (st.isEmpty() || !st.isIn(net.minecraft.registry.tag.ItemTags.LOGS)) continue;
            Item plank = matchingPlankForLog(st.getItem());
            if (plank == null) continue;
            int take = Math.min(st.getCount(), maxLogs - converted);
            inv.removeStack(i, take);
            elara.addToInventory(new ItemStack(plank, take * 4));
            converted += take;
        }
        return converted;
    }

    public static Item matchingPlankForLog(Item logItem) {
        if (logItem == null) return Items.OAK_PLANKS;
        String path = net.minecraft.registry.Registries.ITEM.getId(logItem).getPath();
        if (path.contains("spruce")) return Items.SPRUCE_PLANKS;
        if (path.contains("birch")) return Items.BIRCH_PLANKS;
        if (path.contains("jungle")) return Items.JUNGLE_PLANKS;
        if (path.contains("acacia")) return Items.ACACIA_PLANKS;
        if (path.contains("dark_oak")) return Items.DARK_OAK_PLANKS;
        if (path.contains("mangrove")) return Items.MANGROVE_PLANKS;
        if (path.contains("cherry")) return Items.CHERRY_PLANKS;
        if (path.contains("pale_oak")) return Items.PALE_OAK_PLANKS;
        if (path.contains("crimson")) return Items.CRIMSON_PLANKS;
        if (path.contains("warped")) return Items.WARPED_PLANKS;
        if (path.contains("bamboo")) return Items.BAMBOO_PLANKS;
        return Items.OAK_PLANKS;
    }

    private static int countShelterBlocks(ElaraEntity elara) {
        int total = 0;
        var inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (isUsableShelterBlock(st)) total += st.getCount();
        }
        return total;
    }

    private static Item pickNextShelterBlock(ElaraEntity elara) {
        var inv = elara.getInventory();
        // Prefer planks first (4x efficiency!), then cobble/stone/bricks, then any safe opaque block
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < inv.size(); i++) {
                ItemStack st = inv.getStack(i);
                if (!isUsableShelterBlock(st)) continue;
                if (pass == 0 && !st.isIn(net.minecraft.registry.tag.ItemTags.PLANKS)) continue;
                return st.getItem();
            }
        }
        return null;
    }

    private static boolean isUsableShelterBlock(ItemStack st) {
        if (st.isEmpty() || !(st.getItem() instanceof BlockItem bi)) return false;
        Block b = bi.getBlock();
        if (b instanceof net.minecraft.block.BlockEntityProvider) return false;
        if (b == Blocks.TNT || b == Blocks.SAND || b == Blocks.GRAVEL || b == Blocks.CRAFTING_TABLE) return false;
        return b.getDefaultState().isOpaque();
    }

    private static Item findDoorItem(ElaraEntity elara) {
        var inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (!st.isEmpty() && st.isIn(net.minecraft.registry.tag.ItemTags.WOODEN_DOORS)) return st.getItem();
        }
        return null;
    }

    private static boolean takeOneFromInventory(ElaraEntity elara, Item item) {
        var inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            if (inv.getStack(i).isOf(item)) {
                inv.removeStack(i, 1);
                return true;
            }
        }
        return false;
    }
}
