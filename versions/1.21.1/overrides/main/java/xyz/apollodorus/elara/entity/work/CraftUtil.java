package xyz.apollodorus.elara.entity.work;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.CraftingRecipe;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.Recipe;
import net.minecraft.recipe.RecipeEntry;
import net.minecraft.recipe.RecipeManager;
import net.minecraft.recipe.ShapedRecipe;
import net.minecraft.recipe.ShapelessRecipe;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Hand;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.*;

/** 1.21.1 Universal Modpack-Ready Multi-Recipe Recursive Crafting Engine. */
public final class CraftUtil {
    private CraftUtil() {}

    public record Result(boolean ok, int crafted, String missing) {}

    private static volatile RecipeManager cachedManager;
    private static volatile Map<Item, List<CraftingRecipe>> byOutput;
    private static volatile List<Item> cachedPlankOutputs = List.of();

    private static final class Ctx {
        World world;
        RegistryWrapper.WrapperLookup reg;
        final Set<Item> inProgress = new HashSet<>();
        String missing;
        int maxDepth;
    }

    public static List<Item> getMissingRawMaterials(ElaraEntity elara, Item target) {
        List<Item> missing = new ArrayList<>();
        if (target == null || elara == null) return missing;
        World world = elara.getWorld();
        MinecraftServer server = world.getServer();
        if (server == null) return missing;
        ensureCache(server.getRecipeManager(), world);

        List<CraftingRecipe> recipes = byOutput.get(target);
        if (recipes != null && !recipes.isEmpty()) {
            CraftingRecipe recipe = recipes.get(0);
            for (Ingredient ing : recipe.getIngredients()) {
                if (ing == null || ing.isEmpty()) continue;
                if (findMatch(elara.getInventory(), ing) >= 0) continue;
                ItemStack[] matches = ing.getMatchingStacks();
                if (matches.length > 0 && !matches[0].isEmpty()) missing.add(matches[0].getItem());
            }
        }
        return missing;
    }

    public static int craftAnyPlanks(ElaraEntity elara, int minPlanks) {
        int cur = countPlanks(elara);
        if (cur >= minPlanks) return cur;
        World world = elara.getWorld();
        MinecraftServer server = world.getServer();
        if (server != null) ensureCache(server.getRecipeManager(), world);

        for (Item plank : cachedPlankOutputs) {
            if (countPlanks(elara) >= minPlanks) break;
            if (!hasAnyDirectRecipeInput(elara.getInventory(), plank)) continue;
            craftInternal(elara, plank, minPlanks - countPlanks(elara));
        }
        return countPlanks(elara);
    }

    public static boolean ensureSticks(ElaraEntity elara, int minSticks) {
        if (elara.countItem(Items.STICK) >= minSticks) return true;
        int need = minSticks - elara.countItem(Items.STICK);
        craftAnyPlanks(elara, Math.max(2, (need + 1) / 2));
        craft(elara, Items.STICK, need);
        return elara.countItem(Items.STICK) >= minSticks;
    }

    public static int countPlanks(ElaraEntity elara) {
        SimpleInventory inv = elara.getInventory();
        int n = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && s.isIn(ItemTags.PLANKS)) n += s.getCount();
        }
        return n;
    }

    public static int countLogs(ElaraEntity elara) {
        SimpleInventory inv = elara.getInventory();
        int n = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && s.isIn(ItemTags.LOGS)) n += s.getCount();
        }
        return n;
    }

    public static int countStoneCraftingMaterials(ElaraEntity elara) {
        SimpleInventory inv = elara.getInventory();
        int n = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && (s.isIn(ItemTags.STONE_CRAFTING_MATERIALS) || s.isIn(ItemTags.STONE_TOOL_MATERIALS)
                    || s.isOf(Items.COBBLESTONE) || s.isOf(Items.COBBLED_DEEPSLATE) || s.isOf(Items.BLACKSTONE))) {
                n += s.getCount();
            }
        }
        return n;
    }

    public static void ensureNearbyCraftingTableIfPossible(ElaraEntity elara) {
        if (!(elara.getWorld() instanceof ServerWorld sw)) return;
        BlockPos existing = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 10, st -> st.isOf(Blocks.CRAFTING_TABLE), null);
        if (existing != null) return;

        if (elara.countItem(Items.CRAFTING_TABLE) == 0) {
            if (countPlanks(elara) < 4 && countLogs(elara) > 0) craftAnyPlanks(elara, 4);
            if (countPlanks(elara) >= 4) craftInternal(elara, Items.CRAFTING_TABLE, 1);
        }
        if (elara.countItem(Items.CRAFTING_TABLE) > 0) {
            placeUtilityBlockNearby(sw, elara, Blocks.CRAFTING_TABLE, Items.CRAFTING_TABLE);
        }
    }

    public static BlockPos placeUtilityBlockNearby(ServerWorld sw, ElaraEntity elara, Block block, Item consumeItem) {
        BlockPos center = elara.getBlockPos();
        for (int r = 1; r <= 4; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    for (int dy = -1; dy <= 2; dy++) {
                        BlockPos pos = center.add(dx, dy, dz);
                        BlockState cur = sw.getBlockState(pos);
                        BlockState below = sw.getBlockState(pos.down());
                        if (!(cur.isAir() || cur.isReplaceable())) continue;
                        if (!below.isSolidBlock(sw, pos.down())
                                && !below.isSideSolidFullSquare(sw, pos.down(), net.minecraft.util.math.Direction.UP)) {
                            continue;
                        }
                        if (!sw.getOtherEntities(null, new Box(pos)).isEmpty()) continue;

                        if (consumeItem != null && !consumeOneItem(elara.getInventory(), consumeItem)) return null;
                        BlockState placed = block.getDefaultState();
                        sw.setBlockState(pos, placed, Block.NOTIFY_ALL);
                        var snd = placed.getSoundGroup();
                        sw.playSound(null, pos, snd.getPlaceSound(), SoundCategory.BLOCKS, 0.9f, snd.getPitch());
                        elara.swingHand(Hand.MAIN_HAND);
                        return pos.toImmutable();
                    }
                }
            }
        }
        return null;
    }

    private static boolean consumeOneItem(SimpleInventory inv, Item item) {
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

    public static Result craft(ElaraEntity elara, Item out, int count) {
        if (out == null) return new Result(false, 0, null);
        if (out != Items.CRAFTING_TABLE && !(out instanceof BlockItem bi && isPlank(bi.getBlock())) && out != Items.STICK && out != Items.TORCH) {
            ensureNearbyCraftingTableIfPossible(elara);
        }
        return craftInternal(elara, out, count);
    }

    private static boolean isPlank(Block b) {
        return b.getDefaultState().isIn(net.minecraft.registry.tag.BlockTags.PLANKS);
    }

    private static Result craftInternal(ElaraEntity elara, Item out, int count) {
        if (count <= 0) count = 1;
        World world = elara.getWorld();
        MinecraftServer server = world.getServer();
        if (server == null) return new Result(false, 0, null);
        ensureCache(server.getRecipeManager(), world);

        SimpleInventory inv = elara.getInventory();
        List<ItemStack> full = snapshot(inv);
        Ctx ctx = new Ctx();
        ctx.world = world;
        ctx.reg = world.getRegistryManager();
        ctx.maxDepth = Math.max(2, ConfigManager.get().behavior.craftMaxDepth);

        int have0 = count(inv, out);
        int guard = 0;
        while (count(inv, out) - have0 < count && guard++ < 256) {
            if (!craftBatch(inv, out, 0, ctx)) break;
        }
        int made = count(inv, out) - have0;
        if (made <= 0) {
            restore(inv, full);
            return new Result(false, 0, ctx.missing);
        }
        elara.swingHand(Hand.MAIN_HAND);
        return new Result(true, made, made < count ? ctx.missing : null);
    }

    private static boolean craftBatch(SimpleInventory inv, Item out, int depth, Ctx ctx) {
        List<CraftingRecipe> candidates = byOutput == null ? null : byOutput.get(out);
        if (candidates == null || candidates.isEmpty()) {
            ctx.missing = WorkUtil.displayName(out);
            return false;
        }
        boolean added = ctx.inProgress.add(out);
        try {
            for (CraftingRecipe recipe : candidates) {
                List<ItemStack> batchSnap = snapshot(inv);
                CraftingRecipeInput input = buildRealInputAndConsume(inv, recipe, depth, ctx);
                if (input == null) {
                    restore(inv, batchSnap);
                    continue;
                }
                if (!(recipe instanceof ShapedRecipe) && !(recipe instanceof ShapelessRecipe)) {
                    try {
                        if (!recipe.matches(input, ctx.world)) {
                            restore(inv, batchSnap);
                            continue;
                        }
                    } catch (Throwable t) {
                        restore(inv, batchSnap);
                        continue;
                    }
                }
                ItemStack result;
                try {
                    result = recipe.craft(input, ctx.reg);
                } catch (Throwable e) {
                    restore(inv, batchSnap);
                    continue;
                }
                if (result == null || result.isEmpty()) {
                    restore(inv, batchSnap);
                    continue;
                }
                try {
                    DefaultedList<ItemStack> remainders = recipe.getRemainder(input);
                    if (remainders != null) {
                        for (ItemStack rem : remainders) {
                            if (rem != null && !rem.isEmpty()) inv.addStack(rem.copy());
                        }
                    }
                } catch (Throwable ignored) {}
                inv.addStack(result.copy());
                return true;
            }
            return false;
        } finally {
            if (added) ctx.inProgress.remove(out);
        }
    }

    private static CraftingRecipeInput buildRealInputAndConsume(SimpleInventory inv, CraftingRecipe recipe, int depth, Ctx ctx) {
        if (recipe instanceof ShapedRecipe shaped) {
            int w = Math.max(1, shaped.getWidth());
            int h = Math.max(1, shaped.getHeight());
            DefaultedList<Ingredient> slots = shaped.getIngredients();
            if (slots.isEmpty()) return null;

            List<ItemStack> grid = new ArrayList<>(w * h);
            boolean hasAny = false;
            for (int i = 0; i < w * h; i++) {
                Ingredient ing = i < slots.size() ? slots.get(i) : Ingredient.EMPTY;
                if (ing == null || ing.isEmpty()) {
                    grid.add(ItemStack.EMPTY);
                    continue;
                }
                ItemStack taken = takeOrSubCraftOne(inv, ing, depth, ctx);
                if (taken.isEmpty()) return null;
                grid.add(taken);
                hasAny = true;
            }
            return hasAny ? CraftingRecipeInput.create(w, h, grid) : null;
        }

        DefaultedList<Ingredient> ings = recipe.getIngredients();
        if (ings == null || ings.isEmpty()) return null;
        List<ItemStack> consumed = new ArrayList<>();
        for (Ingredient ing : ings) {
            if (ing == null || ing.isEmpty()) continue;
            ItemStack taken = takeOrSubCraftOne(inv, ing, depth, ctx);
            if (taken.isEmpty()) return null;
            consumed.add(taken);
        }
        if (consumed.isEmpty()) return null;

        int side = consumed.size() <= 4 ? 2 : 3;
        int totalSlots = side * side;
        List<ItemStack> grid = new ArrayList<>(totalSlots);
        for (int i = 0; i < totalSlots; i++) {
            grid.add(i < consumed.size() ? consumed.get(i) : ItemStack.EMPTY);
        }
        return CraftingRecipeInput.create(side, side, grid);
    }

    private static ItemStack takeOrSubCraftOne(SimpleInventory inv, Ingredient ing, int depth, Ctx ctx) {
        int slot = findMatch(inv, ing);
        if (slot < 0) {
            if (depth >= ctx.maxDepth || !subCraft(inv, ing, depth + 1, ctx)) {
                if (ctx.missing == null) ctx.missing = representativeName(ing);
                return ItemStack.EMPTY;
            }
            slot = findMatch(inv, ing);
            if (slot < 0) return ItemStack.EMPTY;
        }
        ItemStack s = inv.getStack(slot);
        ItemStack one = s.copyWithCount(1);
        s.decrement(1);
        if (s.isEmpty()) inv.setStack(slot, ItemStack.EMPTY);
        return one;
    }

    private static boolean subCraft(SimpleInventory inv, Ingredient ing, int depth, Ctx ctx) {
        List<Item> readyNow = new ArrayList<>();
        List<Item> deepCands = new ArrayList<>();
        int seen = 0;
        for (Item cand : matchingItems(ing)) {
            if (seen++ >= 256) break;
            if (ctx.inProgress.contains(cand)) continue;
            if (byOutput == null || !byOutput.containsKey(cand)) continue;
            if (hasAnyDirectRecipeInput(inv, cand)) readyNow.add(cand);
            else if (deepCands.size() < 48) deepCands.add(cand);
        }
        for (Item cand : readyNow) if (craftBatch(inv, cand, depth, ctx)) return true;
        for (Item cand : deepCands) if (craftBatch(inv, cand, depth, ctx)) return true;
        return false;
    }

    private static boolean hasAnyDirectRecipeInput(SimpleInventory inv, Item item) {
        List<CraftingRecipe> recipes = byOutput == null ? null : byOutput.get(item);
        if (recipes == null || recipes.isEmpty()) return false;
        for (CraftingRecipe r : recipes) {
            DefaultedList<Ingredient> ings = r.getIngredients();
            if (ings.isEmpty()) continue;
            for (Ingredient ing : ings) {
                if (ing != null && !ing.isEmpty() && findMatch(inv, ing) >= 0) return true;
            }
        }
        return false;
    }

    public static void ensureCache(RecipeManager rm, World world) {
        if (byOutput != null && cachedManager == rm) return;
        Map<Item, List<CraftingRecipe>> map = new HashMap<>();
        Set<Item> planks = new HashSet<>();
        RegistryWrapper.WrapperLookup reg = world.getRegistryManager();

        for (RecipeEntry<?> entry : rm.values()) {
            Recipe<?> r = entry.value();
            if (!(r instanceof CraftingRecipe cr)) continue;
            if (cr.getIngredients().isEmpty()) continue;

            ItemStack out = cr.getResult(reg);
            if (out == null || out.isEmpty() || out.getItem() == Items.AIR) continue;
            Item outItem = out.getItem();
            map.computeIfAbsent(outItem, k -> new ArrayList<>()).add(cr);
            if (out.isIn(ItemTags.PLANKS)) planks.add(outItem);
        }
        for (List<CraftingRecipe> list : map.values()) {
            list.sort(Comparator.comparingInt(CraftUtil::recipePriorityScore));
        }
        byOutput = map;
        cachedPlankOutputs = new ArrayList<>(planks);
        cachedManager = rm;
    }

    private static int recipePriorityScore(CraftingRecipe cr) {
        DefaultedList<Ingredient> ings = cr.getIngredients();
        int score = ings.size();
        if (!(cr instanceof ShapedRecipe) && !(cr instanceof ShapelessRecipe)) score += 5;
        if (ings.size() == 1 && representativeId(ings.get(0)).endsWith("_block")) score += 50;
        for (Ingredient ing : ings) {
            if (representativeId(ing).contains("bamboo")) score += 20;
        }
        return score;
    }

    private static String representativeId(Ingredient ing) {
        ItemStack[] ms = ing.getMatchingStacks();
        return (ms.length == 0 || ms[0].isEmpty()) ? "" : Registries.ITEM.getId(ms[0].getItem()).getPath();
    }

    private static int count(SimpleInventory inv, Item item) {
        int n = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && s.isOf(item)) n += s.getCount();
        }
        return n;
    }

    private static int findMatch(SimpleInventory inv, Ingredient ing) {
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && s.getCount() > 0 && ing.test(s)) return i;
        }
        return -1;
    }

    private static List<Item> matchingItems(Ingredient ing) {
        List<Item> out = new ArrayList<>();
        Set<Item> seen = new HashSet<>();
        for (ItemStack st : ing.getMatchingStacks()) {
            if (!st.isEmpty() && seen.add(st.getItem())) out.add(st.getItem());
        }
        return out;
    }

    private static String representativeName(Ingredient ing) {
        ItemStack[] ms = ing.getMatchingStacks();
        return (ms.length == 0 || ms[0].isEmpty()) ? "材料" : WorkUtil.displayName(ms[0].getItem());
    }

    private static List<ItemStack> snapshot(SimpleInventory inv) {
        List<ItemStack> snap = new ArrayList<>(inv.size());
        for (int i = 0; i < inv.size(); i++) snap.add(inv.getStack(i).copy());
        return snap;
    }

    private static void restore(SimpleInventory inv, List<ItemStack> snap) {
        for (int i = 0; i < inv.size() && i < snap.size(); i++) inv.setStack(i, snap.get(i).copy());
    }
}
