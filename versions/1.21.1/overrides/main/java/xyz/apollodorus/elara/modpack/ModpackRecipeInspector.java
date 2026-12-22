package xyz.apollodorus.elara.modpack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SidedInventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.Recipe;
import net.minecraft.recipe.RecipeEntry;
import net.minecraft.recipe.RecipeManager;
import net.minecraft.recipe.SmithingTransformRecipe;
import net.minecraft.recipe.StonecuttingRecipe;
import net.minecraft.recipe.input.SingleStackRecipeInput;
import net.minecraft.recipe.input.SmithingRecipeInput;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.CraftUtil;
import xyz.apollodorus.elara.entity.work.WorkUtil;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

/** 1.21.1 Universal Cross-Modpack Recipe Graph Introspector &amp; Workstation Executor. */
public final class ModpackRecipeInspector {
    private ModpackRecipeInspector() {}

    public record IngredientSlot(List<Item> alternatives, int count) {
        public Item primary() { return alternatives.isEmpty() ? Items.AIR : alternatives.get(0); }
    }

    public record UniversalRecipeNode(
        Identifier recipeId,
        Identifier recipeTypeId,
        Item outputItem,
        int outputCount,
        List<IngredientSlot> ingredients,
        Block stationBlock,
        String stationName,
        Recipe<?> rawRecipe
    ) {
        public boolean isVanillaExecutable() {
            String t = recipeTypeId.toString();
            return t.equals("minecraft:crafting")
                || t.equals("minecraft:smelting")
                || t.equals("minecraft:blasting")
                || t.equals("minecraft:smoking")
                || t.equals("minecraft:stonecutting")
                || t.equals("minecraft:smithing");
        }
    }

    public record StationAction(boolean handled, boolean produced, String message) {}

    private static volatile RecipeManager cachedManager;
    private static volatile Map<Item, List<UniversalRecipeNode>> byOutput = Map.of();

    public static List<UniversalRecipeNode> findRecipesFor(ServerWorld sw, Item out) {
        if (sw == null || out == null || out == Items.AIR) return List.of();
        MinecraftServer server = sw.getServer();
        if (server == null) return List.of();
        ensureIndexed(server.getRecipeManager(), sw);
        return byOutput.getOrDefault(out, List.of());
    }

    public static synchronized void ensureIndexed(RecipeManager rm, World world) {
        if (rm == cachedManager && !byOutput.isEmpty()) return;

        Map<Item, List<UniversalRecipeNode>> index = new HashMap<>();
        for (RecipeEntry<?> entry : rm.values()) {
            try {
                Recipe<?> recipe = entry.value();
                Identifier recipeId = entry.id();
                Identifier typeId = Registries.RECIPE_TYPE.getId(recipe.getType());
                if (typeId == null) typeId = Identifier.of("unknown", "custom");

                List<ItemStack> outputs = extractOutputs(recipe, world);
                if (outputs.isEmpty()) continue;

                List<IngredientSlot> ingSlots = extractIngredients(recipe);
                Block stationBlock = resolveStationBlock(typeId);
                String stationName = resolveStationLabel(typeId, stationBlock);

                for (ItemStack outStack : outputs) {
                    if (outStack == null || outStack.isEmpty()) continue;
                    UniversalRecipeNode node = new UniversalRecipeNode(
                        recipeId, typeId, outStack.getItem(), Math.max(1, outStack.getCount()),
                        ingSlots, stationBlock, stationName, recipe
                    );
                    index.computeIfAbsent(outStack.getItem(), k -> new ArrayList<>()).add(node);
                }
            } catch (Throwable ignored) {}
        }

        for (List<UniversalRecipeNode> list : index.values()) {
            list.sort((a, b) -> {
                int ea = a.isVanillaExecutable() ? 0 : 1;
                int eb = b.isVanillaExecutable() ? 0 : 1;
                if (ea != eb) return Integer.compare(ea, eb);
                return Integer.compare(a.ingredients().size(), b.ingredients().size());
            });
        }
        byOutput = index;
        cachedManager = rm;
    }

    public static boolean tryStonecut(ServerWorld sw, ElaraEntity elara, Item targetOut, int neededCount) {
        List<UniversalRecipeNode> nodes = findRecipesFor(sw, targetOut);
        for (UniversalRecipeNode node : nodes) {
            if (!(node.rawRecipe() instanceof StonecuttingRecipe sc)) continue;
            if (sc.getIngredients().isEmpty()) continue;
            Ingredient ing = sc.getIngredients().get(0);
            SimpleInventory inv = elara.getInventory();
            if (findMatchingSlot(inv, ing) < 0) continue;

            BlockPos cutter = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 10, st -> st.isOf(Blocks.STONECUTTER), null);
            if (cutter == null) {
                if (elara.countItem(Items.STONECUTTER) == 0) CraftUtil.craft(elara, Items.STONECUTTER, 1);
                if (elara.countItem(Items.STONECUTTER) > 0) cutter = CraftUtil.placeUtilityBlockNearby(sw, elara, Blocks.STONECUTTER, Items.STONECUTTER);
            }
            if (cutter == null) continue;

            int made = 0;
            while (made < neededCount) {
                int slot = findMatchingSlot(inv, ing);
                if (slot < 0) break;
                ItemStack oneIn = inv.removeStack(slot, 1);
                ItemStack res = sc.craft(new SingleStackRecipeInput(oneIn), sw.getRegistryManager());
                if (res == null || res.isEmpty()) { inv.addStack(oneIn); break; }
                made += res.getCount();
                ItemStack rem = inv.addStack(res.copy());
                if (!rem.isEmpty()) elara.dropStack(rem);
            }
            if (made > 0) { elara.swingHand(Hand.MAIN_HAND); return true; }
        }
        return false;
    }

    public static boolean trySmithingTransform(ServerWorld sw, ElaraEntity elara, Item targetOut) {
        List<UniversalRecipeNode> nodes = findRecipesFor(sw, targetOut);
        SimpleInventory inv = elara.getInventory();
        for (UniversalRecipeNode node : nodes) {
            if (!(node.rawRecipe() instanceof SmithingTransformRecipe sm)) continue;
            // Read template, base, addition via reflection (private fields on 1.21.1 SmithingTransformRecipe)
            Ingredient tpl = readSmithingField(sm, "template", 0);
            Ingredient base = readSmithingField(sm, "base", 1);
            Ingredient add = readSmithingField(sm, "addition", 2);
            if (base == null || base.isEmpty()) continue;

            int tplSlot = (tpl != null && !tpl.isEmpty()) ? findMatchingSlot(inv, tpl) : -2;
            if (tpl != null && !tpl.isEmpty() && tplSlot < 0) continue;
            int baseSlot = findMatchingSlotExcluding(inv, base, tplSlot, -1);
            if (baseSlot < 0) continue;
            int addSlot = (add != null && !add.isEmpty()) ? findMatchingSlotExcluding(inv, add, tplSlot, baseSlot) : -2;
            if (add != null && !add.isEmpty() && addSlot < 0) continue;

            BlockPos table = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 10, st -> st.isOf(Blocks.SMITHING_TABLE), null);
            if (table == null) {
                if (elara.countItem(Items.SMITHING_TABLE) == 0) CraftUtil.craft(elara, Items.SMITHING_TABLE, 1);
                if (elara.countItem(Items.SMITHING_TABLE) > 0) table = CraftUtil.placeUtilityBlockNearby(sw, elara, Blocks.SMITHING_TABLE, Items.SMITHING_TABLE);
            }
            if (table == null) continue;

            ItemStack tplStack = tplSlot >= 0 ? inv.removeStack(tplSlot, 1) : ItemStack.EMPTY;
            ItemStack baseStack = inv.removeStack(baseSlot, 1);
            ItemStack addStack = addSlot >= 0 ? inv.removeStack(addSlot, 1) : ItemStack.EMPTY;
            ItemStack out = sm.craft(new SmithingRecipeInput(tplStack, baseStack, addStack), sw.getRegistryManager());
            if (out == null || out.isEmpty()) {
                if (!tplStack.isEmpty()) inv.addStack(tplStack);
                inv.addStack(baseStack);
                if (!addStack.isEmpty()) inv.addStack(addStack);
                continue;
            }
            ItemStack leftover = inv.addStack(out);
            if (!leftover.isEmpty()) elara.dropStack(leftover);
            elara.swingHand(Hand.MAIN_HAND);
            elara.notifyToolUpgraded();
            return true;
        }
        return false;
    }

    private static Ingredient readSmithingField(SmithingTransformRecipe sm, String hint, int fallbackIdx) {
        try {
            List<Ingredient> found = new ArrayList<>();
            for (Field f : SmithingTransformRecipe.class.getDeclaredFields()) {
                if (f.getType() == Ingredient.class) {
                    f.setAccessible(true);
                    Ingredient ing = (Ingredient) f.get(sm);
                    if (f.getName().toLowerCase(Locale.ROOT).contains(hint)) return ing;
                    found.add(ing);
                }
            }
            if (fallbackIdx < found.size()) return found.get(fallbackIdx);
        } catch (Throwable ignored) {}
        return null;
    }

    public static StationAction tryInteractModdedStation(ServerWorld sw, ElaraEntity elara, UniversalRecipeNode node, int missingCount) {
        if (sw == null || elara == null || node == null) return new StationAction(false, false, "");
        return tryOperateModdedWorkstation(sw, elara, node.outputItem());
    }

    public static String inspectRecipeChainJson(ServerWorld sw, ElaraEntity elara, Item target, int maxDepth) {
        JsonObject root = inspectRecipeTreeJson(sw, elara, target, maxDepth);
        root.addProperty("ok", target != null && target != Items.AIR);
        return root.toString();
    }

    public static StationAction tryOperateModdedWorkstation(ServerWorld sw, ElaraEntity elara, Item targetOut) {
        List<UniversalRecipeNode> nodes = findRecipesFor(sw, targetOut);
        for (UniversalRecipeNode node : nodes) {
            if (node.isVanillaExecutable() || node.stationBlock() == null) continue;
            Block station = node.stationBlock();
            BlockPos stationPos = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 24, st -> st.isOf(station), null);
            if (stationPos == null) continue;

            if (elara.squaredDistanceTo(stationPos.getX() + 0.5, stationPos.getY() + 0.5, stationPos.getZ() + 0.5) > 12.25) {
                elara.getNavigation().startMovingTo(stationPos.getX() + 0.5, stationPos.getY(), stationPos.getZ() + 0.5, 1.05);
                return new StationAction(true, false, "正在前往「" + node.stationName() + "」加工「" + WorkUtil.displayName(targetOut) + "」...");
            }

            BlockEntity be = sw.getBlockEntity(stationPos);
            if (be instanceof Inventory machineInv) {
                int pulled = 0;
                for (int s = 0; s < machineInv.size(); s++) {
                    ItemStack st = machineInv.getStack(s);
                    if (!st.isEmpty() && st.isOf(targetOut)) {
                        pulled += st.getCount();
                        ItemStack taken = machineInv.removeStack(s);
                        ItemStack rem = elara.getInventory().addStack(taken);
                        if (!rem.isEmpty()) elara.dropStack(rem);
                    }
                }
                if (pulled > 0) {
                    machineInv.markDirty();
                    elara.swingHand(Hand.MAIN_HAND);
                    return new StationAction(true, true, "已从「" + node.stationName() + "」取出 " + pulled + " 个「" + WorkUtil.displayName(targetOut) + "」~");
                }

                boolean allReady = !node.ingredients().isEmpty();
                for (IngredientSlot slot : node.ingredients()) {
                    if (countAlternatives(elara.getInventory(), slot.alternatives()) < slot.count()) { allReady = false; break; }
                }
                if (allReady) {
                    int loaded = 0;
                    for (IngredientSlot slot : node.ingredients()) {
                        for (int c = 0; c < slot.count(); c++) {
                            ItemStack one = takeOneAlternative(elara.getInventory(), slot.alternatives());
                            if (one.isEmpty()) break;
                            if (insertIntoMachine(machineInv, one)) loaded++;
                            else elara.getInventory().addStack(one);
                        }
                    }
                    if (loaded > 0) {
                        machineInv.markDirty();
                        elara.swingHand(Hand.MAIN_HAND);
                        return new StationAction(true, false, "已把材料装进「" + node.stationName() + "」，等「" + WorkUtil.displayName(targetOut) + "」加工好就取~");
                    }
                }
            }
            return new StationAction(true, false, "「" + WorkUtil.displayName(targetOut) + "」需要用「" + node.stationName() + "」加工，我已在机器旁准备好材料啦");
        }
        return new StationAction(false, false, "");
    }

    private static int countAlternatives(SimpleInventory inv, List<Item> alts) {
        int n = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (!st.isEmpty() && alts.contains(st.getItem())) n += st.getCount();
        }
        return n;
    }

    private static ItemStack takeOneAlternative(SimpleInventory inv, List<Item> alts) {
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (!st.isEmpty() && alts.contains(st.getItem())) return inv.removeStack(i, 1);
        }
        return ItemStack.EMPTY;
    }

    private static boolean insertIntoMachine(Inventory machine, ItemStack stack) {
        int[] slots;
        if (machine instanceof SidedInventory sided) {
            slots = sided.getAvailableSlots(Direction.UP);
        } else {
            slots = new int[machine.size()];
            for (int i = 0; i < slots.length; i++) slots[i] = i;
        }
        for (int s : slots) {
            if (machine instanceof SidedInventory sided && !sided.canInsert(s, stack, Direction.UP)) continue;
            if (!machine.isValid(s, stack)) continue;
            ItemStack cur = machine.getStack(s);
            if (cur.isEmpty()) { machine.setStack(s, stack.copy()); return true; }
            if (ItemStack.areItemsAndComponentsEqual(cur, stack) && cur.getCount() < cur.getMaxCount()) {
                cur.increment(1);
                return true;
            }
        }
        return false;
    }

    public static JsonObject inspectRecipeTreeJson(ServerWorld sw, ElaraEntity elara, Item target, int maxDepth) {
        JsonObject root = new JsonObject();
        root.addProperty("item", Registries.ITEM.getId(target).toString());
        root.addProperty("name", WorkUtil.displayName(target));
        root.addProperty("inBackpack", elara == null ? 0 : elara.countItem(target));
        Set<Item> visiting = new HashSet<>();
        root.add("recipes", buildTreeArray(sw, elara, target, 0, Math.max(1, Math.min(5, maxDepth)), visiting));
        return root;
    }

    private static JsonArray buildTreeArray(ServerWorld sw, ElaraEntity elara, Item target, int depth, int maxDepth, Set<Item> visiting) {
        JsonArray arr = new JsonArray();
        if (depth >= maxDepth || !visiting.add(target)) return arr;
        try {
            List<UniversalRecipeNode> nodes = findRecipesFor(sw, target);
            int limit = Math.min(3, nodes.size());
            for (int i = 0; i < limit; i++) {
                UniversalRecipeNode n = nodes.get(i);
                JsonObject obj = new JsonObject();
                obj.addProperty("type", n.recipeTypeId().toString());
                obj.addProperty("station", n.stationName());
                obj.addProperty("outputCount", n.outputCount());
                obj.addProperty("autoExecutable", n.isVanillaExecutable());
                JsonArray ings = new JsonArray();
                for (IngredientSlot slot : n.ingredients()) {
                    Item p = slot.primary();
                    JsonObject io = new JsonObject();
                    io.addProperty("item", Registries.ITEM.getId(p).toString());
                    io.addProperty("name", WorkUtil.displayName(p));
                    io.addProperty("count", slot.count());
                    if (elara != null) io.addProperty("have", countAlternatives(elara.getInventory(), slot.alternatives()));
                    if (depth + 1 < maxDepth && !findRecipesFor(sw, p).isEmpty()) {
                        io.add("subRecipes", buildTreeArray(sw, elara, p, depth + 1, maxDepth, visiting));
                    }
                    ings.add(io);
                }
                obj.add("ingredients", ings);
                arr.add(obj);
            }
        } finally {
            visiting.remove(target);
        }
        return arr;
    }

    public static String summarizeHumanReadable(ServerWorld sw, ElaraEntity elara, Item target) {
        List<UniversalRecipeNode> nodes = findRecipesFor(sw, target);
        if (nodes.isEmpty()) return "未在当前整合包配方表中找到「" + WorkUtil.displayName(target) + "」的合成或加工配方（可能需要采集、掉落或交易获得）。";
        UniversalRecipeNode best = nodes.get(0);
        StringBuilder sb = new StringBuilder();
        sb.append("「").append(WorkUtil.displayName(target)).append("」×").append(best.outputCount())
          .append(" ← [").append(best.stationName()).append("] 需要：");
        for (int i = 0; i < best.ingredients().size(); i++) {
            IngredientSlot s = best.ingredients().get(i);
            if (i > 0) sb.append(" + ");
            sb.append(WorkUtil.displayName(s.primary())).append("×").append(s.count());
            if (elara != null) sb.append("(现有").append(countAlternatives(elara.getInventory(), s.alternatives())).append(")");
        }
        if (nodes.size() > 1) sb.append("（共 ").append(nodes.size()).append(" 种配方）");
        return sb.toString();
    }

    private static List<ItemStack> extractOutputs(Recipe<?> recipe, World world) {
        List<ItemStack> results = new ArrayList<>();
        try {
            ItemStack res = recipe.getResult(world.getRegistryManager());
            if (res != null && !res.isEmpty()) { results.add(res.copy()); return results; }
        } catch (Throwable ignored) {}
        collectReflectiveOutputs(recipe, world, results);
        return results;
    }

    private static void collectReflectiveOutputs(Recipe<?> recipe, World world, List<ItemStack> outList) {
        Class<?> cls = recipe.getClass();
        if (cls.getName().startsWith("java.")) return;
        String[] methodNames = {"getResultItem", "getOutput", "result", "getResult", "results", "getResults", "getRollableResults"};
        for (String mn : methodNames) {
            for (Method m : cls.getMethods()) {
                if (!m.getName().equals(mn)) continue;
                try {
                    Object val = null;
                    if (m.getParameterCount() == 0) val = m.invoke(recipe);
                    else if (m.getParameterCount() == 1 && m.getParameterTypes()[0].isAssignableFrom(world.getRegistryManager().getClass())) {
                        val = m.invoke(recipe, world.getRegistryManager());
                    }
                    extractItemStacksFromArbitraryObject(val, outList, 0);
                    if (!outList.isEmpty()) return;
                } catch (Throwable ignored) {}
            }
        }
        Class<?> cur = cls;
        while (cur != null && cur != Object.class && !cur.getName().startsWith("java.")) {
            for (Field f : cur.getDeclaredFields()) {
                String fn = f.getName().toLowerCase(Locale.ROOT);
                if (fn.contains("result") || fn.contains("output") || fn.equals("assembled")) {
                    try {
                        f.setAccessible(true);
                        extractItemStacksFromArbitraryObject(f.get(recipe), outList, 0);
                        if (!outList.isEmpty()) return;
                    } catch (Throwable ignored) {}
                }
            }
            cur = cur.getSuperclass();
        }
    }

    private static void extractItemStacksFromArbitraryObject(Object obj, List<ItemStack> out, int depth) {
        if (obj == null || depth > 3) return;
        if (obj instanceof ItemStack st) { if (!st.isEmpty()) out.add(st.copy()); return; }
        if (obj instanceof Item item && item != Items.AIR) { out.add(new ItemStack(item)); return; }
        if (obj instanceof RegistryEntry<?> re && re.value() instanceof Item item && item != Items.AIR) { out.add(new ItemStack(item)); return; }
        if (obj instanceof Optional<?> opt) { opt.ifPresent(v -> extractItemStacksFromArbitraryObject(v, out, depth + 1)); return; }
        if (obj instanceof Collection<?> col) { for (Object e : col) extractItemStacksFromArbitraryObject(e, out, depth + 1); return; }
        if (!obj.getClass().getName().startsWith("java.") && !obj.getClass().getName().startsWith("net.minecraft.")) {
            for (Method m : obj.getClass().getMethods()) {
                if (m.getParameterCount() == 0 && m.getReturnType() == ItemStack.class) {
                    try {
                        Object s = m.invoke(obj);
                        if (s instanceof ItemStack st && !st.isEmpty()) { out.add(st.copy()); return; }
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    private static List<IngredientSlot> extractIngredients(Recipe<?> recipe) {
        Map<Item, IngredientSlot> merged = new LinkedHashMap<>();
        List<Ingredient> rawIngs = new ArrayList<>();
        try { rawIngs.addAll(recipe.getIngredients()); } catch (Throwable ignored) {}
        if (rawIngs.isEmpty()) collectReflectiveIngredients(recipe, rawIngs);

        for (Ingredient ing : rawIngs) {
            if (ing == null || ing.isEmpty()) continue;
            List<Item> alts = new ArrayList<>();
            Set<Item> seen = new HashSet<>();
            for (ItemStack st : ing.getMatchingStacks()) {
                if (!st.isEmpty() && st.getItem() != Items.AIR && seen.add(st.getItem())) alts.add(st.getItem());
            }
            if (alts.isEmpty()) continue;
            Item key = alts.get(0);
            IngredientSlot prev = merged.get(key);
            if (prev == null) merged.put(key, new IngredientSlot(alts, 1));
            else merged.put(key, new IngredientSlot(prev.alternatives(), prev.count() + 1));
        }
        return new ArrayList<>(merged.values());
    }

    private static void collectReflectiveIngredients(Recipe<?> recipe, List<Ingredient> out) {
        Class<?> cur = recipe.getClass();
        while (cur != null && cur != Object.class && !cur.getName().startsWith("java.")) {
            for (Field f : cur.getDeclaredFields()) {
                String fn = f.getName().toLowerCase(Locale.ROOT);
                if (fn.contains("ingredient") || fn.contains("input")) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(recipe);
                        if (v instanceof Ingredient ing) out.add(ing);
                        else if (v instanceof Collection<?> col) {
                            for (Object e : col) if (e instanceof Ingredient ing) out.add(ing);
                        }
                    } catch (Throwable ignored) {}
                }
            }
            if (!out.isEmpty()) return;
            cur = cur.getSuperclass();
        }
    }

    private static Block resolveStationBlock(Identifier typeId) {
        switch (typeId.toString()) {
            case "minecraft:crafting" -> { return Blocks.CRAFTING_TABLE; }
            case "minecraft:smelting" -> { return Blocks.FURNACE; }
            case "minecraft:blasting" -> { return Blocks.BLAST_FURNACE; }
            case "minecraft:smoking" -> { return Blocks.SMOKER; }
            case "minecraft:campfire_cooking" -> { return Blocks.CAMPFIRE; }
            case "minecraft:stonecutting" -> { return Blocks.STONECUTTER; }
            case "minecraft:smithing" -> { return Blocks.SMITHING_TABLE; }
            default -> {}
        }
        String ns = typeId.getNamespace();
        String path = typeId.getPath();
        if ("create".equals(ns)) {
            if (path.contains("press")) return getBlockOrNull(ns, "mechanical_press");
            if (path.contains("mix") || path.contains("compact")) return getBlockOrNull(ns, "mechanical_mixer");
            if (path.contains("crush")) return getBlockOrNull(ns, "crushing_wheel");
            if (path.contains("mill")) return getBlockOrNull(ns, "millstone");
            if (path.contains("cut")) return getBlockOrNull(ns, "mechanical_saw");
            if (path.contains("deploy") || path.contains("item_application")) return getBlockOrNull(ns, "deployer");
            if (path.contains("mechanical_crafting")) return getBlockOrNull(ns, "mechanical_crafter");
        }
        for (String g : new String[]{path, "mechanical_" + path.replace("ing", ""), path + "_machine", path + "_pot", path + "_board", path + "_table"}) {
            Block b = getBlockOrNull(ns, g);
            if (b != null) return b;
        }
        return null;
    }

    private static Block getBlockOrNull(String ns, String path) {
        Identifier id = Identifier.tryParse(ns + ":" + path);
        if (id != null && Registries.BLOCK.containsId(id)) {
            Block b = Registries.BLOCK.get(id);
            return b == Blocks.AIR ? null : b;
        }
        return null;
    }

    private static String resolveStationLabel(Identifier typeId, Block stationBlock) {
        return (stationBlock != null && stationBlock != Blocks.AIR)
            ? stationBlock.getName().getString()
            : typeId.getNamespace() + ":" + typeId.getPath();
    }

    private static int findMatchingSlot(SimpleInventory inv, Ingredient ing) {
        return findMatchingSlotExcluding(inv, ing, -1, -1);
    }

    private static int findMatchingSlotExcluding(SimpleInventory inv, Ingredient ing, int ex1, int ex2) {
        for (int i = 0; i < inv.size(); i++) {
            if (i == ex1 || i == ex2) continue;
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && ing.test(s)) return i;
        }
        return -1;
    }
}
