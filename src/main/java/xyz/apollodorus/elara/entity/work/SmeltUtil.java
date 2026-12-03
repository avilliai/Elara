package xyz.apollodorus.elara.entity.work;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.AbstractCookingRecipe;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.RecipeEntry;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.ServerRecipeManager;
import net.minecraft.recipe.input.SingleStackRecipeInput;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Physical Furnace &amp; Smelting Knowledge Helper:
 * <ul>
 *   <li>Indexes all {@link RecipeType#SMELTING} recipes (preserving raw_iron/raw_gold priority over ore blocks).</li>
 *   <li>Finds nearby placed {@link Blocks#FURNACE} / {@link Blocks#BLAST_FURNACE} or crafts &amp; places a real Furnace block from 8 cobblestone/deepslate!</li>
 *   <li>Tracks real fuel capacity (coal, charcoal, lava, planks, logs) while reserving sticks needed for tool handles.</li>
 * </ul>
 */
public final class SmeltUtil {
    private SmeltUtil() {}

    public record SmeltResult(boolean ok, int smelted, String missing) {}

    private static final Map<Item, Item> RAW_SOURCES = Map.ofEntries(
        Map.entry(Items.IRON_INGOT, Items.RAW_IRON),
        Map.entry(Items.GOLD_INGOT, Items.RAW_GOLD),
        Map.entry(Items.COPPER_INGOT, Items.RAW_COPPER),
        Map.entry(Items.GLASS, Items.SAND),
        Map.entry(Items.CHARCOAL, Items.OAK_LOG),
        Map.entry(Items.COOKED_BEEF, Items.BEEF),
        Map.entry(Items.COOKED_PORKCHOP, Items.PORKCHOP),
        Map.entry(Items.COOKED_MUTTON, Items.MUTTON),
        Map.entry(Items.COOKED_CHICKEN, Items.CHICKEN),
        Map.entry(Items.COOKED_SALMON, Items.SALMON),
        Map.entry(Items.COOKED_COD, Items.COD),
        Map.entry(Items.SMOOTH_STONE, Items.COBBLESTONE),
        Map.entry(Items.STONE, Items.COBBLESTONE),
        Map.entry(Items.BRICK, Items.CLAY_BALL)
    );

    private static volatile ServerRecipeManager cachedManager;
    private static volatile Map<Item, List<AbstractCookingRecipe>> bySmeltOutput;

    public static boolean isSmeltableResult(Item item) {
        if (item == null) return false;
        if (RAW_SOURCES.containsKey(item)) return true;
        String name = Registries.ITEM.getId(item).getPath();
        return name.endsWith("_ingot") || name.startsWith("cooked_");
    }

    public static Item getRawSourceFor(Item item) {
        if (item == null) return null;
        Item known = RAW_SOURCES.get(item);
        if (known != null) return known;
        String name = Registries.ITEM.getId(item).getPath();
        if (name.contains("iron")) return Items.RAW_IRON;
        if (name.contains("gold")) return Items.RAW_GOLD;
        if (name.contains("copper")) return Items.RAW_COPPER;
        return null;
    }

    public static void ensureSmeltCache(ServerRecipeManager rm, ServerWorld sw) {
        if (bySmeltOutput != null && cachedManager == rm) return;
        Map<Item, List<AbstractCookingRecipe>> map = new HashMap<>();
        RegistryWrapper.WrapperLookup reg = sw.getRegistryManager();
        for (RecipeEntry<?> entry : rm.values()) {
            if (entry.value() instanceof AbstractCookingRecipe acr && acr.getType() == RecipeType.SMELTING) {
                ItemStack outStack = acr.craft(new SingleStackRecipeInput(ItemStack.EMPTY), reg);
                if (!outStack.isEmpty()) {
                    map.computeIfAbsent(outStack.getItem(), k -> new ArrayList<>()).add(acr);
                }
            }
        }
        for (List<AbstractCookingRecipe> list : map.values()) {
            list.sort(Comparator.comparingInt(SmeltUtil::smeltRecipePriority));
        }
        bySmeltOutput = map;
        cachedManager = rm;
    }

    private static int smeltRecipePriority(AbstractCookingRecipe acr) {
        RegistryEntry<Item> first = acr.ingredient().getMatchingItems().findFirst().orElse(null);
        if (first == null) return 10;
        String p = Registries.ITEM.getId(first.value()).getPath();
        if (p.startsWith("raw_")) return 0; // Prefer raw_iron over iron_ore / iron_chestplate!
        if (p.endsWith("_ore")) return 2;
        if (p.contains("helmet") || p.contains("chestplate") || p.contains("leggings") || p.contains("boots")
                || p.contains("sword") || p.contains("pickaxe") || p.contains("axe")) return 50; // Never melt armor!
        return 5;
    }

    public static List<AbstractCookingRecipe> findSmeltRecipes(ServerWorld sw, Item targetItem) {
        MinecraftServer server = sw.getServer();
        if (server == null || targetItem == null) return List.of();
        ensureSmeltCache(server.getRecipeManager(), sw);
        return bySmeltOutput != null ? bySmeltOutput.getOrDefault(targetItem, List.of()) : List.of();
    }

    public static AbstractCookingRecipe findSmeltRecipe(ServerWorld sw, Item targetItem) {
        List<AbstractCookingRecipe> list = findSmeltRecipes(sw, targetItem);
        return list.isEmpty() ? null : list.get(0);
    }

    /** Counts how many matching raw inputs Elara currently holds in her inventory for smelting {@code targetItem}. */
    public static int countMatchingRawInput(ServerWorld sw, ElaraEntity elara, Item targetItem) {
        List<AbstractCookingRecipe> recipes = findSmeltRecipes(sw, targetItem);
        if (recipes.isEmpty()) return 0;
        SimpleInventory inv = elara.getInventory();
        int total = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) continue;
            if (matchesSafeRawInput(sw, recipes, s)) total += s.getCount();
        }
        return total;
    }

    /** Finds a slot in Elara's inventory holding valid raw input (excluding tools/armor!). */
    public static int findRawInputSlot(ServerWorld sw, SimpleInventory inv, Item targetItem) {
        List<AbstractCookingRecipe> recipes = findSmeltRecipes(sw, targetItem);
        if (recipes.isEmpty()) return -1;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && matchesSafeRawInput(sw, recipes, s)) return i;
        }
        return -1;
    }

    private static boolean matchesSafeRawInput(ServerWorld sw, List<AbstractCookingRecipe> recipes, ItemStack s) {
        if (s.isDamageable()) return false; // Never melt tools/weapons/armor into nuggets!
        SingleStackRecipeInput in = new SingleStackRecipeInput(s);
        for (AbstractCookingRecipe r : recipes) {
            if (r.matches(in, sw)) return true;
        }
        return false;
    }

    /** Finds the nearest placed Furnace / Blast Furnace within {@code radius} suitable for {@code targetOutput}. */
    public static BlockPos findNearestFurnace(ServerWorld sw, BlockPos center, int radius, Item targetOutput) {
        boolean isOreMetal = targetOutput == Items.IRON_INGOT || targetOutput == Items.GOLD_INGOT || targetOutput == Items.COPPER_INGOT;
        boolean isFood = targetOutput != null && Registries.ITEM.getId(targetOutput).getPath().startsWith("cooked_");
        return WorkUtil.findNearestBlock(sw, center, radius, st -> {
            Block b = st.getBlock();
            if (b == Blocks.FURNACE) return true;
            if (isOreMetal && b == Blocks.BLAST_FURNACE) return true;
            if (isFood && b == Blocks.SMOKER) return true;
            return false;
        }, null);
    }

    /** Finds an existing nearby Furnace or crafts &amp; places a real {@link Blocks#FURNACE} on solid ground! */
    public static BlockPos ensurePlacedFurnace(ServerWorld sw, ElaraEntity elara, Item targetOutput) {
        BlockPos existing = findNearestFurnace(sw, elara.getBlockPos(), 14, targetOutput);
        if (existing != null) return existing;

        if (elara.countItem(Items.FURNACE) == 0 && elara.countItem(Items.BLAST_FURNACE) == 0) {
            if (!CraftUtil.craft(elara, Items.FURNACE, 1).ok()) {
                return null;
            }
            SpeechBus.speak(elara, "用圆石搓了个熔炉，放在这儿烧东西咯~");
        }
        Item fItem = elara.countItem(Items.FURNACE) > 0 ? Items.FURNACE : Items.BLAST_FURNACE;
        Block fBlock = fItem == Items.FURNACE ? Blocks.FURNACE : Blocks.BLAST_FURNACE;
        return CraftUtil.placeUtilityBlockNearby(sw, elara, fBlock, fItem);
    }

    /** Approximate number of items Elara can smelt with her current spare fuel (reserving 2 sticks/planks if needed for tools). */
    public static int estimateFuelSmeltCapacity(ElaraEntity elara, boolean reserveWoodForStick) {
        SimpleInventory inv = elara.getInventory();
        int cap = 0;
        int woodPlankEquiv = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) continue;
            Item it = s.getItem();
            if (it == Items.COAL || it == Items.CHARCOAL) cap += s.getCount() * 8;
            else if (it == Items.COAL_BLOCK) cap += s.getCount() * 80;
            else if (it == Items.LAVA_BUCKET) cap += s.getCount() * 100;
            else if (it == Items.BLAZE_ROD) cap += s.getCount() * 12;
            else if (s.isIn(ItemTags.LOGS_THAT_BURN)) woodPlankEquiv += s.getCount() * 4;
            else if (s.isIn(ItemTags.PLANKS)) woodPlankEquiv += s.getCount();
        }
        if (reserveWoodForStick && elara.countItem(Items.STICK) < 2) {
            woodPlankEquiv = Math.max(0, woodPlankEquiv - 2);
        }
        cap += (woodPlankEquiv * 3) / 2;
        return cap;
    }

    /** Picks the best fuel slot in Elara's inventory (prefers coal/charcoal over wood!). */
    public static int findBestFuelSlot(ElaraEntity elara, boolean reserveWoodForStick) {
        SimpleInventory inv = elara.getInventory();
        // Priority 1: Coal / Charcoal / Coal Block / Blaze Rod
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) continue;
            Item it = s.getItem();
            if (it == Items.COAL || it == Items.CHARCOAL || it == Items.COAL_BLOCK || it == Items.BLAZE_ROD) return i;
        }
        // Convert excess logs to planks before burning raw logs (1 log = 1.5 items, 4 planks = 6 items -> 4x fuel efficiency!)
        if (CraftUtil.countLogs(elara) > 0 && CraftUtil.countPlanks(elara) < 4) {
            CraftUtil.craftAnyPlanks(elara, 4);
        }
        int minKeepPlanks = (reserveWoodForStick && elara.countItem(Items.STICK) < 2) ? 2 : 0;
        if (CraftUtil.countPlanks(elara) > minKeepPlanks) {
            for (int i = 0; i < inv.size(); i++) {
                ItemStack s = inv.getStack(i);
                if (!s.isEmpty() && s.isIn(ItemTags.PLANKS)) return i;
            }
        }
        return -1;
    }

    /** Checks if a placed furnace already has active burn time or fuel in slot 1, or finished items in slot 2. */
    public static int countOutputInFurnace(ServerWorld sw, BlockPos furnacePos, Item targetItem) {
        if (furnacePos == null) return 0;
        if (sw.getBlockEntity(furnacePos) instanceof AbstractFurnaceBlockEntity be) {
            ItemStack out = be.getStack(2);
            if (!out.isEmpty() && out.isOf(targetItem)) return out.getCount();
        }
        return 0;
    }

    /** Queues a physical furnace smelting job via {@link xyz.apollodorus.elara.entity.goal.SmeltInFurnaceGoal}! */
    public static boolean trySmeltInInventory(ElaraEntity elara, Item targetItem) {
        return startPhysicalSmelt(elara, targetItem, 3, null).ok();
    }

    public static SmeltResult smeltItem(ElaraEntity elara, Item targetItem, int count) {
        return startPhysicalSmelt(elara, targetItem, count, null);
    }

    public static SmeltResult startPhysicalSmelt(ElaraEntity elara, Item targetItem, int neededCount, Item craftAfter) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return new SmeltResult(false, 0, "世界不可用");
        if (findRawInputSlot(sw, elara.getInventory(), targetItem) < 0) {
            return new SmeltResult(false, 0, "缺少熔炼原料");
        }
        boolean reserveStick = craftAfter != null;
        BlockPos existingF = findNearestFurnace(sw, elara.getBlockPos(), 14, targetItem);
        boolean furnaceHasFuel = existingF != null
            && sw.getBlockEntity(existingF) instanceof AbstractFurnaceBlockEntity be
            && (!be.getStack(1).isEmpty() || sw.getBlockState(existingF).getOrEmpty(net.minecraft.state.property.Properties.LIT).orElse(false));

        if (!furnaceHasFuel && estimateFuelSmeltCapacity(elara, reserveStick) <= 0) {
            return new SmeltResult(false, 0, "缺少燃料(煤炭/木炭/木板)");
        }
        BlockPos fPos = ensurePlacedFurnace(sw, elara, targetItem);
        if (fPos == null) {
            return new SmeltResult(false, 0, "缺少熔炉(需8块圆石/深板岩)");
        }
        elara.setActiveSmeltJob(new xyz.apollodorus.elara.entity.goal.SmeltInFurnaceGoal.SmeltJob(
            fPos, targetItem, Math.max(1, neededCount), craftAfter));
        return new SmeltResult(true, neededCount, null);
    }
}
