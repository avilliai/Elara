package xyz.apollodorus.elara.entity.work;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.AbstractCookingRecipe;
import net.minecraft.recipe.Ingredient;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.ElaraEntity.Task;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Complete Minecraft Survival Tech-Tree &amp; Prerequisite Dependency Planner!
 *
 * <p>Solves multi-step survival chains automatically instead of failing or staring at blocks:
 * <ul>
 *   <li><b>Diamond / Gold / Redstone / Emerald Ore</b> -&gt; requires {@code iron_pickaxe}
 *       -&gt; requires {@code 3 iron_ingot + 2 stick}
 *       -&gt; {@code iron_ingot} requires smelting {@code raw_iron} + {@code Furnace (8 cobblestone)} + {@code Fuel (coal / planks)}
 *       -&gt; {@code raw_iron} requires {@code stone_pickaxe} -&gt; requires {@code 3 cobblestone + 2 stick}
 *       -&gt; {@code cobblestone} requires {@code wooden_pickaxe} -&gt; requires {@code logs -> planks + sticks}!</li>
 *   <li><b>Obsidian / Ancient Debris</b> -&gt; requires {@code diamond_pickaxe} -&gt; {@code 3 diamond + 2 stick}!</li>
 *   <li><b>Smelted Goods (Iron/Gold/Copper Ingots, Cooked Meat, Glass, Charcoal, Bricks)</b> -&gt; automatically gathers
 *       raw ingredient + 8 stone for a Furnace + Coal/Wood for Fuel, then starts {@link xyz.apollodorus.elara.entity.goal.SmeltInFurnaceGoal}!</li>
 * </ul>
 */
public final class SurvivalTechPlanner {
    private SurvivalTechPlanner() {}

    public enum Status { READY_NOW, STEP_QUEUED, BLOCKED }
    public record PlanOutcome(Status status, String detail) {}

    /**
     * Determines the minimum pickaxe Item needed to harvest drops from {@code st} (works for BOTH vanilla
     * {@code BlockTags.NEEDS_*_TOOL} AND arbitrary modded ores via {@link ItemStack#isSuitableFor} probing!).
     */
    public static Item requiredPickaxeFor(BlockState st) {
        if (st == null || !st.isToolRequired()) return null;
        Item[] ladder = {
            Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE,
            Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE
        };
        for (Item pick : ladder) {
            if (new ItemStack(pick).isSuitableFor(st)) return pick;
        }
        if (st.isIn(BlockTags.NEEDS_DIAMOND_TOOL)) return Items.DIAMOND_PICKAXE;
        if (st.isIn(BlockTags.NEEDS_IRON_TOOL)) return Items.IRON_PICKAXE;
        if (st.isIn(BlockTags.NEEDS_STONE_TOOL)) return Items.STONE_PICKAXE;
        if (st.isIn(BlockTags.PICKAXE_MINEABLE)) return Items.WOODEN_PICKAXE;
        return null;
    }

    /**
     * Called when Elara wants to harvest {@code blockState} (e.g. {@code diamond_ore}) but lacks a high-enough pickaxe!
     * Automatically plans &amp; queues the next concrete prerequisite step (mining iron, mining 8 stone for furnace,
     * mining coal for fuel, smelting in furnace, or crafting the pickaxe).
     */
    public static PlanOutcome planForHarvestingBlock(ServerWorld sw, ElaraEntity elara, BlockState blockState) {
        if (WorkUtil.canAnyOwnedToolHarvest(elara, blockState)) {
            return new PlanOutcome(Status.READY_NOW, "已有合适工具");
        }
        Item reqPick = requiredPickaxeFor(blockState);
        if (reqPick == null) return new PlanOutcome(Status.READY_NOW, "无需特殊镐子");

        String blockName = blockState.getBlock().getName().getString();
        return planForItem(sw, elara, reqPick, 1, "挖「" + blockName + "」需要「" + WorkUtil.displayName(reqPick) + "」", new HashSet<>());
    }

    /**
     * Recursively plans &amp; triggers the immediate next executable survival step to acquire {@code count} of {@code targetItem}.
     */
    public static PlanOutcome planForItem(ServerWorld sw, ElaraEntity elara, Item targetItem, int count) {
        return planForItem(sw, elara, targetItem, Math.max(1, count), "制作/获取「" + WorkUtil.displayName(targetItem) + "」", new HashSet<>());
    }

    private static PlanOutcome planForItem(ServerWorld sw, ElaraEntity elara, Item targetItem, int neededCount,
                                           String rootReason, Set<Item> visiting) {
        if (targetItem == null) return new PlanOutcome(Status.BLOCKED, "未知目标物品");
        if (!visiting.add(targetItem)) return new PlanOutcome(Status.BLOCKED, "合成依赖环路");

        try {
            int have = elara.countItem(targetItem);
            if (have >= neededCount) {
                return new PlanOutcome(Status.READY_NOW, "背包已有足够的" + WorkUtil.displayName(targetItem));
            }
            int missingCount = neededCount - have;

            // 0. Special handling for Tiered Pickaxes (Wooden -> Stone -> Iron -> Diamond)
            if (targetItem == Items.WOODEN_PICKAXE) {
                return planWoodenPickaxe(sw, elara, rootReason);
            }
            if (targetItem == Items.STONE_PICKAXE) {
                return planStonePickaxe(sw, elara, rootReason, visiting);
            }
            if (targetItem == Items.IRON_PICKAXE) {
                return planIronPickaxe(sw, elara, rootReason, visiting);
            }
            if (targetItem == Items.DIAMOND_PICKAXE) {
                return planDiamondPickaxe(sw, elara, rootReason, visiting);
            }

            // 1. Try direct Crafting, Stonecutting, or Smithing Transform right now if ingredients are already in inventory!
            CraftUtil.Result directCraft = CraftUtil.craft(elara, targetItem, missingCount);
            if (directCraft.ok() && elara.countItem(targetItem) >= neededCount) {
                return new PlanOutcome(Status.READY_NOW, "已直接合成" + WorkUtil.displayName(targetItem));
            }
            if (xyz.apollodorus.elara.modpack.ModpackRecipeInspector.tryStonecut(sw, elara, targetItem, missingCount)
                    && elara.countItem(targetItem) >= neededCount) {
                return new PlanOutcome(Status.READY_NOW, "已用切石机切出" + WorkUtil.displayName(targetItem));
            }
            if (xyz.apollodorus.elara.modpack.ModpackRecipeInspector.trySmithingTransform(sw, elara, targetItem)
                    && elara.countItem(targetItem) >= neededCount) {
                return new PlanOutcome(Status.READY_NOW, "已在锻造台升级出" + WorkUtil.displayName(targetItem));
            }

            // 2. Is targetItem produced by Furnace Smelting (e.g. iron_ingot, gold_ingot, cooked_beef, glass, charcoal, modded ingots)?
            AbstractCookingRecipe smeltRecipe = SmeltUtil.findSmeltRecipe(sw, targetItem);
            if (smeltRecipe != null) {
                return planSmeltingChain(sw, elara, targetItem, neededCount, null, rootReason, visiting);
            }

            // 3. Is targetItem a Furnace itself? (Needs 8 stone crafting materials!)
            if (targetItem == Items.FURNACE) {
                return planFurnaceAcquisition(sw, elara, rootReason, visiting);
            }

            // 4. Universal Modpack & Multi-Station Recursive Recipe Graph (Crafting, Stonecutting, Smithing, Create/Modded Machines!)
            var universalRecipes = xyz.apollodorus.elara.modpack.ModpackRecipeInspector.findRecipesFor(sw, targetItem);
            if (!universalRecipes.isEmpty() && visiting.size() <= Math.max(3, xyz.apollodorus.elara.config.ConfigManager.get().behavior.craftMaxDepth + 1)) {
                for (var recipeNode : universalRecipes) {
                    if (recipeNode.ingredients().isEmpty()) continue;
                    int batches = Math.max(1, (missingCount + recipeNode.outputCount() - 1) / recipeNode.outputCount());
                    boolean possibleBranch = true;

                    for (var slot : recipeNode.ingredients()) {
                        int needIng = slot.count() * batches;
                        int ownedAlt = countAnyAlternative(elara, slot.alternatives());
                        if (ownedAlt >= needIng) continue;

                        PlanOutcome branchOut = null;
                        for (Item alt : slot.alternatives()) {
                            if (visiting.contains(alt)) continue;
                            PlanOutcome attempt = planForItem(sw, elara, alt, elara.countItem(alt) + (needIng - ownedAlt), rootReason, visiting);
                            if (attempt.status != Status.BLOCKED) {
                                branchOut = attempt;
                                break;
                            }
                            if (branchOut == null) branchOut = attempt;
                        }
                        if (branchOut == null || branchOut.status == Status.BLOCKED) {
                            possibleBranch = false;
                            break;
                        }
                        if (branchOut.status == Status.STEP_QUEUED) {
                            return branchOut;
                        }
                    }

                    if (!possibleBranch) continue;

                    // All ingredients for this recipeNode are now in Elara's backpack!
                    if (CraftUtil.craft(elara, targetItem, missingCount).ok()
                            || xyz.apollodorus.elara.modpack.ModpackRecipeInspector.tryStonecut(sw, elara, targetItem, missingCount)
                            || xyz.apollodorus.elara.modpack.ModpackRecipeInspector.trySmithingTransform(sw, elara, targetItem)) {
                        return new PlanOutcome(Status.READY_NOW, "已备齐前置材料并制成" + WorkUtil.displayName(targetItem));
                    }

                    // Modded custom processing station (e.g. modded crusher/alloy smelter/cooking pot/Create press):
                    if (!recipeNode.isVanillaExecutable()) {
                        var stRes = xyz.apollodorus.elara.modpack.ModpackRecipeInspector.tryInteractModdedStation(sw, elara, recipeNode, missingCount);
                        if (stRes.produced()) {
                            return new PlanOutcome(Status.READY_NOW, stRes.message());
                        }
                        if (stRes.handled()) {
                            speakThrottled(elara, sw, stRes.message());
                            return new PlanOutcome(Status.BLOCKED, stRes.message());
                        }
                        return new PlanOutcome(Status.BLOCKED,
                            xyz.apollodorus.elara.modpack.ModpackRecipeInspector.summarizeHumanReadable(sw, elara, targetItem));
                    }
                }
            }

            // 5. Is targetItem a gatherable world block/ore (e.g. raw_iron, coal, cobblestone, diamond, oak_log, sand, modded ore)?
            return planWorldGather(sw, elara, targetItem, missingCount, rootReason, visiting);
        } finally {
            visiting.remove(targetItem);
        }
    }

    private static PlanOutcome planWoodenPickaxe(ServerWorld sw, ElaraEntity elara, String reason) {
        if (WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE)) return new PlanOutcome(Status.READY_NOW, "已有镐子");
        CraftUtil.craftAnyPlanks(elara, 5);
        CraftUtil.ensureSticks(elara, 2);
        if (CraftUtil.craft(elara, Items.WOODEN_PICKAXE, 1).ok()) {
            elara.notifyToolUpgraded();
            return new PlanOutcome(Status.READY_NOW, "已合成木镐");
        }
        if (queueNearestBlockTask(sw, elara, WorkUtil::isLog, Task.chop(2))) {
            speakThrottled(elara, sw, reason + "，我先去旁边砍两块木头搓把木镐起步~");
            return new PlanOutcome(Status.STEP_QUEUED, "去砍木头制作木镐");
        }
        return new PlanOutcome(Status.BLOCKED, reason + "，但周围没树且包里没木头，分我一块原木或一把镐子就能开工啦~");
    }

    private static PlanOutcome planStonePickaxe(ServerWorld sw, ElaraEntity elara, String reason, Set<Item> visiting) {
        if (WorkUtil.canAnyOwnedToolHarvest(elara, Blocks.IRON_ORE.getDefaultState())) {
            return new PlanOutcome(Status.READY_NOW, "已有石镐或更高等级镐子");
        }
        // Need 1 Wooden Pickaxe first if we lack 3 stone
        int haveStone = CraftUtil.countStoneCraftingMaterials(elara);
        if (haveStone < 3) {
            if (!WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE)) {
                PlanOutcome wp = planWoodenPickaxe(sw, elara, reason);
                if (wp.status != Status.READY_NOW) return wp;
            }
            if (queueStoneMining(sw, elara, 3 - haveStone)) {
                speakThrottled(elara, sw, reason + "，我先挖几块石头升级成石镐~");
                return new PlanOutcome(Status.STEP_QUEUED, "挖掘圆石制作石镐");
            }
            return new PlanOutcome(Status.BLOCKED, "附近没找到可挖的石头做石镐");
        }
        if (!CraftUtil.ensureSticks(elara, 2)) {
            if (queueNearestBlockTask(sw, elara, WorkUtil::isLog, Task.chop(1))) {
                speakThrottled(elara, sw, "石头够做石镐啦，我去砍块木头做镐柄木棍~");
                return new PlanOutcome(Status.STEP_QUEUED, "砍木头做木棍");
            }
            return new PlanOutcome(Status.BLOCKED, "包里有圆石做石镐，但缺 2 根木棍（附近没树），借我两根木棍嘛~");
        }
        if (CraftUtil.craft(elara, Items.STONE_PICKAXE, 1).ok()) {
            elara.notifyToolUpgraded();
            return new PlanOutcome(Status.READY_NOW, "已做好石镐");
        }
        return new PlanOutcome(Status.BLOCKED, "合成石镐失败");
    }

    private static PlanOutcome planIronPickaxe(ServerWorld sw, ElaraEntity elara, String reason, Set<Item> visiting) {
        if (WorkUtil.canAnyOwnedToolHarvest(elara, Blocks.DIAMOND_ORE.getDefaultState())) {
            return new PlanOutcome(Status.READY_NOW, "已有铁镐或更高等级镐子");
        }
        // If we already have >= 3 iron ingots, just ensure sticks & craft!
        if (elara.countItem(Items.IRON_INGOT) >= 3) {
            if (!CraftUtil.ensureSticks(elara, 2)) {
                if (queueNearestBlockTask(sw, elara, WorkUtil::isLog, Task.chop(1))) {
                    speakThrottled(elara, sw, "铁锭齐啦，我去砍块木头做木棍就能合成铁镐~");
                    return new PlanOutcome(Status.STEP_QUEUED, "砍木头做木棍");
                }
                return new PlanOutcome(Status.BLOCKED, "我已经攒够 3 块铁锭啦，就差 2 根木棍合成铁镐（洞里没树），借我两根木棍或一块木板嘛~");
            }
            if (CraftUtil.craft(elara, Items.IRON_PICKAXE, 1).ok()) {
                elara.notifyToolUpgraded();
                SpeechBus.speak(elara, "铁镐做好啦！现在可以去挖钻石和金矿咯~");
                return new PlanOutcome(Status.READY_NOW, "已合成铁镐");
            }
        }
        // Otherwise run the full Smelting Chain for 3 IRON_INGOT (with IRON_PICKAXE as automatic follow-up craft!)
        return planSmeltingChain(sw, elara, Items.IRON_INGOT, 3, Items.IRON_PICKAXE, reason, visiting);
    }

    private static PlanOutcome planDiamondPickaxe(ServerWorld sw, ElaraEntity elara, String reason, Set<Item> visiting) {
        if (WorkUtil.canAnyOwnedToolHarvest(elara, Blocks.OBSIDIAN.getDefaultState())) {
            return new PlanOutcome(Status.READY_NOW, "已有钻石镐");
        }
        if (elara.countItem(Items.DIAMOND) < 3) {
            PlanOutcome ironFirst = planIronPickaxe(sw, elara, reason, visiting);
            if (ironFirst.status != Status.READY_NOW) return ironFirst;
            return planWorldGather(sw, elara, Items.DIAMOND, 3 - elara.countItem(Items.DIAMOND), reason, visiting);
        }
        if (!CraftUtil.ensureSticks(elara, 2)) {
            if (queueNearestBlockTask(sw, elara, WorkUtil::isLog, Task.chop(1))) {
                return new PlanOutcome(Status.STEP_QUEUED, "砍木头做钻石镐木棍");
            }
            return new PlanOutcome(Status.BLOCKED, "钻石够做钻石镐啦，就差 2 根木棍~");
        }
        if (CraftUtil.craft(elara, Items.DIAMOND_PICKAXE, 1).ok()) {
            elara.notifyToolUpgraded();
            return new PlanOutcome(Status.READY_NOW, "已合成钻石镐");
        }
        return new PlanOutcome(Status.BLOCKED, "合成钻石镐失败");
    }

    /**
     * Full Smelting Dependency Solver:
     * Raw Ore/Food -> Stone/Wooden Pickaxe -> 8 Cobblestone for Furnace -> Coal/Wood Fuel -> Physical SmeltInFurnaceGoal!
     */
    private static PlanOutcome planSmeltingChain(ServerWorld sw, ElaraEntity elara, Item outputItem, int targetTotal,
                                                 Item craftAfter, String reason, Set<Item> visiting) {
        if (elara.getActiveSmeltJob() != null) {
            return new PlanOutcome(Status.STEP_QUEUED, "正在熔炉旁烧制中");
        }
        int haveOut = elara.countItem(outputItem);
        BlockPos nearbyFurnace = SmeltUtil.findNearestFurnace(sw, elara.getBlockPos(), 14, outputItem);
        haveOut += SmeltUtil.countOutputInFurnace(sw, nearbyFurnace, outputItem);
        int stillNeed = targetTotal - haveOut;
        if (stillNeed <= 0 && nearbyFurnace == null) {
            return new PlanOutcome(Status.READY_NOW, "已有足够" + WorkUtil.displayName(outputItem));
        }

        // Step A: Ensure enough Raw Material (e.g. raw_iron for iron_ingot)
        int haveRaw = SmeltUtil.countMatchingRawInput(sw, elara, outputItem);
        if (haveRaw < stillNeed) {
            Item rawItem = SmeltUtil.getRawSourceFor(outputItem);
            if (rawItem == null) {
                AbstractCookingRecipe r = SmeltUtil.findSmeltRecipe(sw, outputItem);
                RegistryEntry<Item> first = r != null ? r.ingredient().getMatchingItems().findFirst().orElse(null) : null;
                rawItem = first != null ? first.value() : null;
            }
            if (rawItem != null) {
                PlanOutcome rawPlan = planWorldGather(sw, elara, rawItem, stillNeed - haveRaw, reason + "（先收集原料烧炼）", visiting);
                if (rawPlan.status != Status.READY_NOW) return rawPlan;
            }
        }

        // Step B: Ensure compatible Furnace/Blast Furnace/Smoker exists nearby OR craft it!
        Block reqStation = SmeltUtil.requiredStationFor(sw, outputItem);
        if (nearbyFurnace == null && elara.countItem(reqStation.asItem()) == 0) {
            if (reqStation == Blocks.FURNACE) {
                PlanOutcome furPlan = planFurnaceAcquisition(sw, elara, reason + "（需要熔炉烧制" + WorkUtil.displayName(outputItem) + "）", visiting);
                if (furPlan.status != Status.READY_NOW) return furPlan;
            } else {
                PlanOutcome stPlan = planForItem(sw, elara, reqStation.asItem(), 1,
                    reason + "（需要「" + WorkUtil.displayName(reqStation.asItem()) + "」加工" + WorkUtil.displayName(outputItem) + "）", visiting);
                if (stPlan.status != Status.READY_NOW) return stPlan;
            }
        }

        // Step C: Ensure Fuel (Coal Ore -> Wood Logs)!
        boolean reserveStick = craftAfter != null;
        if (SmeltUtil.estimateFuelSmeltCapacity(elara, reserveStick) <= 0) {
            // 1. Prefer mining nearby Coal Ore!
            if (WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE)
                    && queueNearestBlockTask(sw, elara, st -> st.isOf(Blocks.COAL_ORE) || st.isOf(Blocks.DEEPSLATE_COAL_ORE),
                        Task.obtain(Items.COAL, 2))) {
                speakThrottled(elara, sw, "烧「" + WorkUtil.displayName(outputItem) + "」还得用煤炭当燃料，我去把旁边的煤矿挖下来~");
                return new PlanOutcome(Status.STEP_QUEUED, "去挖煤炭作为熔炉燃料");
            }
            // 2. Fallback: chop nearby logs for wood/charcoal fuel!
            if (queueNearestBlockTask(sw, elara, WorkUtil::isLog, Task.chop(2))) {
                speakThrottled(elara, sw, "附近没见着煤矿，我去砍两块木头给熔炉当燃料烧「" + WorkUtil.displayName(outputItem) + "」~");
                return new PlanOutcome(Status.STEP_QUEUED, "去砍木头作为熔炉燃料");
            }
            return new PlanOutcome(Status.BLOCKED, "原料和熔炉都备好啦，但附近没煤矿也没树木当燃料，给我两块煤炭或木板就能立刻开炉烧「"
                + WorkUtil.displayName(outputItem) + "」啦~");
        }

        // Step D: Raw Input + Furnace + Fuel are ALL READY -> Start physical SmeltInFurnaceGoal!
        SmeltUtil.SmeltResult sr = SmeltUtil.startPhysicalSmelt(elara, outputItem, targetTotal, craftAfter);
        if (sr.ok()) {
            speakThrottled(elara, sw, "原料、熔炉和燃料都齐啦，我先把「" + WorkUtil.displayName(outputItem) + "」烧出来~");
            return new PlanOutcome(Status.STEP_QUEUED, "正在熔炉烧制" + WorkUtil.displayName(outputItem));
        }
        return new PlanOutcome(Status.BLOCKED, sr.missing() != null ? sr.missing() : "无法启动熔炉烧制");
    }

    private static PlanOutcome planFurnaceAcquisition(ServerWorld sw, ElaraEntity elara, String reason, Set<Item> visiting) {
        if (elara.countItem(Items.FURNACE) > 0) return new PlanOutcome(Status.READY_NOW, "已有熔炉");
        int haveStone = CraftUtil.countStoneCraftingMaterials(elara);
        if (haveStone < 8) {
            if (!WorkUtil.hasTool(elara, WorkUtil.ToolKind.PICKAXE)) {
                PlanOutcome wp = planWoodenPickaxe(sw, elara, reason);
                if (wp.status != Status.READY_NOW) return wp;
            }
            int needStone = 8 - haveStone;
            if (queueStoneMining(sw, elara, needStone)) {
                speakThrottled(elara, sw, "烧矿得先造个熔炉，我还差 " + needStone + " 块圆石，先就地挖几块石头~");
                return new PlanOutcome(Status.STEP_QUEUED, "挖掘" + needStone + "块石头制作熔炉");
            }
            return new PlanOutcome(Status.BLOCKED, "需要 8 块圆石造熔炉，但周围没找到可挖的岩石");
        }
        if (CraftUtil.craft(elara, Items.FURNACE, 1).ok()) {
            return new PlanOutcome(Status.READY_NOW, "已用8块石头合成熔炉");
        }
        return new PlanOutcome(Status.BLOCKED, "合成熔炉失败");
    }

    private static PlanOutcome planWorldGather(ServerWorld sw, ElaraEntity elara, Item rawItem, int needCount,
                                               String reason, Set<Item> visiting) {
        // Check what tool tier is needed to harvest rawItem's source block!
        BlockState sampleBlock = sampleSourceBlockFor(rawItem);
        if (sampleBlock != null && !WorkUtil.canAnyOwnedToolHarvest(elara, sampleBlock)) {
            Item reqPick = requiredPickaxeFor(sampleBlock);
            if (reqPick != null && !visiting.contains(reqPick)) {
                PlanOutcome pickPlan = planForItem(sw, elara, reqPick, 1, reason, visiting);
                if (pickPlan.status != Status.READY_NOW) return pickPlan;
            }
        }

        Task gatherTask = Task.obtain(rawItem, needCount);
        if (xyz.apollodorus.elara.entity.goal.WorkGoal.isGettable(gatherTask)
                && xyz.apollodorus.elara.entity.goal.WorkGoal.hasNearbyTarget(elara, gatherTask)) {
            if (pushPriorityTask(elara, gatherTask)) {
                speakThrottled(elara, sw, reason + "，我先去把旁边的「" + WorkUtil.displayName(rawItem) + "」采过来~");
            }
            return new PlanOutcome(Status.STEP_QUEUED, "去采集" + WorkUtil.displayName(rawItem));
        }
        return new PlanOutcome(Status.BLOCKED, "附近没找到可见的「" + WorkUtil.displayName(rawItem) + "」矿脉或资源");
    }

    private static int countAnyAlternative(ElaraEntity elara, java.util.List<Item> alts) {
        int total = 0;
        for (Item alt : alts) total += elara.countItem(alt);
        return total;
    }

    private static BlockState sampleSourceBlockFor(Item rawItem) {
        if (rawItem == Items.DIAMOND) return Blocks.DIAMOND_ORE.getDefaultState();
        if (rawItem == Items.EMERALD) return Blocks.EMERALD_ORE.getDefaultState();
        if (rawItem == Items.REDSTONE) return Blocks.REDSTONE_ORE.getDefaultState();
        if (rawItem == Items.RAW_GOLD) return Blocks.GOLD_ORE.getDefaultState();
        if (rawItem == Items.RAW_IRON) return Blocks.IRON_ORE.getDefaultState();
        if (rawItem == Items.RAW_COPPER) return Blocks.COPPER_ORE.getDefaultState();
        if (rawItem == Items.LAPIS_LAZULI) return Blocks.LAPIS_ORE.getDefaultState();
        if (rawItem == Items.COAL) return Blocks.COAL_ORE.getDefaultState();
        if (rawItem == Items.COBBLESTONE || rawItem == Items.COBBLED_DEEPSLATE) return Blocks.STONE.getDefaultState();
        if (rawItem == Items.OBSIDIAN) return Blocks.OBSIDIAN.getDefaultState();
        // Modded ore reverse-lookup (e.g. create:raw_zinc -> create:zinc_ore, techreborn:raw_tin -> tin_ore)
        Block moddedOre = xyz.apollodorus.elara.entity.goal.WorkGoal.findSampleModdedOreBlock(rawItem);
        if (moddedOre != null) return moddedOre.getDefaultState();
        return null;
    }

    private static boolean queueStoneMining(ServerWorld sw, ElaraEntity elara, int count) {
        BlockPos deepslate = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 14,
            s -> s.isOf(Blocks.STONE) || s.isOf(Blocks.COBBLESTONE), null);
        Item stoneTarget = (deepslate != null) ? Items.COBBLESTONE : Items.COBBLED_DEEPSLATE;
        BlockPos check = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 14,
            s -> s.isOf(Blocks.STONE) || s.isOf(Blocks.COBBLESTONE) || s.isOf(Blocks.DEEPSLATE) || s.isOf(Blocks.COBBLED_DEEPSLATE), null);
        if (check == null) return false;
        return pushPriorityTask(elara, Task.obtain(stoneTarget, Math.max(1, count)));
    }

    private static boolean queueNearestBlockTask(ServerWorld sw, ElaraEntity elara,
                                                 java.util.function.Predicate<BlockState> pred, Task task) {
        Set<BlockPos> exclude = new HashSet<>();
        for (int tries = 0; tries < 18; tries++) {
            BlockPos found = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 22, pred, exclude);
            if (found == null) return false;
            BlockState st = sw.getBlockState(found);
            if (WorkUtil.isLog(st) && !WorkUtil.isNaturalTreeLog(sw, found)) {
                exclude.add(found);
                continue;
            }
            if (WorkUtil.isOre(st) && !WorkUtil.isCaveVisible(sw, elara, found)) {
                exclude.add(found);
                continue;
            }
            return pushPriorityTask(elara, task);
        }
        return false;
    }

    /** Returns {@code true} only if the task was newly queued (false if an identical task is already waiting). */
    private static boolean pushPriorityTask(ElaraEntity elara, Task task) {
        for (Task existing : elara.getTasks()) {
            if (existing.kind == task.kind && existing.item == task.item) return false;
        }
        elara.setActiveTask(null);
        elara.getTasks().add(0, task);
        return true;
    }

    private static final Map<UUID, Long> LAST_PLAN_SPEECH_TICK = new ConcurrentHashMap<>();
    private static final Map<UUID, String> LAST_PLAN_SPEECH_TEXT = new ConcurrentHashMap<>();
    private static void speakThrottled(ElaraEntity elara, ServerWorld sw, String msg) {
        long now = sw.getTime();
        Long prev = LAST_PLAN_SPEECH_TICK.get(elara.getUuid());
        String prevMsg = LAST_PLAN_SPEECH_TEXT.get(elara.getUuid());
        long minGap = msg.equals(prevMsg) ? 900L : 240L;
        if (prev == null || now - prev >= minGap) {
            LAST_PLAN_SPEECH_TICK.put(elara.getUuid(), now);
            LAST_PLAN_SPEECH_TEXT.put(elara.getUuid(), msg);
            SpeechBus.speak(elara, msg);
        }
    }
}
