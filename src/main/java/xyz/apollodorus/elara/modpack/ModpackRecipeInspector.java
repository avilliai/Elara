package xyz.apollodorus.elara.modpack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SidedInventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.AbstractCookingRecipe;
import net.minecraft.recipe.CraftingRecipe;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.Recipe;
import net.minecraft.recipe.RecipeEntry;
import net.minecraft.recipe.ServerRecipeManager;
import net.minecraft.recipe.SingleStackRecipe;
import net.minecraft.recipe.SmithingTransformRecipe;
import net.minecraft.recipe.StonecuttingRecipe;
import net.minecraft.recipe.display.RecipeDisplay;
import net.minecraft.recipe.display.SlotDisplayContexts;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.recipe.input.SingleStackRecipeInput;
import net.minecraft.recipe.input.SmithingRecipeInput;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.context.ContextParameterMap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.CraftUtil;
import xyz.apollodorus.elara.entity.work.WorkUtil;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Universal Cross-Modpack Recipe Graph Introspector &amp; Workstation Executor:
 * <ul>
 *   <li>Indexes <b>every</b> {@link RecipeEntry} in {@link ServerRecipeManager} across all vanilla and modded
 *       {@code RecipeType}s (Crafting, Smelting, Blasting, Smoking, Stonecutting, Smithing, plus Create pressing/mixing/crushing/deploying,
 *       Farmers Delight cooking/cutting, Mekanism, Thermal, Botania, AE2, etc.).</li>
 *   <li>Uses {@link Recipe#getDisplays()} ({@link SlotDisplayContexts}) first, then typed recipe evaluation, and finally
 *       safe reflection over modded custom {@code Recipe} classes so unknown modpack machines remain readable.</li>
 *   <li>Executes vanilla Stonecutting &amp; Smithing Transform recipes autonomously and feeds multi-step modded
 *       prerequisite chains directly into {@link xyz.apollodorus.elara.entity.work.SurvivalTechPlanner} and LLM tools!</li>
 * </ul>
 */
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

    private static volatile ServerRecipeManager cachedManager;
    private static volatile Map<Item, List<UniversalRecipeNode>> byOutput = Map.of();

    public static List<UniversalRecipeNode> findRecipesFor(ServerWorld sw, Item out) {
        if (sw == null || out == null || out == Items.AIR) return List.of();
        MinecraftServer server = sw.getServer();
        if (server == null) return List.of();
        ensureIndexed(server.getRecipeManager(), sw);
        return byOutput.getOrDefault(out, List.of());
    }

    public static synchronized void ensureIndexed(ServerRecipeManager rm, World world) {
        if (rm == cachedManager && !byOutput.isEmpty()) return;

        Map<Item, List<UniversalRecipeNode>> index = new HashMap<>();
        ContextParameterMap displayCtx = SlotDisplayContexts.createParameters(world);

        for (RecipeEntry<?> entry : rm.values()) {
            try {
                Recipe<?> recipe = entry.value();
                Identifier recipeId = entry.id().getValue();
                Identifier typeId = Registries.RECIPE_TYPE.getId(recipe.getType());
                if (typeId == null) typeId = Identifier.of("unknown", "custom");

                List<ItemStack> outputs = extractOutputs(recipe, world, displayCtx);
                if (outputs.isEmpty()) continue;

                List<IngredientSlot> ingSlots = extractIngredients(recipe);
                Block stationBlock = resolveStationBlock(recipe, typeId, displayCtx);
                String stationName = resolveStationLabel(typeId, stationBlock);

                for (ItemStack outStack : outputs) {
                    if (outStack == null || outStack.isEmpty()) continue;
                    UniversalRecipeNode node = new UniversalRecipeNode(
                        recipeId, typeId, outStack.getItem(), Math.max(1, outStack.getCount()),
                        ingSlots, stationBlock, stationName, recipe
                    );
                    index.computeIfAbsent(outStack.getItem(), k -> new ArrayList<>()).add(node);
                }
            } catch (Throwable ignored) {
                // Resilient against exotic modded recipe implementations
            }
        }

        // Rank vanilla executable / compact recipes ahead of storage-block unpacking or exotic alternatives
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

    /** Executes a {@link StonecuttingRecipe} if Elara owns the input material (placing/crafting a Stonecutter if possible). */
    public static boolean tryStonecut(ServerWorld sw, ElaraEntity elara, Item targetOut, int neededCount) {
        List<UniversalRecipeNode> nodes = findRecipesFor(sw, targetOut);
        for (UniversalRecipeNode node : nodes) {
            if (!(node.rawRecipe() instanceof StonecuttingRecipe sc)) continue;
            if (node.ingredients().isEmpty()) continue;

            SimpleInventory inv = elara.getInventory();
            int matchSlot = findMatchingSlot(inv, sc.ingredient());
            if (matchSlot < 0) continue;

            // Ensure a Stonecutter is within 10 blocks, or craft & place one if she has 1 iron_ingot + 3 stone!
            BlockPos cutter = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 10, st -> st.isOf(Blocks.STONECUTTER), null);
            if (cutter == null) {
                if (elara.countItem(Items.STONECUTTER) == 0) {
                    CraftUtil.craft(elara, Items.STONECUTTER, 1);
                }
                if (elara.countItem(Items.STONECUTTER) > 0) {
                    cutter = CraftUtil.placeUtilityBlockNearby(sw, elara, Blocks.STONECUTTER, Items.STONECUTTER);
                }
            }
            if (cutter == null) continue;

            int made = 0;
            while (made < neededCount) {
                int slot = findMatchingSlot(inv, sc.ingredient());
                if (slot < 0) break;
                ItemStack oneIn = inv.removeStack(slot, 1);
                ItemStack res = sc.craft(new SingleStackRecipeInput(oneIn), sw.getRegistryManager());
                if (res == null || res.isEmpty()) {
                    inv.addStack(oneIn);
                    break;
                }
                made += res.getCount();
                ItemStack rem = inv.addStack(res.copy());
                if (!rem.isEmpty()) elara.dropStack(sw, rem);
            }
            if (made > 0) {
                elara.swingHand(Hand.MAIN_HAND);
                return true;
            }
        }
        return false;
    }

    /** Executes a {@link SmithingTransformRecipe} (e.g. Netherite or modded tier upgrades) if all 3 parts are in backpack. */
    public static boolean trySmithingTransform(ServerWorld sw, ElaraEntity elara, Item targetOut) {
        List<UniversalRecipeNode> nodes = findRecipesFor(sw, targetOut);
        SimpleInventory inv = elara.getInventory();
        for (UniversalRecipeNode node : nodes) {
            if (!(node.rawRecipe() instanceof SmithingTransformRecipe sm)) continue;
            int tplSlot = sm.template().isPresent() ? findMatchingSlot(inv, sm.template().get()) : -2;
            if (sm.template().isPresent() && tplSlot < 0) continue;
            int baseSlot = findMatchingSlotExcluding(inv, sm.base(), tplSlot, -1);
            if (baseSlot < 0) continue;
            int addSlot = sm.addition().isPresent() ? findMatchingSlotExcluding(inv, sm.addition().get(), tplSlot, baseSlot) : -2;
            if (sm.addition().isPresent() && addSlot < 0) continue;

            BlockPos table = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 10, st -> st.isOf(Blocks.SMITHING_TABLE), null);
            if (table == null) {
                if (elara.countItem(Items.SMITHING_TABLE) == 0) CraftUtil.craft(elara, Items.SMITHING_TABLE, 1);
                if (elara.countItem(Items.SMITHING_TABLE) > 0) {
                    table = CraftUtil.placeUtilityBlockNearby(sw, elara, Blocks.SMITHING_TABLE, Items.SMITHING_TABLE);
                }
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
            if (!leftover.isEmpty()) elara.dropStack(sw, leftover);
            elara.swingHand(Hand.MAIN_HAND);
            elara.notifyToolUpgraded();
            return true;
        }
        return false;
    }

    public record StationAction(boolean handled, boolean produced, String message) {}

    /**
     * Universal Container-Based Modded Machine Bridge:
     * When all ingredients for a non-vanilla modded recipe are ready and a matching workstation block exists nearby:
     * <ol>
     *   <li>If its {@link BlockEntity} implements {@link Inventory} / {@link SidedInventory} (covering modded alloy furnaces,
     *       crushers, grinders, cooking pots, centrifuges, etc.), first extracts any finished {@code targetItem}, or atomically
     *       loads 1 batch of required ingredients into valid input slots!</li>
     *   <li>Otherwise walks up to the machine and reports cleanly that ingredients are ready in her backpack.</li>
     * </ol>
     */
    public static StationAction tryInteractModdedStation(ServerWorld sw, ElaraEntity elara, UniversalRecipeNode node, int missingCount) {
        if (sw == null || elara == null || node == null || node.stationBlock() == null) {
            return new StationAction(false, false, "");
        }
        BlockPos stPos = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 16, s -> s.isOf(node.stationBlock()), null);
        if (stPos == null) return new StationAction(false, false, "");

        elara.getNavigation().startMovingTo(stPos.getX() + 0.5, stPos.getY(), stPos.getZ() + 0.5, 1.1);
        BlockEntity be = sw.getBlockEntity(stPos);
        if (!(be instanceof Inventory machineInv) || machineInv.size() <= 0) {
            return new StationAction(true, false,
                "做「" + WorkUtil.displayName(node.outputItem()) + "」的前置原料我都备齐在包里啦！这步需要用旁边的【"
                + node.stationName() + "】加工（" + node.recipeTypeId() + "），我走过去了，你帮我操作一下呗~");
        }

        // 1. Check if finished target items are already waiting inside the machine -> collect them!
        int collected = collectFromMachine(sw, elara, machineInv, node.outputItem(), Math.max(1, missingCount));
        if (collected > 0) {
            be.markDirty();
            elara.swingHand(Hand.MAIN_HAND);
            return new StationAction(true, true,
                "我从旁边的【" + node.stationName() + "】取出 " + collected + " 个「" + WorkUtil.displayName(node.outputItem()) + "」啦~");
        }

        // 2. Atomically load 1 batch of ingredients into valid machine input slots (rollback cleanly if any slot rejects!)
        SimpleInventory einv = elara.getInventory();
        List<ItemStack> elaraSnap = new ArrayList<>(einv.size());
        for (int i = 0; i < einv.size(); i++) elaraSnap.add(einv.getStack(i).copy());
        List<ItemStack> machSnap = new ArrayList<>(machineInv.size());
        for (int i = 0; i < machineInv.size(); i++) machSnap.add(machineInv.getStack(i).copy());

        boolean loadedAll = true;
        for (IngredientSlot slotReq : node.ingredients()) {
            int rem = slotReq.count();
            for (int i = 0; i < einv.size() && rem > 0; i++) {
                ItemStack s = einv.getStack(i);
                if (s.isEmpty() || !slotReq.alternatives().contains(s.getItem())) continue;
                int take = Math.min(rem, s.getCount());
                ItemStack piece = s.copyWithCount(take);
                int inserted = insertIntoMachine(machineInv, piece);
                if (inserted > 0) {
                    s.decrement(inserted);
                    if (s.isEmpty()) einv.setStack(i, ItemStack.EMPTY);
                    rem -= inserted;
                }
            }
            if (rem > 0) {
                loadedAll = false;
                break;
            }
        }

        if (loadedAll) {
            be.markDirty();
            elara.swingHand(Hand.MAIN_HAND);
            return new StationAction(true, false,
                "我把做「" + WorkUtil.displayName(node.outputItem()) + "」的原料放进旁边的【" + node.stationName() + "】里开始加工啦，等会儿去收成品~");
        }

        // Rollback atomically so we never leave half-stuffed items or lose anything
        for (int i = 0; i < einv.size(); i++) einv.setStack(i, elaraSnap.get(i));
        for (int i = 0; i < machineInv.size(); i++) machineInv.setStack(i, machSnap.get(i));
        return new StationAction(true, false,
            "做「" + WorkUtil.displayName(node.outputItem()) + "」的前置原料我都备齐在包里啦！旁边的【"
            + node.stationName() + "】目前没法自动投料（可能已满或需要特殊交互），我走过去了，你帮我投一下呗~");
    }

    private static int collectFromMachine(ServerWorld sw, ElaraEntity elara, Inventory mach, Item target, int want) {
        int takenTotal = 0;
        int[] candidateSlots;
        if (mach instanceof SidedInventory sided) {
            candidateSlots = sided.getAvailableSlots(Direction.DOWN);
        } else {
            candidateSlots = new int[mach.size()];
            for (int i = 0; i < mach.size(); i++) candidateSlots[i] = i;
        }
        for (int slot : candidateSlots) {
            if (takenTotal >= want) break;
            if (slot < 0 || slot >= mach.size()) continue;
            ItemStack st = mach.getStack(slot);
            if (st.isEmpty() || !st.isOf(target)) continue;
            if (mach instanceof SidedInventory sided && !sided.canExtract(slot, st, Direction.DOWN)) continue;
            int take = Math.min(want - takenTotal, st.getCount());
            ItemStack pulled = st.split(take);
            if (st.isEmpty()) mach.setStack(slot, ItemStack.EMPTY);
            ItemStack rem = elara.addToInventory(pulled);
            if (!rem.isEmpty()) elara.dropStack(sw, rem);
            takenTotal += take;
        }
        return takenTotal;
    }

    private static int insertIntoMachine(Inventory mach, ItemStack toInsert) {
        if (toInsert == null || toInsert.isEmpty()) return 0;
        int orig = toInsert.getCount();
        ItemStack remaining = toInsert.copy();

        Direction[] dirs = { Direction.UP, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST };
        int[] slots;
        Direction chosenDir = Direction.UP;
        if (mach instanceof SidedInventory sided) {
            int[] best = new int[0];
            for (Direction d : dirs) {
                int[] arr = sided.getAvailableSlots(d);
                if (arr != null && arr.length > 0) {
                    best = arr;
                    chosenDir = d;
                    break;
                }
            }
            slots = best;
        } else {
            slots = new int[mach.size()];
            for (int i = 0; i < mach.size(); i++) slots[i] = i;
        }

        // Pass 1: stack onto matching partial slots; Pass 2: place into empty valid slots
        for (int pass = 0; pass < 2 && !remaining.isEmpty(); pass++) {
            for (int slot : slots) {
                if (remaining.isEmpty()) break;
                if (slot < 0 || slot >= mach.size()) continue;
                if (!mach.isValid(slot, remaining)) continue;
                if (mach instanceof SidedInventory sided && !sided.canInsert(slot, remaining, chosenDir)) continue;

                ItemStack cur = mach.getStack(slot);
                if (pass == 0) {
                    if (!cur.isEmpty() && ItemStack.areItemsAndComponentsEqual(cur, remaining)) {
                        int cap = Math.min(mach.getMaxCountPerStack(), cur.getMaxCount()) - cur.getCount();
                        if (cap > 0) {
                            int move = Math.min(cap, remaining.getCount());
                            cur.increment(move);
                            remaining.decrement(move);
                        }
                    }
                } else if (cur.isEmpty()) {
                    int move = Math.min(Math.min(mach.getMaxCountPerStack(), remaining.getMaxCount()), remaining.getCount());
                    mach.setStack(slot, remaining.split(move));
                }
            }
        }
        return orig - remaining.getCount();
    }

    /**
     * Produces a rich JSON + human-readable recursive recipe breakdown for ANY vanilla or modded item
     * so Elara's LLM brain (and `/elara recipe`) understands how every item in any modpack is made!
     */
    public static String inspectRecipeChainJson(ServerWorld sw, ElaraEntity elara, Item target, int maxDepth) {
        JsonObject root = new JsonObject();
        if (target == null || target == Items.AIR) {
            root.addProperty("ok", false);
            root.addProperty("error", "未找到对应物品");
            return root.toString();
        }
        List<UniversalRecipeNode> nodes = findRecipesFor(sw, target);
        root.addProperty("ok", true);
        root.addProperty("item", WorkUtil.displayName(target));
        root.addProperty("id", Registries.ITEM.getId(target).toString());
        root.addProperty("ownedInBackpack", elara.countItem(target));
        root.addProperty("recipeCount", nodes.size());

        JsonArray arr = new JsonArray();
        int limit = Math.min(4, nodes.size());
        for (int i = 0; i < limit; i++) {
            arr.add(serializeNodeTree(sw, elara, nodes.get(i), Math.max(1, maxDepth), new HashSet<>()));
        }
        root.add("recipes", arr);
        root.addProperty("summaryText", summarizeHumanReadable(sw, elara, target));
        return root.toString();
    }

    public static String summarizeHumanReadable(ServerWorld sw, ElaraEntity elara, Item target) {
        List<UniversalRecipeNode> nodes = findRecipesFor(sw, target);
        if (nodes.isEmpty()) {
            return "「" + WorkUtil.displayName(target) + "」没有合成/加工配方（通常通过探索挖掘、生物掉落或战利品箱获取）";
        }
        UniversalRecipeNode best = nodes.get(0);
        StringBuilder sb = new StringBuilder();
        sb.append("「").append(WorkUtil.displayName(target)).append("」×").append(best.outputCount())
          .append(" 可通过【").append(best.stationName()).append("】(").append(best.recipeTypeId()).append(") 制作，原料：");
        List<String> parts = new ArrayList<>();
        for (IngredientSlot slot : best.ingredients()) {
            Item p = slot.primary();
            if (p == Items.AIR) continue;
            int have = elara.countItem(p);
            parts.add(WorkUtil.displayName(p) + "×" + slot.count() + "(包内有" + have + ")");
        }
        sb.append(parts.isEmpty() ? "特殊动态原料" : String.join(" + ", parts));
        if (best.stationBlock() != null) {
            boolean nearby = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 16, st -> st.isOf(best.stationBlock()), null) != null;
            sb.append(nearby ? "（附近已有该工作方块！）" : "（附近16格暂无该工作方块）");
        }
        return sb.toString();
    }

    private static JsonObject serializeNodeTree(ServerWorld sw, ElaraEntity elara, UniversalRecipeNode node,
                                                int depthLeft, Set<Item> visited) {
        JsonObject o = new JsonObject();
        o.addProperty("recipeId", node.recipeId().toString());
        o.addProperty("type", node.recipeTypeId().toString());
        o.addProperty("station", node.stationName());
        o.addProperty("outputCount", node.outputCount());
        if (node.stationBlock() != null) {
            boolean nearby = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 16, s -> s.isOf(node.stationBlock()), null) != null;
            o.addProperty("stationBlockId", Registries.BLOCK.getId(node.stationBlock()).toString());
            o.addProperty("stationNearby", nearby);
        }

        JsonArray ings = new JsonArray();
        visited.add(node.outputItem());
        for (IngredientSlot slot : node.ingredients()) {
            Item p = slot.primary();
            if (p == Items.AIR) continue;
            JsonObject io = new JsonObject();
            io.addProperty("item", WorkUtil.displayName(p));
            io.addProperty("id", Registries.ITEM.getId(p).toString());
            io.addProperty("need", slot.count());
            io.addProperty("have", elara.countItem(p));
            if (depthLeft > 1 && elara.countItem(p) < slot.count() && !visited.contains(p)) {
                List<UniversalRecipeNode> subNodes = findRecipesFor(sw, p);
                if (!subNodes.isEmpty()) {
                    io.add("howToMake", serializeNodeTree(sw, elara, subNodes.get(0), depthLeft - 1, new HashSet<>(visited)));
                }
            }
            ings.add(io);
        }
        o.add("ingredients", ings);
        return o;
    }

    // --- Universal Extraction Internals ---

    private static List<ItemStack> extractOutputs(Recipe<?> recipe, World world, ContextParameterMap displayCtx) {
        List<ItemStack> results = new ArrayList<>();

        // 1. 1.21.2+ RecipeDisplay API (covers Shaped, Shapeless, Smelting, Blasting, Smoking, Stonecutting, Smithing, and modern mods!)
        try {
            for (RecipeDisplay d : recipe.getDisplays()) {
                ItemStack first = d.result().getFirst(displayCtx);
                if (first != null && !first.isEmpty()) {
                    results.add(first.copy());
                }
            }
        } catch (Throwable ignored) {}
        if (!results.isEmpty()) return results;

        // 2. Direct craft() probe for standard recipes
        try {
            if (recipe instanceof CraftingRecipe cr) {
                ItemStack out = cr.craft(CraftingRecipeInput.EMPTY, world.getRegistryManager());
                if (out != null && !out.isEmpty()) { results.add(out); return results; }
            } else if (recipe instanceof SingleStackRecipe sr) {
                ItemStack out = sr.craft(new SingleStackRecipeInput(ItemStack.EMPTY), world.getRegistryManager());
                if (out != null && !out.isEmpty()) { results.add(out); return results; }
            }
        } catch (Throwable ignored) {}

        // 3. Modded Recipe Reflection Fallback (Create ProcessingRecipe, FarmersDelight CookingPotRecipe, Mekanism, etc.)
        collectReflectiveOutputs(recipe, world, results);
        return results;
    }

    private static void collectReflectiveOutputs(Recipe<?> recipe, World world, List<ItemStack> outList) {
        Class<?> cls = recipe.getClass();
        String pkg = cls.getName();
        if (pkg.startsWith("java.")) return;

        // Try zero-arg or RegistryLookup result methods common across NeoForge/Fabric/Forge mods
        String[] methodNames = {
            "getResultItem", "getOutput", "result", "getResult", "results", "getResults", "getRollableResults"
        };
        for (String mn : methodNames) {
            for (Method m : cls.getMethods()) {
                if (!m.getName().equals(mn)) continue;
                try {
                    Object val = null;
                    if (m.getParameterCount() == 0) {
                        val = m.invoke(recipe);
                    } else if (m.getParameterCount() == 1 && m.getParameterTypes()[0].isAssignableFrom(world.getRegistryManager().getClass())) {
                        val = m.invoke(recipe, world.getRegistryManager());
                    }
                    extractItemStacksFromArbitraryObject(val, outList, 0);
                    if (!outList.isEmpty()) return;
                } catch (Throwable ignored) {}
            }
        }

        // Inspect fields up the modded class hierarchy (e.g. Create's ProcessingRecipe.results)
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
        if (obj instanceof ItemStack st) {
            if (!st.isEmpty()) out.add(st.copy());
            return;
        }
        if (obj instanceof Item item && item != Items.AIR) {
            out.add(new ItemStack(item));
            return;
        }
        if (obj instanceof RegistryEntry<?> re && re.value() instanceof Item item && item != Items.AIR) {
            out.add(new ItemStack(item));
            return;
        }
        if (obj instanceof Optional<?> opt) {
            opt.ifPresent(v -> extractItemStacksFromArbitraryObject(v, out, depth + 1));
            return;
        }
        if (obj instanceof Collection<?> col) {
            for (Object elem : col) extractItemStacksFromArbitraryObject(elem, out, depth + 1);
            return;
        }
        // Modded wrapper such as Create's ProcessingOutput (has getStack() / stack field)
        if (!obj.getClass().getName().startsWith("java.") && !obj.getClass().getName().startsWith("net.minecraft.")) {
            for (Method m : obj.getClass().getMethods()) {
                if (m.getParameterCount() == 0 && m.getReturnType() == ItemStack.class) {
                    try {
                        Object s = m.invoke(obj);
                        if (s instanceof ItemStack st && !st.isEmpty()) {
                            out.add(st.copy());
                            return;
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    private static List<IngredientSlot> extractIngredients(Recipe<?> recipe) {
        Map<Item, IngredientSlot> merged = new LinkedHashMap<>();
        List<Ingredient> rawIngs = new ArrayList<>();
        try {
            rawIngs.addAll(recipe.getIngredientPlacement().getIngredients());
        } catch (Throwable ignored) {}

        // Fallback for modded recipes whose custom IngredientPlacement is empty
        if (rawIngs.isEmpty()) {
            collectReflectiveIngredients(recipe, rawIngs);
        }

        for (Ingredient ing : rawIngs) {
            if (ing == null || ing.isEmpty()) continue;
            List<Item> alts = ing.getMatchingItems().map(RegistryEntry::value).filter(i -> i != Items.AIR).toList();
            if (alts.isEmpty()) continue;
            Item key = alts.get(0);
            IngredientSlot prev = merged.get(key);
            if (prev == null) {
                merged.put(key, new IngredientSlot(alts, 1));
            } else {
                merged.put(key, new IngredientSlot(prev.alternatives(), prev.count() + 1));
            }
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
                            for (Object e : col) {
                                if (e instanceof Ingredient ing) out.add(ing);
                            }
                        }
                    } catch (Throwable ignored) {}
                }
            }
            if (!out.isEmpty()) return;
            cur = cur.getSuperclass();
        }
    }

    private static Block resolveStationBlock(Recipe<?> recipe, Identifier typeId, ContextParameterMap displayCtx) {
        // 1. Check RecipeDisplay.craftingStation() first!
        try {
            for (RecipeDisplay d : recipe.getDisplays()) {
                ItemStack st = d.craftingStation().getFirst(displayCtx);
                if (st != null && !st.isEmpty() && st.getItem() instanceof BlockItem bi) {
                    return bi.getBlock();
                }
            }
        } catch (Throwable ignored) {}

        // 2. Vanilla + popular Modpack RecipeType -> Workstation Block mapping
        String full = typeId.toString();
        switch (full) {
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
        String[] guesses = {
            path,
            "mechanical_" + path.replace("ing", ""),
            "mechanical_press",
            "mechanical_mixer",
            "mechanical_saw",
            "deployer",
            "crushing_wheel",
            "millstone",
            path + "_machine",
            path + "_chamber",
            path + "_pot",
            path + "_board",
            path + "_table"
        };
        if ("create".equals(ns)) {
            if (path.contains("press")) return getBlockOrNull(ns, "mechanical_press");
            if (path.contains("mix") || path.contains("compact")) return getBlockOrNull(ns, "mechanical_mixer");
            if (path.contains("crush")) return getBlockOrNull(ns, "crushing_wheel");
            if (path.contains("mill")) return getBlockOrNull(ns, "millstone");
            if (path.contains("cut")) return getBlockOrNull(ns, "mechanical_saw");
            if (path.contains("deploy") || path.contains("item_application")) return getBlockOrNull(ns, "deployer");
            if (path.contains("CRAFT") || path.contains("mechanical_crafting")) return getBlockOrNull(ns, "mechanical_crafter");
        }
        for (String g : guesses) {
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
        if (stationBlock != null && stationBlock != Blocks.AIR) {
            return stationBlock.getName().getString();
        }
        return typeId.getNamespace() + ":" + typeId.getPath();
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
