package xyz.apollodorus.elara.entity.goal;

import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ai.DynamicCompanionLines;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.ActionExecutor;
import xyz.apollodorus.elara.entity.work.BlueprintManager;
import xyz.apollodorus.elara.entity.work.BlueprintManager.Blueprint;
import xyz.apollodorus.elara.entity.work.BlueprintManager.Step;
import xyz.apollodorus.elara.entity.work.CraftUtil;
import xyz.apollodorus.elara.entity.work.WorkUtil;

import java.util.EnumSet;
import java.util.Map;

/**
 * Advanced Architectural Blueprint Builder:
 * <ul>
 *   <li>Supports blockstate metadata inside {@code step.blockId()} (e.g. {@code minecraft:oak_stairs[facing=front]},
 *       {@code minecraft:oak_door[facing=front]}, {@code minecraft:smooth_quartz_slab[type=top]},
 *       {@code minecraft:oak_leaves[persistent=true]}), rotating relative directions to match world orientation!</li>
 *   <li>Automatically converts ANY wood log species into 4&times; matching planks ({@code 1 log -> 4 planks}) and auto-crafts
 *       stairs, slabs, doors, fences, glass panes, and torches on the fly!</li>
 *   <li>Smart architectural palette substitution for high-tier builds (Modern Villa, Cozy Cottage, Japanese House, Greenhouse):
 *       cleanly substitutes white modern walls, dark structural accents, warm hardwood floors, glass windows, and optional decor
 *       so survival builds look cohesive and finish cleanly without stalling!</li>
 *   <li>Proper 2-block Door placement ({@code LOWER + UPPER}), non-decaying ornamental leaves, and real water pools!</li>
 * </ul>
 */
public class BuildStructureGoal extends Goal {
    private static final double BUILD_REACH_SQ = 7.2 * 7.2;

    public record BuildJob(Blueprint blueprint, BlockPos anchor, Direction facing) {}

    private final ElaraEntity elara;
    private int cursor = 0;
    private int tickCd = 0;
    private int stuckTicks = 0;
    private int placedCount = 0;
    private String missingWarned = null;

    public BuildStructureGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        return elara.getTarget() == null && elara.getActiveBuildJob() != null;
    }

    @Override
    public boolean shouldContinue() {
        BuildJob job = elara.getActiveBuildJob();
        return elara.getTarget() == null && job != null && cursor < job.blueprint().steps().size();
    }

    @Override
    public void start() {
        this.cursor = 0;
        this.tickCd = 0;
        this.stuckTicks = 0;
        this.placedCount = 0;
        this.missingWarned = null;
        BuildJob job = elara.getActiveBuildJob();
        if (job != null) {
            elara.setActivity("建造「" + job.blueprint().name() + "」");
        }
    }

    @Override
    public void stop() {
        BuildJob job = elara.getActiveBuildJob();
        if (job != null && cursor >= job.blueprint().steps().size()) {
            elara.setActiveBuildJob(null);
            DynamicCompanionLines.speak(elara, "build_done",
                "刚刚按蓝图建好了一座漂亮的建筑，开心地邀请玩家进去验收参观",
                Map.of("building", job.blueprint().description(), "count", String.valueOf(placedCount)),
                job.blueprint().description() + "大功告成啦，共处理了 " + placedCount + " 格~");
        }
        elara.getNavigation().stop();
        if (elara.getActiveBuildJob() == null && elara.getTask() == null) {
            elara.setActivity("闲着");
        }
    }

    @Override
    public void tick() {
        BuildJob job = elara.getActiveBuildJob();
        if (job == null || !(elara.getEntityWorld() instanceof ServerWorld sw)) return;
        if (--tickCd > 0) return;

        Direction fwd = job.facing();
        Direction right = fwd.rotateYClockwise();

        // Advance cursor past already-satisfied steps quickly
        while (cursor < job.blueprint().steps().size()) {
            Step step = job.blueprint().steps().get(cursor);
            BlockPos pos = BlueprintManager.toWorld(job.anchor(), fwd, right, step.df(), step.dy(), step.dr());
            BlockState existing = sw.getBlockState(pos);
            String baseId = stripProps(step.blockId());
            if ("air".equals(baseId)) {
                if (existing.isAir() || existing.getHardness(sw, pos) < 0f) {
                    cursor++;
                    continue;
                }
            } else {
                Block desired = resolveDesiredBlock(baseId);
                if (desired != null && existing.isOf(desired)) {
                    cursor++;
                    continue;
                }
            }
            break;
        }
        if (cursor >= job.blueprint().steps().size()) return;

        Step step = job.blueprint().steps().get(cursor);
        BlockPos pos = BlueprintManager.toWorld(job.anchor(), fwd, right, step.df(), step.dy(), step.dr());
        Vec3d center = Vec3d.ofCenter(pos);
        elara.getLookControl().lookAt(center);

        if (elara.getEyePos().squaredDistanceTo(center) > BUILD_REACH_SQ) {
            if (stuckTicks % 8 == 0) {
                elara.getNavigation().startMovingTo(center.x, Math.min(center.y, job.anchor().getY() + 1.0), center.z,
                    ConfigManager.get().behavior.moveSpeed * 1.15);
            }
            if (++stuckTicks < 36) return;
            // Generous architectural build reach (14 blocks) so 2-story roofs, balconies & villas finish cleanly without snagging!
            if (elara.squaredDistanceTo(center) > 14.0 * 14.0) {
                // Step neatly closer to anchor footprint when working on far wing of a large villa
                BlockPos standPos = new BlockPos(pos.getX(), job.anchor().getY(), pos.getZ());
                elara.getNavigation().startMovingTo(standPos.getX() + 0.5, standPos.getY(), standPos.getZ() + 0.5,
                    ConfigManager.get().behavior.moveSpeed * 1.2);
                if (stuckTicks < 64) return;
                cursor++;
                stuckTicks = 0;
                return;
            }
        }

        elara.getNavigation().stop();
        stuckTicks = 0;
        tickCd = 2; // Crisp ~10 blocks/sec satisfying architectural build speed!

        String rawId = step.blockId();
        String baseId = stripProps(rawId);

        if ("air".equals(baseId)) {
            BlockState st = sw.getBlockState(pos);
            if (!st.isAir() && st.getHardness(sw, pos) >= 0f) {
                WorkUtil.equipBestForBlock(elara, st);
                WorkUtil.breakBlock(sw, elara, pos);
                WorkUtil.vacuumDrops(sw, elara, 5.0);
                placedCount++;
            }
            cursor++;
            return;
        }

        // Move Elara slightly aside if standing inside the target solid block
        if (!baseId.contains("torch") && !baseId.contains("water") && !baseId.contains("lantern")
                && elara.getBoundingBox().intersects(new Box(pos))) {
            elara.requestTeleport(elara.getX() - fwd.getOffsetX() * 0.8, elara.getY() + 1.0, elara.getZ() - fwd.getOffsetZ() * 0.8);
        }

        // Special architectural fluid fill (e.g. Modern Villa turquoise pool or Greenhouse irrigation canal!)
        if ("minecraft:water".equals(baseId)) {
            sw.setBlockState(pos, Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
            elara.swingHand(Hand.MAIN_HAND);
            placedCount++;
            cursor++;
            return;
        }

        Block toPlace = consumeMatchingBlockFromInventory(baseId);
        if (toPlace == Blocks.AIR) { cursor++; return; } // Optional decor cleanly skipped
        if (toPlace == null) {
            if (missingWarned == null) {
                missingWarned = baseId;
                SpeechBus.speak(elara, "建「" + job.blueprint().description() + "」到一半建材不够啦（缺 "
                    + baseId.replace("minecraft:", "") + " 或木板/原木/石头），给我补点材料就能接着盖~");
            }
            elara.setActiveBuildJob(null);
            return;
        }

        BlockState cur = sw.getBlockState(pos);
        if (!cur.isAir() && !cur.isReplaceable() && cur.getHardness(sw, pos) >= 0f) {
            WorkUtil.breakBlock(sw, elara, pos);
            WorkUtil.vacuumDrops(sw, elara, 4.5);
        }

        BlockState placedState = buildBlockState(toPlace, rawId, fwd, right);
        if (toPlace instanceof DoorBlock) {
            BlockState upCur = sw.getBlockState(pos.up());
            if (!upCur.isAir() && !upCur.isReplaceable() && upCur.getHardness(sw, pos.up()) >= 0f) {
                WorkUtil.breakBlock(sw, elara, pos.up());
            }
            if (sw.getBlockState(pos.up()).isReplaceable() || sw.getBlockState(pos.up()).isAir()) {
                BlockState lower = placedState.with(Properties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
                BlockState upper = lower.with(Properties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
                sw.setBlockState(pos, lower, Block.NOTIFY_ALL);
                sw.setBlockState(pos.up(), upper, Block.NOTIFY_ALL);
                playPlaceFeedback(sw, pos, lower);
                placedCount += 2;
            }
        } else if (placedState.canPlaceAt(sw, pos)) {
            sw.setBlockState(pos, placedState, Block.NOTIFY_ALL);
            playPlaceFeedback(sw, pos, placedState);
            placedCount++;
        }
        cursor++;
    }

    private void playPlaceFeedback(ServerWorld sw, BlockPos pos, BlockState placedState) {
        var snd = placedState.getSoundGroup();
        sw.playSound(null, pos, snd.getPlaceSound(), SoundCategory.BLOCKS, 0.8f, snd.getPitch());
        elara.swingHand(Hand.MAIN_HAND);
    }

    /** Applies relative directional facing, slab type, stair half, and persistent leaves properties cleanly! */
    private static BlockState buildBlockState(Block block, String rawSpec, Direction fwd, Direction right) {
        BlockState st = block.getDefaultState();
        if (block instanceof LeavesBlock && st.contains(Properties.PERSISTENT)) {
            st = st.with(Properties.PERSISTENT, true);
        }
        int lb = rawSpec.indexOf('[');
        int rb = rawSpec.lastIndexOf(']');
        if (lb < 0 || rb <= lb) return st;

        String props = rawSpec.substring(lb + 1, rb);
        for (String kv : props.split(",")) {
            String[] parts = kv.split("=");
            if (parts.length != 2) continue;
            String k = parts[0].trim();
            String v = parts[1].trim();
            switch (k) {
                case "facing" -> {
                    Direction d = resolveRelativeDir(v, fwd, right);
                    if (d != null && st.contains(Properties.HORIZONTAL_FACING)) {
                        st = st.with(Properties.HORIZONTAL_FACING, d);
                    }
                }
                case "type" -> {
                    if (block instanceof SlabBlock && st.contains(Properties.SLAB_TYPE)) {
                        SlabType t = "top".equals(v) ? SlabType.TOP : ("double".equals(v) ? SlabType.DOUBLE : SlabType.BOTTOM);
                        st = st.with(Properties.SLAB_TYPE, t);
                    }
                }
                case "half" -> {
                    if (block instanceof StairsBlock && st.contains(Properties.BLOCK_HALF)) {
                        st = st.with(Properties.BLOCK_HALF, "top".equals(v) ? BlockHalf.TOP : BlockHalf.BOTTOM);
                    }
                }
                case "hanging" -> {
                    if (st.contains(Properties.HANGING)) {
                        st = st.with(Properties.HANGING, "true".equals(v));
                    }
                }
                default -> {}
            }
        }
        return st;
    }

    private static Direction resolveRelativeDir(String rel, Direction fwd, Direction right) {
        return switch (rel) {
            case "front", "forward" -> fwd;
            case "back", "backward" -> fwd.getOpposite();
            case "right" -> right;
            case "left" -> right.getOpposite();
            default -> Direction.byId(rel);
        };
    }

    private static String stripProps(String rawId) {
        int idx = rawId.indexOf('[');
        return idx >= 0 ? rawId.substring(0, idx) : rawId;
    }

    private static Block resolveDesiredBlock(String idStr) {
        Identifier id = Identifier.tryParse(idStr);
        if (id == null || !Registries.BLOCK.containsId(id)) return null;
        Block b = Registries.BLOCK.get(id);
        return b == Blocks.AIR ? null : b;
    }

    /**
     * Architectural survival material resolver:
     * <ol>
     *   <li>Exact block match in inventory;</li>
     *   <li>Automatic on-the-fly crafting: ANY Log -&gt; 4x matching Planks, Stairs, Slabs, Doors, Fences, Glass Panes, Torches;</li>
     *   <li>Cohesive palette role substitution (Modern White Wall / Dark Accent Trim / Hardwood Deck / Glass / Optional Decor).</li>
     * </ol>
     */
    private Block consumeMatchingBlockFromInventory(String blockId) {
        SimpleInventory inv = elara.getInventory();
        Block desired = resolveDesiredBlock(blockId);
        if (desired != null) {
            Item exactItem = desired.asItem();
            if (exactItem != Items.AIR && consumeOne(inv, s -> s.isOf(exactItem)) != null) {
                return desired;
            }
        }

        // 1. Lighting & Optional Decorative Furnishings (never abort build if missing!)
        if (blockId.contains("lantern") || blockId.contains("glowstone") || blockId.contains("torch")) {
            ItemStack light = consumeOne(inv, s -> s.isOf(Items.LANTERN) || s.isOf(Items.SEA_LANTERN)
                || s.isOf(Items.GLOWSTONE) || s.isOf(Items.SHROOMLIGHT) || s.isOf(Items.TORCH));
            if (light != null && light.getItem() instanceof BlockItem bi) return bi.getBlock();
            ActionExecutor.convertLogsToPlanksForShelter(elara, 1);
            CraftUtil.craft(elara, Items.TORCH, 4);
            if (consumeOne(inv, s -> s.isOf(Items.TORCH)) != null) return Blocks.TORCH;
            return Blocks.AIR;
        }
        if (blockId.contains("leaves") || blockId.contains("flower") || blockId.contains("carpet")) {
            ItemStack leaf = consumeOne(inv, s -> s.isIn(ItemTags.LEAVES) && s.getItem() instanceof BlockItem);
            if (leaf != null && leaf.getItem() instanceof BlockItem bi) return bi.getBlock();
            return Blocks.AIR;
        }
        if (blockId.contains("crafting_table")) {
            ActionExecutor.convertLogsToPlanksForShelter(elara, 1);
            CraftUtil.craft(elara, Items.CRAFTING_TABLE, 1);
            return consumeOne(inv, s -> s.isOf(Items.CRAFTING_TABLE)) != null ? Blocks.CRAFTING_TABLE : Blocks.AIR;
        }
        if (blockId.contains("furnace") || blockId.contains("chest")) {
            if (blockId.contains("chest")) {
                ActionExecutor.convertLogsToPlanksForShelter(elara, 2);
                CraftUtil.craft(elara, Items.CHEST, 1);
                return consumeOne(inv, s -> s.isOf(Items.CHEST)) != null ? Blocks.CHEST : Blocks.AIR;
            }
            CraftUtil.craft(elara, Items.FURNACE, 1);
            return consumeOne(inv, s -> s.isOf(Items.FURNACE)) != null ? Blocks.FURNACE : Blocks.AIR;
        }

        // 2. Glass & Glass Panes (auto-craft panes from glass; open airy modern window if zero glass!)
        if (blockId.contains("glass_pane")) {
            ItemStack pane = consumeOne(inv, s -> Registries.ITEM.getId(s.getItem()).getPath().contains("glass_pane")
                && s.getItem() instanceof BlockItem);
            if (pane != null && pane.getItem() instanceof BlockItem bi) return bi.getBlock();
            CraftUtil.craft(elara, Items.GLASS_PANE, 16);
            pane = consumeOne(inv, s -> s.isOf(Items.GLASS_PANE));
            if (pane != null) return Blocks.GLASS_PANE;
            ItemStack glass = consumeOne(inv, s -> Registries.ITEM.getId(s.getItem()).getPath().contains("glass")
                && s.getItem() instanceof BlockItem);
            return (glass != null && glass.getItem() instanceof BlockItem bi) ? bi.getBlock() : Blocks.AIR;
        }
        if (blockId.contains("glass")) {
            ItemStack glass = consumeOne(inv, s -> Registries.ITEM.getId(s.getItem()).getPath().contains("glass")
                && s.getItem() instanceof BlockItem);
            return (glass != null && glass.getItem() instanceof BlockItem bi) ? bi.getBlock() : Blocks.AIR;
        }

        // 3. Doors / Fences / Stairs / Slabs (auto-convert logs -> 4x planks & craft on the fly!)
        if (blockId.contains("door")) {
            ItemStack door = consumeOne(inv, s -> s.isIn(ItemTags.WOODEN_DOORS) && s.getItem() instanceof BlockItem);
            if (door != null && door.getItem() instanceof BlockItem bi) return bi.getBlock();
            ActionExecutor.convertLogsToPlanksForShelter(elara, 2);
            CraftUtil.craft(elara, Items.OAK_DOOR, 1);
            door = consumeOne(inv, s -> s.isIn(ItemTags.WOODEN_DOORS) && s.getItem() instanceof BlockItem);
            return (door != null && door.getItem() instanceof BlockItem bi) ? bi.getBlock() : Blocks.AIR;
        }
        if (blockId.contains("fence_gate")) {
            ItemStack fg = consumeOne(inv, s -> s.isIn(ItemTags.FENCE_GATES) && s.getItem() instanceof BlockItem);
            if (fg != null && fg.getItem() instanceof BlockItem bi) return bi.getBlock();
            ActionExecutor.convertLogsToPlanksForShelter(elara, 2);
            CraftUtil.craft(elara, Items.OAK_FENCE_GATE, 1);
            fg = consumeOne(inv, s -> s.isIn(ItemTags.FENCE_GATES) && s.getItem() instanceof BlockItem);
            return (fg != null && fg.getItem() instanceof BlockItem bi) ? bi.getBlock() : Blocks.AIR;
        }
        if (blockId.contains("fence")) {
            ItemStack fn = consumeOne(inv, s -> s.isIn(ItemTags.FENCES) && s.getItem() instanceof BlockItem);
            if (fn != null && fn.getItem() instanceof BlockItem bi) return bi.getBlock();
            ActionExecutor.convertLogsToPlanksForShelter(elara, 2);
            CraftUtil.craft(elara, Items.OAK_FENCE, 3);
            fn = consumeOne(inv, s -> s.isIn(ItemTags.FENCES) && s.getItem() instanceof BlockItem);
            return (fn != null && fn.getItem() instanceof BlockItem bi) ? bi.getBlock() : Blocks.AIR;
        }
        if (blockId.contains("stairs")) {
            ItemStack st = consumeOne(inv, s -> s.isIn(ItemTags.STAIRS) && s.getItem() instanceof BlockItem);
            if (st != null && st.getItem() instanceof BlockItem bi) return bi.getBlock();
            ActionExecutor.convertLogsToPlanksForShelter(elara, 2);
            if (desired != null && desired.asItem() != Items.AIR) CraftUtil.craft(elara, desired.asItem(), 4);
            CraftUtil.craft(elara, Items.OAK_STAIRS, 4);
            st = consumeOne(inv, s -> s.isIn(ItemTags.STAIRS) && s.getItem() instanceof BlockItem);
            if (st != null && st.getItem() instanceof BlockItem bi) return bi.getBlock();
            // Fallback to solid structural plank/stone step
            return consumeStructuralFallback(inv, false);
        }
        if (blockId.contains("slab")) {
            ItemStack sl = consumeOne(inv, s -> s.isIn(ItemTags.SLABS) && s.getItem() instanceof BlockItem);
            if (sl != null && sl.getItem() instanceof BlockItem bi) return bi.getBlock();
            ActionExecutor.convertLogsToPlanksForShelter(elara, 1);
            if (desired != null && desired.asItem() != Items.AIR) CraftUtil.craft(elara, desired.asItem(), 6);
            CraftUtil.craft(elara, Items.OAK_SLAB, 6);
            sl = consumeOne(inv, s -> s.isIn(ItemTags.SLABS) && s.getItem() instanceof BlockItem);
            if (sl != null && sl.getItem() instanceof BlockItem bi) return bi.getBlock();
            return consumeStructuralFallback(inv, false);
        }

        // 4. Wood Planks (ALWAYS convert ANY wood log -> 4x planks first for maximum build efficiency!)
        if (blockId.contains("planks")) {
            ItemStack planks = consumeOne(inv, s -> s.isIn(ItemTags.PLANKS) && s.getItem() instanceof BlockItem);
            if (planks != null && planks.getItem() instanceof BlockItem bi) return bi.getBlock();
            if (ActionExecutor.convertLogsToPlanksForShelter(elara, 4) > 0) {
                planks = consumeOne(inv, s -> s.isIn(ItemTags.PLANKS) && s.getItem() instanceof BlockItem);
                if (planks != null && planks.getItem() instanceof BlockItem bi) return bi.getBlock();
            }
            return consumeStructuralFallback(inv, false);
        }

        // 5. Modern White Architectural Wall Palette (White Concrete / Smooth Quartz / Calcite / Birch / Diorite / Sandstone!)
        if (blockId.contains("white_concrete") || blockId.contains("quartz") || blockId.contains("calcite")) {
            ItemStack bright = consumeOne(inv, s -> {
                if (!(s.getItem() instanceof BlockItem bi)) return false;
                Block b = bi.getBlock();
                return b == Blocks.WHITE_CONCRETE || b == Blocks.SMOOTH_QUARTZ || b == Blocks.QUARTZ_BLOCK
                    || b == Blocks.CALCITE || b == Blocks.BIRCH_PLANKS || b == Blocks.PALE_OAK_PLANKS
                    || b == Blocks.POLISHED_DIORITE || b == Blocks.DIORITE || b == Blocks.SANDSTONE
                    || b == Blocks.SMOOTH_SANDSTONE || b == Blocks.SNOW_BLOCK || b == Blocks.WHITE_TERRACOTTA;
            });
            if (bright != null && bright.getItem() instanceof BlockItem bi) return bi.getBlock();
            return consumeStructuralFallback(inv, false);
        }

        // 6. Dark Modern Structural Accent Palette (Gray Concrete / Deepslate / Dark Oak / Spruce / Stone Bricks!)
        if (blockId.contains("gray_concrete") || blockId.contains("black_concrete") || blockId.contains("deepslate")) {
            ItemStack dark = consumeOne(inv, s -> {
                if (!(s.getItem() instanceof BlockItem bi)) return false;
                Block b = bi.getBlock();
                return b == Blocks.GRAY_CONCRETE || b == Blocks.BLACK_CONCRETE || b == Blocks.DEEPSLATE_BRICKS
                    || b == Blocks.DEEPSLATE_TILES || b == Blocks.POLISHED_DEEPSLATE || b == Blocks.COBBLED_DEEPSLATE
                    || b == Blocks.DARK_OAK_PLANKS || b == Blocks.SPRUCE_PLANKS || b == Blocks.STONE_BRICKS
                    || b == Blocks.POLISHED_ANDESITE || b == Blocks.BASALT || b == Blocks.POLISHED_BLACKSTONE;
            });
            if (dark != null && dark.getItem() instanceof BlockItem bi) return bi.getBlock();
            return consumeStructuralFallback(inv, true);
        }

        // 7. Logs / Stone / Dirt / Generic Structural Block
        if (blockId.contains("log")) {
            ItemStack log = consumeOne(inv, s -> s.isIn(ItemTags.LOGS) && s.getItem() instanceof BlockItem);
            if (log != null && log.getItem() instanceof BlockItem bi) return bi.getBlock();
            return consumeStructuralFallback(inv, true);
        }
        if (blockId.contains("dirt") || blockId.contains("farmland")) {
            ItemStack d = consumeOne(inv, s -> s.isOf(Items.DIRT) || s.isOf(Items.GRASS_BLOCK) || s.isOf(Items.COARSE_DIRT));
            if (d != null) return Blocks.DIRT;
            return Blocks.AIR;
        }
        return consumeStructuralFallback(inv, false);
    }

    private Block consumeStructuralFallback(SimpleInventory inv, boolean preferStone) {
        // Auto-convert logs -> 4x planks before falling back to raw logs!
        if (!preferStone && countPlanks(inv) == 0) {
            ActionExecutor.convertLogsToPlanksForShelter(elara, 4);
        }
        ItemStack sub = consumeOne(inv, s -> {
            if (!(s.getItem() instanceof BlockItem bi)) return false;
            Block b = bi.getBlock();
            if (b instanceof BlockEntityProvider || b == Blocks.TNT || b == Blocks.SAND || b == Blocks.GRAVEL) return false;
            if (!preferStone && s.isIn(ItemTags.PLANKS)) return true;
            return b == Blocks.COBBLESTONE || b == Blocks.COBBLED_DEEPSLATE || b == Blocks.STONE
                || b == Blocks.STONE_BRICKS || b == Blocks.DEEPSLATE_BRICKS || b == Blocks.ANDESITE
                || b == Blocks.DIORITE || b == Blocks.GRANITE || b == Blocks.SANDSTONE
                || b == Blocks.WHITE_CONCRETE || b == Blocks.GRAY_CONCRETE || b == Blocks.SMOOTH_QUARTZ
                || s.isIn(ItemTags.PLANKS);
        });
        if (sub != null && sub.getItem() instanceof BlockItem bi) return bi.getBlock();
        // Last resort: convert remaining logs or use dirt
        if (ActionExecutor.convertLogsToPlanksForShelter(elara, 2) > 0) {
            ItemStack p = consumeOne(inv, s -> s.isIn(ItemTags.PLANKS) && s.getItem() instanceof BlockItem);
            if (p != null && p.getItem() instanceof BlockItem bi) return bi.getBlock();
        }
        ItemStack dirt = consumeOne(inv, s -> s.isOf(Items.DIRT) || s.isOf(Items.NETHERRACK));
        return (dirt != null && dirt.getItem() instanceof BlockItem bi) ? bi.getBlock() : null;
    }

    private static int countPlanks(SimpleInventory inv) {
        int n = 0;
        for (int i = 0; i < inv.size(); i++) {
            if (inv.getStack(i).isIn(ItemTags.PLANKS)) n += inv.getStack(i).getCount();
        }
        return n;
    }

    private static ItemStack consumeOne(SimpleInventory inv, java.util.function.Predicate<ItemStack> pred) {
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && pred.test(s)) {
                return inv.removeStack(i, 1);
            }
        }
        return null;
    }
}
