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
import net.minecraft.recipe.ServerRecipeManager;
import net.minecraft.recipe.ShapedRecipe;
import net.minecraft.recipe.ShapelessRecipe;
import net.minecraft.recipe.display.RecipeDisplay;
import net.minecraft.recipe.display.SlotDisplayContexts;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Hand;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.context.ContextParameterMap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Universal Modpack-Ready Multi-Recipe Recursive Crafting Engine:
 * <ul>
 *   <li>Indexes <b>all</b> vanilla and modded {@link CraftingRecipe}s (Shaped, Shapeless, AND custom modded subclasses
 *       via {@link Recipe#getDisplays()} + craft probe).</li>
 *   <li>Constructs a <b>real {@link CraftingRecipeInput}</b> with the exact consumed {@link ItemStack}s (preserving
 *       DataComponents/NBT) and returns all {@link CraftingRecipe#getRecipeRemainders(CraftingRecipeInput)}
 *       (empty buckets, glass bottles, damaged knives/hammers from Farmer's Delight / GregTech / Create)!</li>
 *   <li>Supports ANY vanilla or modded wood species ({@code #minecraft:logs -> #minecraft:planks}) and prioritizes
 *       large-Tag candidates whose materials are already in Elara's backpack.</li>
 *   <li>Physically places a {@link Blocks#CRAFTING_TABLE} nearby when crafting 3x3 items if none is within 10 blocks.</li>
 * </ul>
 */
public final class CraftUtil {
    private CraftUtil() {}

    public record Result(boolean ok, int crafted, String missing) {}

    private static volatile ServerRecipeManager cachedManager;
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
        World world = elara.getEntityWorld();
        MinecraftServer server = world.getServer();
        if (server == null) return missing;
        ensureCache(server.getRecipeManager(), world);

        List<CraftingRecipe> recipes = byOutput.get(target);
        if (recipes != null && !recipes.isEmpty()) {
            CraftingRecipe recipe = recipes.get(0);
            for (Ingredient ing : recipe.getIngredientPlacement().getIngredients()) {
                if (ing == null || ing.isEmpty()) continue;
                if (findMatch(elara.getInventory(), ing) >= 0) continue;
                List<RegistryEntry<Item>> items = ing.getMatchingItems().toList();
                if (!items.isEmpty()) missing.add(items.get(0).value());
            }
        }
        return missing;
    }

    /** Converts logs of ANY vanilla or modded species in Elara's inventory into planks until she has at least {@code minPlanks}. */
    public static int craftAnyPlanks(ElaraEntity elara, int minPlanks) {
        int cur = countPlanks(elara);
        if (cur >= minPlanks) return cur;
        World world = elara.getEntityWorld();
        MinecraftServer server = world.getServer();
        if (server != null) ensureCache(server.getRecipeManager(), world);

        // Try all dynamically discovered plank outputs (vanilla + modded woods like Biomes O' Plenty / Twilight Forest!)
        for (Item plank : cachedPlankOutputs) {
            if (countPlanks(elara) >= minPlanks) break;
            if (!hasAnyDirectRecipeInput(elara.getInventory(), plank)) continue;
            craftInternal(elara, plank, minPlanks - countPlanks(elara));
        }
        return countPlanks(elara);
    }

    /** Ensures Elara has at least {@code minSticks} sticks, converting any vanilla/modded logs -> planks -> sticks automatically. */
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

    /** Ensures a physical Crafting Table exists within 10 blocks when making 3x3 items (crafts &amp; places one if she has wood!). */
    public static void ensureNearbyCraftingTableIfPossible(ElaraEntity elara) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return;
        BlockPos existing = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 10, st -> st.isOf(Blocks.CRAFTING_TABLE), null);
        if (existing != null) return;

        if (elara.countItem(Items.CRAFTING_TABLE) == 0) {
            if (countPlanks(elara) < 4 && countLogs(elara) > 0) craftAnyPlanks(elara, 4);
            if (countPlanks(elara) >= 4) {
                craftInternal(elara, Items.CRAFTING_TABLE, 1);
            }
        }
        if (elara.countItem(Items.CRAFTING_TABLE) > 0) {
            placeUtilityBlockNearby(sw, elara, Blocks.CRAFTING_TABLE, Items.CRAFTING_TABLE);
        }
    }

    /** Places a utility workstation (Crafting Table / Furnace / Stonecutter / Smithing Table) on a clean solid adjacent spot. */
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

                        if (consumeItem != null && !consumeOneItem(elara.getInventory(), consumeItem)) {
                            return null;
                        }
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
        World world = elara.getEntityWorld();
        MinecraftServer server = world.getServer();
        if (server == null) return new Result(false, 0, null);
        ServerRecipeManager rm = server.getRecipeManager();
        ensureCache(rm, world);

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

    /**
     * Tries ALL candidate {@link CraftingRecipe}s producing {@code out} with real {@link CraftingRecipeInput}
     * construction, full container/tool remainder refund ({@link CraftingRecipe#getRecipeRemainders}), and clean rollback!
     */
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

                // For non-vanilla custom CraftingRecipe subclasses, double-check matches() against the real grid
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

                // Return container/tool remainders (empty buckets, bottles, damaged modded crafting hammers/knives!)
                try {
                    DefaultedList<ItemStack> remainders = recipe.getRecipeRemainders(input);
                    if (remainders != null) {
                        for (ItemStack rem : remainders) {
                            if (rem != null && !rem.isEmpty()) {
                                inv.addStack(rem.copy());
                            }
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

    /**
     * Consumes required ingredients from {@code inv} (recursively sub-crafting missing intermediates up to {@code maxDepth})
     * and constructs a real {@link CraftingRecipeInput} preserving exact grid slots &amp; item DataComponents/NBT.
     */
    private static CraftingRecipeInput buildRealInputAndConsume(SimpleInventory inv, CraftingRecipe recipe, int depth, Ctx ctx) {
        if (recipe instanceof ShapedRecipe shaped) {
            int w = Math.max(1, shaped.getWidth());
            int h = Math.max(1, shaped.getHeight());
            List<Optional<Ingredient>> slots = shaped.getIngredients();
            if (slots.isEmpty()) return null;

            List<ItemStack> grid = new ArrayList<>(w * h);
            boolean hasAny = false;
            for (int i = 0; i < w * h; i++) {
                Optional<Ingredient> opt = i < slots.size() ? slots.get(i) : Optional.empty();
                if (opt.isEmpty() || opt.get().isEmpty()) {
                    grid.add(ItemStack.EMPTY);
                    continue;
                }
                ItemStack taken = takeOrSubCraftOne(inv, opt.get(), depth, ctx);
                if (taken.isEmpty()) return null;
                grid.add(taken);
                hasAny = true;
            }
            return hasAny ? CraftingRecipeInput.create(w, h, grid) : null;
        }

        List<Ingredient> ings = recipe.getIngredientPlacement().getIngredients();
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

    /**
     * Sub-crafts one missing ingredient matching {@code ing}, scanning up to 256 tag variants and prioritizing
     * variants whose direct inputs Elara ALREADY holds in her inventory (critical for large modpack Tags!).
     */
    private static boolean subCraft(SimpleInventory inv, Ingredient ing, int depth, Ctx ctx) {
        List<Item> readyNow = new ArrayList<>();
        List<Item> deepCands = new ArrayList<>();
        int seen = 0;
        for (Item cand : matchingItems(ing)) {
            if (seen++ >= 256) break;
            if (ctx.inProgress.contains(cand)) continue;
            if (byOutput == null || !byOutput.containsKey(cand)) continue;
            if (hasAnyDirectRecipeInput(inv, cand)) {
                readyNow.add(cand);
            } else if (deepCands.size() < 48) {
                deepCands.add(cand);
            }
        }
        for (Item cand : readyNow) {
            if (craftBatch(inv, cand, depth, ctx)) return true;
        }
        for (Item cand : deepCands) {
            if (craftBatch(inv, cand, depth, ctx)) return true;
        }
        return false;
    }

    /** Fast heuristic: returns true if Elara already holds at least one direct ingredient for any recipe producing {@code item}. */
    private static boolean hasAnyDirectRecipeInput(SimpleInventory inv, Item item) {
        List<CraftingRecipe> recipes = byOutput == null ? null : byOutput.get(item);
        if (recipes == null || recipes.isEmpty()) return false;
        for (CraftingRecipe r : recipes) {
            List<Ingredient> ings = r.getIngredientPlacement().getIngredients();
            if (ings.isEmpty()) continue;
            boolean anyMatch = false;
            for (Ingredient ing : ings) {
                if (ing != null && !ing.isEmpty() && findMatch(inv, ing) >= 0) {
                    anyMatch = true;
                    break;
                }
            }
            if (anyMatch) return true;
        }
        return false;
    }

    public static void ensureCache(ServerRecipeManager rm, World world) {
        if (byOutput != null && cachedManager == rm) return;
        Map<Item, List<CraftingRecipe>> map = new HashMap<>();
        Set<Item> planks = new HashSet<>();
        RegistryWrapper.WrapperLookup reg = world.getRegistryManager();
        ContextParameterMap displayCtx = SlotDisplayContexts.createParameters(world);

        for (RecipeEntry<?> entry : rm.values()) {
            Recipe<?> r = entry.value();
            if (!(r instanceof CraftingRecipe cr)) continue;
            if (cr.getIngredientPlacement().getIngredients().isEmpty()) continue;

            Item outItem = resolveRecipeOutputItem(cr, reg, displayCtx);
            if (outItem == null || outItem == Items.AIR) continue;
            map.computeIfAbsent(outItem, k -> new ArrayList<>()).add(cr);
            if (new ItemStack(outItem).isIn(ItemTags.PLANKS)) {
                planks.add(outItem);
            }
        }
        for (Map.Entry<Item, List<CraftingRecipe>> en : map.entrySet()) {
            en.getValue().sort(Comparator.comparingInt(CraftUtil::recipePriorityScore));
        }
        byOutput = map;
        cachedPlankOutputs = new ArrayList<>(planks);
        cachedManager = rm;
    }

    private static Item resolveRecipeOutputItem(CraftingRecipe cr, RegistryWrapper.WrapperLookup reg, ContextParameterMap displayCtx) {
        // 1. 1.21.2+ RecipeDisplay API (works for Shaped, Shapeless, AND custom modded CraftingRecipe subclasses!)
        try {
            for (RecipeDisplay d : cr.getDisplays()) {
                ItemStack first = d.result().getFirst(displayCtx);
                if (first != null && !first.isEmpty()) return first.getItem();
            }
        } catch (Throwable ignored) {}

        // 2. Fallback direct craft(EMPTY) probe for standard Shaped / Shapeless
        if (cr instanceof ShapedRecipe || cr instanceof ShapelessRecipe) {
            try {
                ItemStack res = cr.craft(CraftingRecipeInput.EMPTY, reg);
                if (res != null && !res.isEmpty()) return res.getItem();
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static int recipePriorityScore(CraftingRecipe cr) {
        List<Ingredient> ings = cr.getIngredientPlacement().getIngredients();
        int score = ings.size();
        // Prefer standard Shaped/Shapeless slightly over exotic custom subclasses when both produce the same item
        if (!(cr instanceof ShapedRecipe) && !(cr instanceof ShapelessRecipe)) score += 5;
        // Deprioritize 1-ingredient storage-block unpacking (e.g. iron_block -> 9 iron_ingot) and bamboo -> stick
        if (ings.size() == 1) {
            String first = representativeId(ings.get(0));
            if (first.endsWith("_block")) score += 50;
        }
        for (Ingredient ing : ings) {
            if (representativeId(ing).contains("bamboo")) score += 20;
        }
        return score;
    }

    private static String representativeId(Ingredient ing) {
        RegistryEntry<Item> first = ing.getMatchingItems().findFirst().orElse(null);
        return first == null ? "" : Registries.ITEM.getId(first.value()).getPath();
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
        ing.getMatchingItems().forEach(e -> out.add(e.value()));
        return out;
    }

    private static String representativeName(Ingredient ing) {
        RegistryEntry<Item> first = ing.getMatchingItems().findFirst().orElse(null);
        return first == null ? "材料" : WorkUtil.displayName(first.value());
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
