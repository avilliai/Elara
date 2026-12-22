package xyz.apollodorus.elara.entity.work;

import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.AbstractCookingRecipe;
import net.minecraft.recipe.Recipe;
import net.minecraft.recipe.RecipeManager;
import net.minecraft.recipe.RecipeType;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.*;

/** 1.20.1 Physical Furnace / Blast Furnace / Smoker Knowledge Helper. */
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

    private static volatile RecipeManager cachedManager;
    private static volatile Map<Item, List<AbstractCookingRecipe>> bySmeltOutput;

    public static boolean isSmeltableResult(Item item) {
        if (item == null) return false;
        if (RAW_SOURCES.containsKey(item)) return true;
        if (bySmeltOutput != null && bySmeltOutput.containsKey(item)) return true;
        String name = Registries.ITEM.getId(item).getPath();
        return name.endsWith("_ingot") || name.startsWith("cooked_");
    }

    public static Item getRawSourceFor(Item item) {
        if (item == null) return null;
        Item known = RAW_SOURCES.get(item);
        if (known != null) return known;
        if (bySmeltOutput != null) {
            List<AbstractCookingRecipe> list = bySmeltOutput.get(item);
            if (list != null && !list.isEmpty()) {
                var ings = list.get(0).getIngredients();
                if (!ings.isEmpty()) {
                    ItemStack[] ms = ings.get(0).getMatchingStacks();
                    if (ms.length > 0 && !ms[0].isEmpty()) return ms[0].getItem();
                }
            }
        }
        String name = Registries.ITEM.getId(item).getPath();
        if (name.contains("iron")) return Items.RAW_IRON;
        if (name.contains("gold")) return Items.RAW_GOLD;
        if (name.contains("copper")) return Items.RAW_COPPER;
        return null;
    }

    public static void ensureSmeltCache(RecipeManager rm, ServerWorld sw) {
        if (bySmeltOutput != null && cachedManager == rm) return;
        Map<Item, List<AbstractCookingRecipe>> map = new HashMap<>();
        DynamicRegistryManager reg = sw.getRegistryManager();
        for (Recipe<?> r : rm.values()) {
            if (r instanceof AbstractCookingRecipe acr
                    && (acr.getType() == RecipeType.SMELTING || acr.getType() == RecipeType.BLASTING || acr.getType() == RecipeType.SMOKING)) {
                try {
                    ItemStack outStack = acr.getOutput(reg);
                    if (outStack != null && !outStack.isEmpty()) {
                        map.computeIfAbsent(outStack.getItem(), k -> new ArrayList<>()).add(acr);
                    }
                } catch (Throwable ignored) {}
            }
        }
        for (List<AbstractCookingRecipe> list : map.values()) list.sort(Comparator.comparingInt(SmeltUtil::smeltRecipePriority));
        bySmeltOutput = map;
        cachedManager = rm;
    }

    private static int smeltRecipePriority(AbstractCookingRecipe acr) {
        int typeBias = (acr.getType() == RecipeType.SMELTING) ? 0 : (acr.getType() == RecipeType.BLASTING ? 15 : 18);
        var ings = acr.getIngredients();
        if (ings.isEmpty() || ings.get(0).getMatchingStacks().length == 0) return typeBias + 10;
        String p = Registries.ITEM.getId(ings.get(0).getMatchingStacks()[0].getItem()).getPath();
        if (p.startsWith("raw_")) return typeBias;
        if (p.endsWith("_ore")) return typeBias + 2;
        if (p.contains("helmet") || p.contains("chestplate") || p.contains("leggings") || p.contains("boots")
                || p.contains("sword") || p.contains("pickaxe") || p.contains("axe")) return typeBias + 50;
        return typeBias + 5;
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

    public static Block requiredStationFor(ServerWorld sw, Item targetItem) {
        List<AbstractCookingRecipe> list = findSmeltRecipes(sw, targetItem);
        boolean hasSmelt = false, hasBlast = false, hasSmoke = false;
        for (AbstractCookingRecipe r : list) {
            if (r.getType() == RecipeType.SMELTING) hasSmelt = true;
            else if (r.getType() == RecipeType.BLASTING) hasBlast = true;
            else if (r.getType() == RecipeType.SMOKING) hasSmoke = true;
        }
        if (hasSmelt) return Blocks.FURNACE;
        if (hasBlast) return Blocks.BLAST_FURNACE;
        if (hasSmoke) return Blocks.SMOKER;
        return Blocks.FURNACE;
    }

    public static Item findAnySmeltableOutputInInventory(ServerWorld sw, ElaraEntity elara) {
        MinecraftServer server = sw.getServer();
        if (server == null || elara == null) return null;
        ensureSmeltCache(server.getRecipeManager(), sw);
        if (bySmeltOutput == null || bySmeltOutput.isEmpty()) return null;
        SimpleInventory inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty() || s.isDamageable()) continue;
            if (s.isIn(ItemTags.LOGS) || s.isIn(ItemTags.PLANKS)) continue;
            SimpleInventory one = new SimpleInventory(s);
            for (var en : bySmeltOutput.entrySet()) {
                for (AbstractCookingRecipe r : en.getValue()) {
                    if (r.matches(one, sw)) return en.getKey();
                }
            }
        }
        return null;
    }

    public static int countMatchingRawInput(ServerWorld sw, ElaraEntity elara, Item targetItem) {
        List<AbstractCookingRecipe> recipes = findSmeltRecipes(sw, targetItem);
        if (recipes.isEmpty()) return 0;
        SimpleInventory inv = elara.getInventory();
        int total = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && matchesSafeRawInput(sw, recipes, s)) total += s.getCount();
        }
        return total;
    }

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
        if (s.isDamageable()) return false;
        SimpleInventory in = new SimpleInventory(s);
        for (AbstractCookingRecipe r : recipes) if (r.matches(in, sw)) return true;
        return false;
    }

    public static BlockPos findNearestFurnace(ServerWorld sw, BlockPos center, int radius, Item targetOutput) {
        List<AbstractCookingRecipe> recipes = findSmeltRecipes(sw, targetOutput);
        boolean allowFurnace = false, allowBlast = false, allowSmoker = false;
        for (AbstractCookingRecipe r : recipes) {
            if (r.getType() == RecipeType.SMELTING) allowFurnace = true;
            else if (r.getType() == RecipeType.BLASTING) allowBlast = true;
            else if (r.getType() == RecipeType.SMOKING) allowSmoker = true;
        }
        if (!allowFurnace && !allowBlast && !allowSmoker) {
            allowFurnace = true;
            allowBlast = targetOutput == Items.IRON_INGOT || targetOutput == Items.GOLD_INGOT || targetOutput == Items.COPPER_INGOT;
            allowSmoker = targetOutput != null && Registries.ITEM.getId(targetOutput).getPath().startsWith("cooked_");
        }
        final boolean fOk = allowFurnace, bOk = allowBlast, sOk = allowSmoker;
        return WorkUtil.findNearestBlock(sw, center, radius, st -> {
            Block b = st.getBlock();
            return (fOk && b == Blocks.FURNACE) || (bOk && b == Blocks.BLAST_FURNACE) || (sOk && b == Blocks.SMOKER);
        }, null);
    }

    public static BlockPos ensurePlacedFurnace(ServerWorld sw, ElaraEntity elara, Item targetOutput) {
        BlockPos existing = findNearestFurnace(sw, elara.getBlockPos(), 14, targetOutput);
        if (existing != null) return existing;
        Block reqBlock = requiredStationFor(sw, targetOutput);
        Item reqItem = reqBlock.asItem();
        if (elara.countItem(reqItem) == 0) {
            if (reqBlock == Blocks.FURNACE && elara.countItem(Items.BLAST_FURNACE) > 0
                    && findSmeltRecipes(sw, targetOutput).stream().anyMatch(r -> r.getType() == RecipeType.BLASTING)) {
                reqBlock = Blocks.BLAST_FURNACE; reqItem = Items.BLAST_FURNACE;
            } else if (reqBlock == Blocks.FURNACE && elara.countItem(Items.SMOKER) > 0
                    && findSmeltRecipes(sw, targetOutput).stream().anyMatch(r -> r.getType() == RecipeType.SMOKING)) {
                reqBlock = Blocks.SMOKER; reqItem = Items.SMOKER;
            } else {
                if (!CraftUtil.craft(elara, reqItem, 1).ok()) return null;
                SpeechBus.speak(elara, "顺手搓了个「" + WorkUtil.displayName(reqItem) + "」，放在这儿烧东西咯~");
            }
        }
        return CraftUtil.placeUtilityBlockNearby(sw, elara, reqBlock, reqItem);
    }

    public static int estimateFuelSmeltCapacity(ElaraEntity elara, boolean reserveWoodForStick) {
        SimpleInventory inv = elara.getInventory();
        int cap = 0, woodPlankEquiv = 0;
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
        if (reserveWoodForStick && elara.countItem(Items.STICK) < 2) woodPlankEquiv = Math.max(0, woodPlankEquiv - 2);
        return cap + (woodPlankEquiv * 3) / 2;
    }

    public static int findBestFuelSlot(ElaraEntity elara, boolean reserveWoodForStick) {
        SimpleInventory inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) continue;
            Item it = s.getItem();
            if (it == Items.COAL || it == Items.CHARCOAL || it == Items.COAL_BLOCK || it == Items.BLAZE_ROD) return i;
        }
        if (CraftUtil.countLogs(elara) > 0 && CraftUtil.countPlanks(elara) < 4) CraftUtil.craftAnyPlanks(elara, 4);
        int minKeepPlanks = (reserveWoodForStick && elara.countItem(Items.STICK) < 2) ? 2 : 0;
        if (CraftUtil.countPlanks(elara) > minKeepPlanks) {
            for (int i = 0; i < inv.size(); i++) {
                ItemStack s = inv.getStack(i);
                if (!s.isEmpty() && s.isIn(ItemTags.PLANKS)) return i;
            }
        }
        return -1;
    }

    public static int countOutputInFurnace(ServerWorld sw, BlockPos furnacePos, Item targetItem) {
        if (furnacePos != null && sw.getBlockEntity(furnacePos) instanceof AbstractFurnaceBlockEntity be) {
            ItemStack out = be.getStack(2);
            if (!out.isEmpty() && out.isOf(targetItem)) return out.getCount();
        }
        return 0;
    }

    public static boolean trySmeltInInventory(ElaraEntity elara, Item targetItem) { return startPhysicalSmelt(elara, targetItem, 3, null).ok(); }
    public static SmeltResult smeltItem(ElaraEntity elara, Item targetItem, int count) { return startPhysicalSmelt(elara, targetItem, count, null); }

    public static SmeltResult startPhysicalSmelt(ElaraEntity elara, Item targetItem, int neededCount, Item craftAfter) {
        if (!(elara.getWorld() instanceof ServerWorld sw)) return new SmeltResult(false, 0, "世界不可用");
        if (findRawInputSlot(sw, elara.getInventory(), targetItem) < 0) return new SmeltResult(false, 0, "缺少熔炼原料");
        boolean reserveStick = craftAfter != null;
        BlockPos existingF = findNearestFurnace(sw, elara.getBlockPos(), 14, targetOutput(targetItem));
        boolean furnaceHasFuel = existingF != null && sw.getBlockEntity(existingF) instanceof AbstractFurnaceBlockEntity be
            && (!be.getStack(1).isEmpty() || sw.getBlockState(existingF).getOrEmpty(net.minecraft.state.property.Properties.LIT).orElse(false));
        if (!furnaceHasFuel && estimateFuelSmeltCapacity(elara, reserveStick) <= 0) return new SmeltResult(false, 0, "缺少燃料(煤炭/木炭/木板)");
        BlockPos fPos = ensurePlacedFurnace(sw, elara, targetItem);
        if (fPos == null) return new SmeltResult(false, 0, "缺少「" + WorkUtil.displayName(requiredStationFor(sw, targetItem).asItem()) + "」");
        elara.setActiveSmeltJob(new xyz.apollodorus.elara.entity.goal.SmeltInFurnaceGoal.SmeltJob(fPos, targetItem, Math.max(1, neededCount), craftAfter));
        return new SmeltResult(true, neededCount, null);
    }

    private static Item targetOutput(Item it) { return it; }
}
