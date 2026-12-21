package xyz.apollodorus.elara.entity.work;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;
import net.minecraft.util.math.Vec3d;

/**
 * Stateless helpers shared by the work goals: classifying blocks, scanning the
 * world for the nearest matching block, picking + equipping the right tool, and
 * breaking blocks (with crop replanting). Ports the gist of the original
 * lib/oreMining.js, lib/toolSelect.js, lib/itemResolve.js and lib/digBlock.js.
 */
public final class WorkUtil {
    private WorkUtil() {}

    public enum ToolKind { PICKAXE, AXE, SHOVEL, HOE, SWORD, NONE }

    /** Ores worth mining — drops require a pickaxe of sufficient tier. */
    public static final Set<Block> ORES = Set.of(
        Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE,
        Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE,
        Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE,
        Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.NETHER_GOLD_ORE,
        Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE,
        Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE,
        Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE,
        Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE,
        Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS
    );

    private static final TagKey<Block> C_ORES = TagKey.of(RegistryKeys.BLOCK, Identifier.of("c", "ores"));
    private static final TagKey<Block> FORGE_ORES = TagKey.of(RegistryKeys.BLOCK, Identifier.of("forge", "ores"));

    // --- block classification (Vanilla + Modpack compatible) ---

    public static boolean isOre(BlockState st) {
        if (st == null || st.isAir()) return false;
        Block b = st.getBlock();
        if (ORES.contains(b)) return true;
        if (st.isIn(C_ORES) || st.isIn(FORGE_ORES)
            || st.isIn(BlockTags.COAL_ORES) || st.isIn(BlockTags.IRON_ORES)
            || st.isIn(BlockTags.COPPER_ORES) || st.isIn(BlockTags.GOLD_ORES)
            || st.isIn(BlockTags.REDSTONE_ORES) || st.isIn(BlockTags.LAPIS_ORES)
            || st.isIn(BlockTags.DIAMOND_ORES) || st.isIn(BlockTags.EMERALD_ORES)) {
            return true;
        }
        String p = Registries.BLOCK.getId(b).getPath();
        return p.endsWith("_ore") || p.endsWith("_ores");
    }

    public static boolean isLog(BlockState st) {
        return st != null && st.isIn(BlockTags.LOGS);
    }

    /**
     * Verifies that {@code pos} is a genuinely natural wild tree trunk and NOT part of a Villager house,
     * roof beam, fence/post, or player-built cabin!
     * <ul>
     *   <li>Rejects stripped logs;</li>
     *   <li>Rejects if any crafted village/building block (planks, cobblestone, stone bricks, stairs, slabs,
     *       doors, beds, fences, glass, bell, farmland, dirt path, torches, lanterns, chests, workstations)
     *       exists within a 7x7x7 neighborhood;</li>
     *   <li>Requires at least 4 natural non-persistent canopy leaf blocks (or Nether fungus cap blocks) above/around.</li>
     * </ul>
     */
    public static boolean isNaturalTreeLog(World world, BlockPos pos) {
        if (world == null || pos == null) return false;
        BlockState logState = world.getBlockState(pos);
        if (!isLog(logState)) return false;
        String logPath = Registries.BLOCK.getId(logState.getBlock()).getPath();
        if (logPath.startsWith("stripped_")) return false;

        BlockPos.Mutable cur = new BlockPos.Mutable();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -2; dy <= 4; dy++) {
                    cur.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    BlockState st = world.getBlockState(cur);
                    if (st.isAir()) continue;
                    if (isStructureIndicator(st)) return false;
                }
            }
        }

        int naturalCanopy = 0;
        for (int dy = 0; dy <= 14 && naturalCanopy < 4; dy++) {
            for (int dx = -3; dx <= 3 && naturalCanopy < 4; dx++) {
                for (int dz = -3; dz <= 3 && naturalCanopy < 4; dz++) {
                    cur.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    BlockState st = world.getBlockState(cur);
                    if (st.isAir()) continue;
                    if (st.isIn(BlockTags.LEAVES)) {
                        boolean persistent = st.getOrEmpty(net.minecraft.block.LeavesBlock.PERSISTENT).orElse(false);
                        if (!persistent) naturalCanopy++;
                    } else {
                        Block b = st.getBlock();
                        if (b == Blocks.NETHER_WART_BLOCK || b == Blocks.WARPED_WART_BLOCK
                                || b == Blocks.SHROOMLIGHT || b == Blocks.MANGROVE_ROOTS) {
                            naturalCanopy++;
                        }
                    }
                }
            }
        }
        return naturalCanopy >= 4;
    }

    private static boolean isStructureIndicator(BlockState st) {
        if (st.isIn(BlockTags.PLANKS) || st.isIn(BlockTags.DOORS) || st.isIn(BlockTags.TRAPDOORS)
                || st.isIn(BlockTags.BEDS) || st.isIn(BlockTags.STAIRS) || st.isIn(BlockTags.SLABS)
                || st.isIn(BlockTags.FENCES) || st.isIn(BlockTags.FENCE_GATES) || st.isIn(BlockTags.WALLS)
                || st.isIn(BlockTags.WOOL) || st.isIn(BlockTags.WOOL_CARPETS) || st.isIn(BlockTags.TERRACOTTA)) {
            return true;
        }
        Block b = st.getBlock();
        return b == Blocks.COBBLESTONE || b == Blocks.MOSSY_COBBLESTONE || b == Blocks.STONE_BRICKS
            || b == Blocks.MOSSY_STONE_BRICKS || b == Blocks.CRACKED_STONE_BRICKS || b == Blocks.SMOOTH_STONE
            || b == Blocks.BRICKS || b == Blocks.GLASS || b == Blocks.GLASS_PANE
            || b == Blocks.BELL || b == Blocks.FARMLAND || b == Blocks.DIRT_PATH || b == Blocks.HAY_BLOCK
            || b == Blocks.TORCH || b == Blocks.WALL_TORCH || b == Blocks.LANTERN || b == Blocks.SOUL_LANTERN
            || b == Blocks.CAMPFIRE || b == Blocks.CRAFTING_TABLE || b == Blocks.FURNACE
            || b == Blocks.BLAST_FURNACE || b == Blocks.SMOKER || b == Blocks.CHEST || b == Blocks.BARREL
            || b == Blocks.COMPOSTER || b == Blocks.LECTERN || b == Blocks.LOOM
            || b == Blocks.CARTOGRAPHY_TABLE || b == Blocks.FLETCHING_TABLE || b == Blocks.SMITHING_TABLE
            || b == Blocks.STONECUTTER || b == Blocks.GRINDSTONE || b == Blocks.BREWING_STAND
            || b == Blocks.CAULDRON || b == Blocks.WATER_CAULDRON || b == Blocks.LADDER;
    }

    public static boolean isMatureCrop(BlockState st) {
        return st.getBlock() instanceof CropBlock crop && crop.isMature(st);
    }

    /**
     * Is at least one face of this block open to air/water/grass? Buried-solid
     * blocks return false so she never X-ray-mines ore through stone — if she
     * can't see it, she leaves it alone (imperfect on purpose).
     */
    /**
     * 真实反矿透视线与空间暴露检验（Anti-X-Ray）：
     * 1. 目标方块必须至少有一面暴露在真实空气/非实心空间中；
     * 2. 如果提供了观察者（Elara），从Elara眼睛向该暴露面进行视线 Raycast 检测，
     *    中间必须没有实心不透明方块遮挡，杜绝隔着大山看透矿石的“矿透外挂”行为！
     */
    public static boolean isExposed(World world, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockState n = world.getBlockState(pos.offset(d));
            if (n.isAir() || n.isReplaceable()) return true;
        }
        return false;
    }

    public static boolean isTrulyVisibleOrExposed(World world, Vec3d eyes, BlockPos targetPos) {
        if (world == null || eyes == null || targetPos == null) return true;
        boolean hasAnyExposedFace = false;
        for (Direction dir : Direction.values()) {
            BlockPos side = targetPos.offset(dir);
            BlockState sideState = world.getBlockState(side);
            if (!sideState.isAir() && !sideState.isReplaceable()) continue;
            hasAnyExposedFace = true;

            try {
                Vec3d facePoint = Vec3d.ofCenter(targetPos).add(
                    dir.getOffsetX() * 0.48,
                    dir.getOffsetY() * 0.48,
                    dir.getOffsetZ() * 0.48
                );
                RaycastContext ctx = new RaycastContext(
                    eyes,
                    facePoint,
                    RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE,
                    net.minecraft.block.ShapeContext.absent()
                );
                HitResult hit = world.raycast(ctx);
                if (hit == null || hit.getType() == HitResult.Type.MISS) return true;
                if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult bhr) {
                    BlockPos hitPos = bhr.getBlockPos();
                    if (hitPos.equals(targetPos) || hitPos.equals(side)) return true;
                }
            } catch (Throwable ignored) {
                return true;
            }
        }
        // Within close cave proximity (<= 10 blocks), any air-exposed ore in the same room is naturally noticeable
        if (hasAnyExposedFace && eyes.squaredDistanceTo(Vec3d.ofCenter(targetPos)) <= 100.0) {
            return true;
        }
        return false;
    }

    /**
     * Multi-angle cave visibility check (anti-X-ray yet never blind to corner/ledge ores!):
     * Requires at least one genuinely air-exposed face, and returns true if visible from:
     * <ol>
     *   <li>Elara's current eye position (or within 10 blocks air-exposed);</li>
     *   <li>Her owner player's eye position (when within 26 blocks — shared cave awareness!);</li>
     *   <li>Any nearby open-air cave vantage offset (±2.5m horizontally / +1.2m up) that has direct line of sight
     *       from Elara's eyes, so a protruding cave corner/pillar never hides an exposed diamond right around it!</li>
     * </ol>
     */
    public static boolean isCaveVisible(World world, ElaraEntity elara, BlockPos targetPos) {
        if (world == null || elara == null || targetPos == null) return false;
        if (!isExposed(world, targetPos)) return false;

        Vec3d eyes = elara.getEyePos();
        if (isTrulyVisibleOrExposed(world, eyes, targetPos)) return true;

        // Shared awareness: if the player walking nearby can see this exposed ore from their angle, Elara spots it too!
        var owner = elara.getOwner();
        if (owner != null && owner.getEntityWorld() == world
                && owner.squaredDistanceTo(Vec3d.ofCenter(targetPos)) <= 26.0 * 26.0) {
            if (isTrulyVisibleOrExposed(world, owner.getEyePos(), targetPos)) return true;
        }

        // Probe 4 adjacent open-air vantage points around Elara (seeing around a cave stalactite / corner ledge)
        double[][] offsets = {
            { 2.4, 0.8,  0.0},
            {-2.4, 0.8,  0.0},
            { 0.0, 0.8,  2.4},
            { 0.0, 0.8, -2.4}
        };
        for (double[] off : offsets) {
            Vec3d probe = eyes.add(off[0], off[1], off[2]);
            BlockPos probePos = BlockPos.ofFloored(probe.x, probe.y, probe.z);
            BlockState pst = world.getBlockState(probePos);
            if (!pst.isAir() && !pst.isReplaceable()) continue;
            if (hasClearRay(world, eyes, probe) && isTrulyVisibleOrExposed(world, probe, targetPos)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasClearRay(World world, Vec3d from, Vec3d to) {
        try {
            RaycastContext ctx = new RaycastContext(
                from, to,
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                net.minecraft.block.ShapeContext.absent()
            );
            HitResult hit = world.raycast(ctx);
            return hit == null || hit.getType() == HitResult.Type.MISS;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static ToolKind toolFor(BlockState st) {
        if (isLog(st)) return ToolKind.AXE;
        if (isMatureCrop(st)) return ToolKind.HOE;
        if (st.isIn(BlockTags.PICKAXE_MINEABLE)) return ToolKind.PICKAXE;
        if (st.isIn(BlockTags.AXE_MINEABLE)) return ToolKind.AXE;
        if (st.isIn(BlockTags.SHOVEL_MINEABLE)) return ToolKind.SHOVEL;
        return ToolKind.NONE;
    }

    // --- world scanning ---

    /**
     * Nearest block within a box around {@code center} matching {@code test}.
     * Vertical reach is clamped so big horizontal radii stay affordable.
     */
    public static BlockPos findNearestBlock(World world, BlockPos center, int radius,
                                            Predicate<BlockState> test, Set<BlockPos> exclude) {
        int ry = Math.min(radius, 8);
        BlockPos.Mutable cursor = new BlockPos.Mutable();
        BlockPos best = null;
        double bestSq = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -ry; dy <= ry; dy++) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (exclude != null && exclude.contains(cursor)) continue;
                    BlockState st = world.getBlockState(cursor);
                    if (st.isAir() || !test.test(st)) continue;
                    double sq = center.getSquaredDistance(cursor);
                    if (sq < bestSq) {
                        bestSq = sq;
                        best = cursor.toImmutable();
                    }
                }
            }
        }
        return best;
    }

    // --- tools ---

    /**
     * Equip the best in-inventory tool of the requested kind to the main hand,
     * stashing whatever was there back into the inventory. If she's already holding
     * a tool of this kind, she only swaps when the backpack holds a STRICTLY higher
     * tier (so a wooden pickaxe is auto-upgraded to a diamond one the moment she gets
     * it, but she won't churn between equal-tier tools). Returns true if a suitable
     * tool is now held (or NONE was requested).
     */
    public static boolean equipTool(ElaraEntity elara, ToolKind kind) {
        if (kind == ToolKind.NONE) return true;
        SimpleInventory inv = elara.getInventory();

        ItemStack held = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        boolean heldMatches = !held.isEmpty() && matchesKind(held.getItem(), kind);
        int heldRank = heldMatches ? tierRank(held.getItem()) : -1;

        // Best-tier matching tool sitting in the backpack.
        int bestSlot = -1, bestRank = -1;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty() || !matchesKind(s.getItem(), kind)) continue;
            int rank = tierRank(s.getItem());
            if (rank > bestRank) {
                bestRank = rank;
                bestSlot = i;
            }
        }

        // Already holding the right kind and nothing strictly better is stashed → keep it.
        if (heldMatches && bestRank <= heldRank) return true;
        if (bestSlot < 0) return heldMatches; // nothing better (or no matching tool at all)

        // Equip the better tool, returning whatever was in hand to the backpack.
        ItemStack tool = inv.removeStack(bestSlot);
        elara.equipStack(EquipmentSlot.MAINHAND, tool);
        if (!held.isEmpty()) inv.addStack(held);
        return true;
    }

    /** Equips the fastest harvest-capable tool in hand/backpack for {@code st} (supports modded drills/paxels too!). */
    public static boolean equipBestForBlock(ElaraEntity elara, BlockState st) {
        if (st == null) return false;
        SimpleInventory inv = elara.getInventory();
        ItemStack held = elara.getEquippedStack(EquipmentSlot.MAINHAND);

        float bestScore = scoreToolForBlock(held, st);
        int bestSlot = -1;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            float sc = scoreToolForBlock(s, st);
            if (sc > bestScore + 0.01f) {
                bestScore = sc;
                bestSlot = i;
            }
        }
        if (bestSlot >= 0) {
            ItemStack chosen = inv.removeStack(bestSlot);
            elara.equipStack(EquipmentSlot.MAINHAND, chosen);
            if (!held.isEmpty()) inv.addStack(held);
            return true;
        }
        return equipTool(elara, toolFor(st));
    }

    private static float scoreToolForBlock(ItemStack s, BlockState st) {
        if (s == null || s.isEmpty()) return 0f;
        boolean suitable = !st.isToolRequired() || s.isSuitableFor(st);
        float speed = s.getMiningSpeedMultiplier(st);
        if (!suitable) return 0f;
        return speed * 10f + tierRank(s.getItem());
    }

    /** True if {@code st} requires no special tool OR any tool in Elara's hand/backpack can harvest its drops. */
    public static boolean canAnyOwnedToolHarvest(ElaraEntity elara, BlockState st) {
        if (!st.isToolRequired()) return true;
        ItemStack held = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        if (!held.isEmpty() && held.isSuitableFor(st)) return true;
        SimpleInventory inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && s.isSuitableFor(st)) return true;
        }
        return false;
    }

    /**
     * Can the tool she's currently holding actually harvest (yield drops from) this block?
     */
    public static boolean heldCanHarvest(ElaraEntity elara, BlockState st) {
        if (!st.isToolRequired()) return true;
        ItemStack tool = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        return !tool.isEmpty() && tool.isSuitableFor(st);
    }

    /** Does she own a tool of this kind (in hand or inventory)? */
    public static boolean hasTool(ElaraEntity elara, ToolKind kind) {
        if (kind == ToolKind.NONE) return true;
        ItemStack held = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        if (!held.isEmpty() && matchesKindStack(held, kind)) return true;
        SimpleInventory inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && matchesKindStack(s, kind)) return true;
        }
        return false;
    }

    private static boolean matchesKindStack(ItemStack s, ToolKind kind) {
        if (s == null || s.isEmpty()) return false;
        return switch (kind) {
            case PICKAXE -> s.isIn(ItemTags.PICKAXES) || matchesKind(s.getItem(), kind) || s.isSuitableFor(Blocks.STONE.getDefaultState());
            case AXE     -> s.isIn(ItemTags.AXES) || matchesKind(s.getItem(), kind);
            case SHOVEL  -> s.isIn(ItemTags.SHOVELS) || matchesKind(s.getItem(), kind);
            case HOE     -> s.isIn(ItemTags.HOES) || matchesKind(s.getItem(), kind);
            case SWORD   -> s.isIn(ItemTags.SWORDS) || matchesKind(s.getItem(), kind) || s.contains(DataComponentTypes.WEAPON);
            case NONE    -> true;
        };
    }

    private static boolean matchesKind(Item item, ToolKind kind) {
        ItemStack probe = new ItemStack(item);
        String p = path(item);
        return switch (kind) {
            case PICKAXE -> probe.isIn(ItemTags.PICKAXES) || p.endsWith("_pickaxe") || p.contains("drill") || p.contains("paxel");
            case AXE     -> probe.isIn(ItemTags.AXES) || p.endsWith("_axe") || p.contains("paxel");
            case SHOVEL  -> probe.isIn(ItemTags.SHOVELS) || p.endsWith("_shovel") || p.contains("paxel");
            case HOE     -> probe.isIn(ItemTags.HOES) || p.endsWith("_hoe");
            case SWORD   -> probe.isIn(ItemTags.SWORDS) || p.endsWith("_sword");
            case NONE    -> true;
        };
    }

    private static int tierRank(Item item) {
        String p = path(item);
        if (p.startsWith("netherite_")) return 5;
        if (p.startsWith("diamond_")) return 4;
        if (p.startsWith("iron_")) return 3;
        if (p.startsWith("stone_")) return 2;
        if (p.startsWith("golden_")) return 1;
        return 0; // wooden / other
    }

    // --- breaking & replanting ---

    /**
     * Per-tick mining progress (0..1) for the block at {@code pos}, matching vanilla
     * player timing: derived from block hardness and the tool she's holding. Returns
     * 0 for unbreakable blocks (bedrock etc.) and 1 for instant-break blocks (crops,
     * torches). Accumulate this each tick and break once the running sum reaches 1.
     */
    public static float breakDelta(ServerWorld world, ElaraEntity elara, BlockPos pos) {
        BlockState st = world.getBlockState(pos);
        float hardness = st.getHardness(world, pos);
        if (hardness < 0f) return 0f;      // unbreakable
        if (hardness == 0f) return 1f;     // instant (crops / torches / etc.)
        ItemStack tool = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        float speed = tool.isEmpty() ? 1.0f : tool.getMiningSpeedMultiplier(st);

        // 急迫/挖掘疲劳效果加成
        if (net.minecraft.entity.effect.StatusEffectUtil.hasHaste(elara)) {
            speed *= 1.0f + (net.minecraft.entity.effect.StatusEffectUtil.getHasteAmplifier(elara) + 1) * 0.2f;
        }
        if (elara.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.MINING_FATIGUE)) {
            int amp = elara.getStatusEffect(net.minecraft.entity.effect.StatusEffects.MINING_FATIGUE).getAmplifier();
            speed *= (float) Math.pow(0.3, Math.min(amp + 1, 4));
        }

        boolean canHarvest = !st.isToolRequired() || tool.isSuitableFor(st);
        return speed / hardness / (canHarvest ? 30f : 100f);
    }

    /** Break the block, dropping items, damage tool durability, and replant the same crop if she has seed. */
    public static void breakBlock(ServerWorld world, ElaraEntity elara, BlockPos pos) {
        BlockState before = world.getBlockState(pos);
        Item seed = before.getBlock() instanceof CropBlock ? cropSeed(before.getBlock()) : null;

        elara.swingHand(Hand.MAIN_HAND);
        world.breakBlock(pos, true, elara);

        // 消耗手中工具耐久度
        ItemStack tool = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        if (!tool.isEmpty() && tool.isDamageable()) {
            tool.damage(1, elara, EquipmentSlot.MAINHAND);
        }

        if (seed != null && removeOne(elara.getInventory(), seed)) {
            world.setBlockState(pos, before.getBlock().getDefaultState());
        }
    }

    private static Item cropSeed(Block crop) {
        if (crop == Blocks.WHEAT) return Items.WHEAT_SEEDS;
        if (crop == Blocks.CARROTS) return Items.CARROT;
        if (crop == Blocks.POTATOES) return Items.POTATO;
        if (crop == Blocks.BEETROOTS) return Items.BEETROOT_SEEDS;
        return null;
    }

    private static boolean removeOne(SimpleInventory inv, Item item) {
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && s.isOf(item)) {
                s.decrement(1);
                if (s.isEmpty()) inv.setStack(i, ItemStack.EMPTY);
                return true;
            }
        }
        return false;
    }

    /** Suck up loose drops within {@code radius} into the companion inventory; returns total absorbed. */
    public static int vacuumDrops(ServerWorld world, ElaraEntity elara, double radius) {
        Box box = elara.getBoundingBox().expand(radius);
        List<Entity> drops = world.getOtherEntities(elara, box, e -> e instanceof ItemEntity && e.isAlive());
        int total = 0;
        for (Entity e : drops) {
            ItemEntity ie = (ItemEntity) e;
            ItemStack st = ie.getStack();
            if (st.isEmpty()) continue;
            int before = st.getCount();
            ItemStack remainder = elara.addToInventory(st.copy());
            int taken = before - (remainder.isEmpty() ? 0 : remainder.getCount());
            if (taken <= 0) continue;
            elara.noteCollected(st.getItem(), taken);
            ItemAppraiser.reactToAcquisition(elara, st.copyWithCount(taken));
            if (st.isOf(Items.DIAMOND) || st.isOf(Items.EMERALD) || st.isOf(Items.CAKE)
                    || st.isOf(Items.COOKIE) || st.isOf(Items.GOLDEN_APPLE) || st.isOf(Items.SWEET_BERRIES)
                    || st.isIn(ItemTags.FLOWERS)) {
                xyz.apollodorus.elara.entity.CompanionImmersionManager.onNiceGiftReceived(world, elara);
            }
            total += taken;
            if (remainder.isEmpty()) ie.discard();
            else ie.setStack(remainder);
        }
        return total;
    }

    // --- item name resolution (中文俗称 / english id) ---

    private static final Map<String, String> ALIASES = Map.ofEntries(
        Map.entry("木头", "oak_log"), Map.entry("原木", "oak_log"), Map.entry("木材", "oak_log"),
        Map.entry("橡木", "oak_log"), Map.entry("煤", "coal"), Map.entry("煤炭", "coal"),
        Map.entry("铁", "raw_iron"), Map.entry("铁矿", "raw_iron"), Map.entry("铁锭", "iron_ingot"),
        Map.entry("金", "raw_gold"), Map.entry("金矿", "raw_gold"), Map.entry("金锭", "gold_ingot"),
        Map.entry("铜", "raw_copper"), Map.entry("钻石", "diamond"), Map.entry("绿宝石", "emerald"),
        Map.entry("红石", "redstone"), Map.entry("青金石", "lapis_lazuli"), Map.entry("青金", "lapis_lazuli"),
        Map.entry("石头", "cobblestone"), Map.entry("圆石", "cobblestone"), Map.entry("泥土", "dirt"),
        Map.entry("深层圆石", "cobbled_deepslate"), Map.entry("草方块", "grass_block"),
        Map.entry("沙子", "sand"), Map.entry("沙砾", "gravel"), Map.entry("砂砾", "gravel"), Map.entry("燧石", "flint"),
        Map.entry("闪长岩", "diorite"), Map.entry("安山岩", "andesite"), Map.entry("花岗岩", "granite"),
        Map.entry("深板岩", "deepslate"), Map.entry("小麦", "wheat"), Map.entry("胡萝卜", "carrot"),
        Map.entry("土豆", "potato"), Map.entry("马铃薯", "potato"), Map.entry("甜菜根", "beetroot"),
        Map.entry("火把", "torch"), Map.entry("弓", "bow"), Map.entry("箭", "arrow"),
        Map.entry("剑", "iron_sword"), Map.entry("镐", "iron_pickaxe"), Map.entry("镐子", "iron_pickaxe"),
        Map.entry("斧", "iron_axe"), Map.entry("斧头", "iron_axe"),
        // English material aliases — the LLM (or player) may say either language.
        Map.entry("iron", "raw_iron"), Map.entry("gold", "raw_gold"), Map.entry("copper", "raw_copper"),
        Map.entry("coal", "coal"), Map.entry("diamond", "diamond"), Map.entry("emerald", "emerald"),
        Map.entry("redstone", "redstone"), Map.entry("lapis", "lapis_lazuli"), Map.entry("quartz", "quartz"),
        Map.entry("wood", "oak_log"), Map.entry("log", "oak_log"), Map.entry("logs", "oak_log"),
        Map.entry("stone", "cobblestone"), Map.entry("wheat", "wheat"), Map.entry("carrot", "carrot"),
        Map.entry("potato", "potato"), Map.entry("beetroot", "beetroot"),
        // "ore"-named words (中/英) resolve to the RAW material so she goes and MINES the ore,
        // not a crafted block — e.g. "铁/iron/铁矿石" → 去挖铁矿, never 铁块.
        Map.entry("铁矿石", "raw_iron"), Map.entry("金矿石", "raw_gold"), Map.entry("铜矿石", "raw_copper"),
        Map.entry("煤矿", "coal"), Map.entry("煤矿石", "coal"), Map.entry("钻石矿", "diamond"),
        Map.entry("绿宝石矿", "emerald"), Map.entry("红石矿", "redstone"), Map.entry("青金石矿", "lapis_lazuli"),
        Map.entry("iron_ore", "raw_iron"), Map.entry("gold_ore", "raw_gold"), Map.entry("copper_ore", "raw_copper"),
        Map.entry("coal_ore", "coal"), Map.entry("diamond_ore", "diamond"),
        Map.entry("emerald_ore", "emerald"), Map.entry("redstone_ore", "redstone"), Map.entry("lapis_ore", "lapis_lazuli")
    );

    private static volatile Map<String, Identifier> zhModItemIndex;
    private static volatile Map<String, Identifier> zhModBlockIndex;

    /**
     * Lazy dedicated-server Chinese translation index: scans {@code assets/<mod>/lang/zh_cn.json} across all loaded
     * Fabric mods once so Chinese modpack item/block names resolve even on headless servers that only load {@code en_us}!
     */
    private static synchronized void ensureZhLangIndex() {
        if (zhModItemIndex != null && zhModBlockIndex != null) return;
        Map<String, Identifier> items = new java.util.HashMap<>();
        Map<String, Identifier> blocks = new java.util.HashMap<>();
        try {
            Class<?> flCls = Class.forName("net.fabricmc.loader.api.FabricLoader");
            Object fl = flCls.getMethod("getInstance").invoke(null);
            Object modsObj = flCls.getMethod("getAllMods").invoke(fl);
            com.google.gson.Gson gson = new com.google.gson.Gson();
            if (modsObj instanceof Iterable<?> mods) {
                for (Object mod : mods) {
                    try {
                        Object rootPaths = mod.getClass().getMethod("getRootPaths").invoke(mod);
                        if (!(rootPaths instanceof Iterable<?> paths)) continue;
                        for (Object pObj : paths) {
                            if (!(pObj instanceof java.nio.file.Path root)) continue;
                            java.nio.file.Path assets = root.resolve("assets");
                            if (!java.nio.file.Files.isDirectory(assets)) continue;
                            try (var nsStream = java.nio.file.Files.list(assets)) {
                                nsStream.forEach(nsDir -> {
                                    java.nio.file.Path zh = nsDir.resolve("lang").resolve("zh_cn.json");
                                    if (!java.nio.file.Files.isRegularFile(zh)) return;
                                    try {
                                        String raw = java.nio.file.Files.readString(zh, java.nio.charset.StandardCharsets.UTF_8);
                                        com.google.gson.JsonObject obj = gson.fromJson(raw, com.google.gson.JsonObject.class);
                                        if (obj == null) return;
                                        for (var e : obj.entrySet()) {
                                            if (!e.getValue().isJsonPrimitive()) continue;
                                            String k = e.getKey();
                                            String v = e.getValue().getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                                            if (v.isEmpty()) continue;
                                            if (k.startsWith("item.") || k.startsWith("block.")) {
                                                String rest = k.substring(k.indexOf('.') + 1);
                                                int dot = rest.indexOf('.');
                                                if (dot > 0 && dot < rest.length() - 1) {
                                                    Identifier id = Identifier.tryParse(rest.substring(0, dot) + ":" + rest.substring(dot + 1));
                                                    if (id != null) {
                                                        if (k.startsWith("block.")) blocks.putIfAbsent(v, id);
                                                        items.putIfAbsent(v, id);
                                                    }
                                                }
                                            }
                                        }
                                    } catch (Throwable ignored) {}
                                });
                            } catch (Throwable ignored) {}
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        zhModItemIndex = items;
        zhModBlockIndex = blocks;
    }

    /** Resolve a free-text item name (中/英/modid:item_id) to a vanilla or modded Item, or null. */
    public static Item resolveItem(String name) {
        if (name == null) return null;
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return null;

        // 0. Full namespace:path (e.g. create:hand_crank, tacz:modern_kinetic_gun)
        if (trimmed.contains(":")) {
            Identifier id = Identifier.tryParse(trimmed.toLowerCase());
            if (id != null && Registries.ITEM.containsId(id)) {
                Item direct = Registries.ITEM.get(id);
                if (direct != Items.AIR) return direct;
            }
        }

        String key = trimmed.toLowerCase().replace(' ', '_').replace("-", "_").replace("minecraft:", "");
        if (key.isEmpty()) return null;

        // 1. Direct ALIASES lookup
        String mapped = ALIASES.get(trimmed);
        if (mapped == null) mapped = ALIASES.get(key);
        if (mapped == null) {
            if (key.startsWith("wood_")) mapped = "wooden_" + key.substring(5);
            else if (key.startsWith("gold_")) mapped = "golden_" + key.substring(5);
            else mapped = key;
        }

        Identifier mcId = Identifier.tryParse("minecraft:" + mapped);
        if (mcId != null && Registries.ITEM.containsId(mcId)) {
            Item item = Registries.ITEM.get(mcId);
            if (item != Items.AIR) return item;
        }
        Identifier mcKey = Identifier.tryParse("minecraft:" + key);
        if (mcKey != null && Registries.ITEM.containsId(mcKey)) {
            Item item = Registries.ITEM.get(mcKey);
            if (item != Items.AIR) return item;
        }

        // 2. Modpack fallback: exact path match or localized display name match across ALL namespaces!
        Item partialMatch = null;
        String lowerTrim = trimmed.toLowerCase();
        for (Item candidate : Registries.ITEM) {
            if (candidate == Items.AIR) continue;
            Identifier cid = Registries.ITEM.getId(candidate);
            if (cid.getPath().equals(key) || cid.getPath().equals(mapped)) return candidate;
            String locName = candidate.getName().getString().toLowerCase();
            if (locName.equals(lowerTrim)) return candidate;
            if (partialMatch == null && (locName.contains(lowerTrim) || cid.getPath().contains(key))) {
                partialMatch = candidate;
            }
        }
        if (partialMatch != null) return partialMatch;

        // 3. Dedicated-server Chinese translation fallback (scans installed mod zh_cn.json once)
        ensureZhLangIndex();
        if (zhModItemIndex != null) {
            Identifier exactId = zhModItemIndex.get(lowerTrim);
            if (exactId != null && Registries.ITEM.containsId(exactId)) {
                Item it = Registries.ITEM.get(exactId);
                if (it != Items.AIR) return it;
            }
            for (Map.Entry<String, Identifier> en : zhModItemIndex.entrySet()) {
                if (en.getKey().contains(lowerTrim) && Registries.ITEM.containsId(en.getValue())) {
                    Item it = Registries.ITEM.get(en.getValue());
                    if (it != Items.AIR) return it;
                }
            }
        }
        return null;
    }

    /** Resolve a free-text block name (中/英/modid:block_id, e.g. "create:hand_crank" / "手摇曲柄" / "摇杆") to a Block, or null. */
    public static Block resolveBlock(String name) {
        if (name == null || name.isBlank()) return null;
        String trimmed = name.trim();
        if (trimmed.contains(":")) {
            Identifier id = Identifier.tryParse(trimmed.toLowerCase());
            if (id != null && Registries.BLOCK.containsId(id)) {
                Block b = Registries.BLOCK.get(id);
                if (b != Blocks.AIR) return b;
            }
        }
        String key = trimmed.toLowerCase().replace(' ', '_').replace('-', '_').replace("minecraft:", "");
        if ("摇杆".equals(trimmed) || "曲柄".equals(trimmed) || "手摇曲柄".equals(trimmed) || "crank".equals(key)) {
            for (Block b : Registries.BLOCK) {
                String p = Registries.BLOCK.getId(b).getPath();
                if (p.contains("hand_crank") || p.contains("crank")) return b;
            }
            return Blocks.LEVER;
        }
        if ("拉杆".equals(trimmed) || "开关".equals(trimmed)) return Blocks.LEVER;

        Identifier mcId = Identifier.tryParse("minecraft:" + key);
        if (mcId != null && Registries.BLOCK.containsId(mcId)) {
            Block b = Registries.BLOCK.get(mcId);
            if (b != Blocks.AIR) return b;
        }
        Block partial = null;
        String lower = trimmed.toLowerCase();
        for (Block b : Registries.BLOCK) {
            if (b == Blocks.AIR) continue;
            Identifier bid = Registries.BLOCK.getId(b);
            if (bid.getPath().equals(key)) return b;
            String loc = b.getName().getString().toLowerCase();
            if (loc.equals(lower)) return b;
            if (partial == null && (loc.contains(lower) || bid.getPath().contains(key))) partial = b;
        }
        if (partial != null) return partial;

        ensureZhLangIndex();
        if (zhModBlockIndex != null) {
            Identifier exactId = zhModBlockIndex.get(lower);
            if (exactId != null && Registries.BLOCK.containsId(exactId)) {
                Block b = Registries.BLOCK.get(exactId);
                if (b != Blocks.AIR) return b;
            }
            for (Map.Entry<String, Identifier> en : zhModBlockIndex.entrySet()) {
                if (en.getKey().contains(lower) && Registries.BLOCK.containsId(en.getValue())) {
                    Block b = Registries.BLOCK.get(en.getValue());
                    if (b != Blocks.AIR) return b;
                }
            }
        }
        return null;
    }

    public static String displayName(Item item) {
        if (item == null) return "未知物品";
        String n = item.getName().getString();
        return (n == null || n.isBlank()) ? path(item) : n;
    }

    private static String path(Item item) {
        return Registries.ITEM.getId(item).getPath();
    }
}
