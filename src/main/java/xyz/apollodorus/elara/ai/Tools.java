package xyz.apollodorus.elara.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BedPart;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.ElaraEntity.Task;
import xyz.apollodorus.elara.entity.goal.BuildStructureGoal;
import xyz.apollodorus.elara.entity.goal.ExpeditionGoal;
import xyz.apollodorus.elara.entity.goal.OperateStationGoal;
import xyz.apollodorus.elara.entity.goal.WorkGoal;
import xyz.apollodorus.elara.entity.work.ActionExecutor;
import xyz.apollodorus.elara.entity.work.BlueprintManager;
import xyz.apollodorus.elara.entity.work.BoatUtil;
import xyz.apollodorus.elara.entity.work.ContainerInteractUtil;
import xyz.apollodorus.elara.entity.work.CraftUtil;
import xyz.apollodorus.elara.entity.work.ItemAppraiser;
import xyz.apollodorus.elara.entity.work.SmeltUtil;
import xyz.apollodorus.elara.entity.work.SurvivalTechPlanner;
import xyz.apollodorus.elara.entity.work.WorkUtil;
import xyz.apollodorus.elara.modpack.FakePlayerBridge;
import xyz.apollodorus.elara.modpack.LearnedKnowledgeStore;
import xyz.apollodorus.elara.modpack.ModpackIntrospector;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Full "Play Together" tool surface exposed to Elara's LLM brain.
 * Every call executes safely on the server thread and returns compact JSON.
 */
public final class Tools {
    private Tools() {}

    public static JsonArray definitions() {
        JsonArray arr = new JsonArray();
        arr.add(fn("follow_player", "跟着玩家一起走、过来汇合、回到玩家身边时使用（会自动解除停留/驻守/外派并立刻赶回）。", emptyParams()));
        arr.add(fn("stop_moving", "仅当玩家明确要求『停在原地不动/原地等待』时使用；若玩家说『自己逛逛/到处转转』请调用 start_expedition(mode='roam')，切勿用此工具！", emptyParams()));
        arr.add(fn("guard_area", "留守在当前位置约15格内看家/守点（优先于跟随；让你跟上时自动解除）。", emptyParams()));
        arr.add(fn("mine_ore", "去附近挖矿石。", countParam("数量，不填默认16")));
        arr.add(fn("chop_logs", "去附近砍树收集原木。", countParam("数量，不填默认16")));
        arr.add(fn("harvest_crops", "收割附近成熟农作物并自动补种。", emptyParams()));
        arr.add(fn("hunt_food", "锁定附近可食用的被动动物（猪/牛/羊/鸡）协助狩猎获取食材。", emptyParams()));
        arr.add(fn("obtain_item", "帮玩家弄某样东西：背包有就直接给，没有就去附近采集或推导前置原料合成。",
            itemCountParams("物品名（中/英），如 铁、煤、钻石、木头、小麦、圆石", "数量，不填自动默认")));
        arr.add(fn("craft_item", "用背包材料合成工具/方块/装备（自动补木板木棍等中间料）。",
            itemCountParams("要合成的物品名，如 铁镐、火把、工作台、箱子、鱼竿", "数量，默认1")));
        arr.add(fn("smelt_item", "使用附近熔炉自动放入原料与燃料进行烧炼，并取出已烧好的成品。", emptyParams()));
        arr.add(fn("share_supplies", "主动检查背包，把玩家当前需要的实用补给（食物、火把、工具或方块）递给他。",
            categoryParams("补给类别：food(食物), torch(火把), tool(工具), any(自动选)")));
        arr.add(fn("give_items_to_player", "把背包里指定的某样物品递给玩家。",
            itemCountParams("物品名（中/英）", "数量")));
        arr.add(fn("remember_need", "记住玩家要找的东西，之后逛图遇到就顺手收。",
            itemCountParams("物品名", "想要的数量")));
        arr.add(fn("inspect_surroundings", "仔细侦察周围环境：列出附近可见矿石、箱子、熔炉、床、村庄、动物与威胁。", emptyParams()));
        arr.add(fn("set_home", "把当前位置记为家/基地。", emptyParams()));
        arr.add(fn("set_combat", "开启或关闭战斗护卫。", enabledParam()));
        arr.add(fn("set_gather", "开启或关闭空闲顺手采集。", enabledParam()));
        arr.add(fn("board_boat", "坐上附近最近的船，和玩家一起乘船赶路。", emptyParams()));
        arr.add(fn("leave_boat", "从船上下来。", emptyParams()));
        arr.add(fn("go_fishing", "去附近水边钓会儿鱼（没鱼竿够料会自动现做）。", emptyParams()));
        arr.add(fn("tend_farm", "去打理自家菜地补种种子。", emptyParams()));
        arr.add(fn("sleep_now", "找附近的一张空床躺下打个盹。", emptyParams()));
        arr.add(fn("unleash_astral_form", "主动进入认真作战状态（二形态，危险或玩家想看时用）。", emptyParams()));
        arr.add(fn("avoid_item", "把某物品加入采集黑名单，以后不再顺手采集。", itemOnlyParams("物品名")));
        arr.add(fn("allow_item", "把某物品移出采集黑名单。", itemOnlyParams("物品名")));

        JsonObject useItemProps = new JsonObject();
        useItemProps.add("item", prop("string", "物品名（食物、药水、牛奶桶、水桶）"));
        arr.add(fn("use_item", "使用背包里的食物/药水/水桶自救或恢复。", object(useItemProps)));

        JsonObject pillarProps = new JsonObject();
        pillarProps.add("height", prop("integer", "垫高格数（1-5）"));
        arr.add(fn("build_pillar", "原地垫方块登高或脱困。", object(pillarProps)));

        JsonObject placeProps = new JsonObject();
        placeProps.add("item", prop("string", "方块或设施名（如 火把、工作台、圆石）"));
        placeProps.add("x", prop("integer", "可选目标X"));
        placeProps.add("y", prop("integer", "可选目标Y"));
        placeProps.add("z", prop("integer", "可选目标Z"));
        arr.add(fn("place_block", "在身边或指定坐标放置方块、火把或工作台。", object(placeProps)));

        arr.add(fn("emergency_shelter", "危急时自动把原木变木板并就地迅速搭一个带门和照明的临时庇护所。", emptyParams()));

        JsonObject chestProps = new JsonObject();
        chestProps.add("action", prop("string", "deposit(存入杂物) 或 withdraw(取出指定物品)"));
        chestProps.add("item", prop("string", "物品名（withdraw必填）"));
        chestProps.add("count", prop("integer", "数量"));
        arr.add(fn("interact_chest", "和身旁的箱子存取物资。", object(chestProps)));

        arr.add(fn("evaluate_inventory", "检查并自动换上背包里最好的护甲/装备，并返回背包摘要。", emptyParams()));

        JsonObject buildProps = new JsonObject();
        buildProps.add("blueprint", prop("string", "蓝图名：modern_villa(现代豪华双层别墅)/cozy_cottage(精致斜顶田园木屋)/japanese_house(和风庭院宅邸)/greenhouse(玻璃阳光温室)/cabin(小木屋)/tower(瞭望哨塔)/warehouse(工棚凉亭)/pen(牧场围栏)/bridge(搭桥)/platform(平台)/stairs_up(上阶梯)/stairs_down(下矿阶梯)/wall(围墙) 或已学会的自定义蓝图名"));
        buildProps.add("size", prop("integer", "可选尺寸/长度/高度（如房屋边长7、塔高9、桥长12）"));
        buildProps.add("material", prop("string", "可选主建材名称（如 石砖/云杉木板/圆石/深板岩砖，留空自动用背包木板与石头）"));
        arr.add(fn("build_structure", "按内置参数化蓝图或玩家教过的自定义蓝图动手建造结构（自动平整空间并从背包拿方块逐格搭建）。", object(buildProps)));

        JsonObject learnBuildProps = new JsonObject();
        learnBuildProps.add("name", prop("string", "给这个结构起个名字（如 哨塔、小亭子）"));
        learnBuildProps.add("radius", prop("integer", "扫描半径（默认4，范围2-10）"));
        arr.add(fn("learn_structure", "扫描并记住玩家身边刚搭好的建筑结构，保存成蓝图以后随时能复刻建造。", object(learnBuildProps)));

        JsonObject stationProps = new JsonObject();
        stationProps.add("block", prop("string", "方块名或ID（如 摇杆/手摇曲柄/create:hand_crank/拉杆；留空则取玩家准星看着的方块）"));
        stationProps.add("mode", prop("string", "操作方式：hold_use(持续右键，适合摇杆)/pulse_use(间隔右键)/sneak_use(潜行右键)/attack(左键敲击)"));
        stationProps.add("interval_ticks", prop("integer", "操作间隔tick（默认按知识库或5tick）"));
        stationProps.add("duration_seconds", prop("integer", "持续秒数（0或留空表示一直守着操作直到被叫停）"));
        arr.add(fn("operate_block_station", "走到指定方块或模组机关旁（如机械动力手摇曲柄、阀门、拉杆等）守着持续操作。", object(stationProps)));

        JsonObject modItemProps = new JsonObject();
        modItemProps.add("item", prop("string", "模组物品/枪械/法杖名称或ID（留空则直接用当前主手物品）"));
        modItemProps.add("mode", prop("string", "right_click(直接右键激发) 或 charge_release(蓄力松开)"));
        arr.add(fn("use_modded_item", "装备并使用任意原版或整合包拓展物品（枪械、法杖、主动饰品等）。", object(modItemProps)));

        arr.add(fn("inspect_modded_stuff", "查看背包与玩家手中的整合包物品ID、周围模组方块以及已掌握的技能知识库。", emptyParams()));

        JsonObject recipeProps = new JsonObject();
        recipeProps.add("item", prop("string", "要查询配方链的原版或整合包物品名/注册ID"));
        recipeProps.add("depth", prop("integer", "递归展开前置层级（默认3，范围1-5）"));
        arr.add(fn("inspect_recipe_chain", "读取服务端全部原版与整合包配方表（工作台/熔炉/高炉/切石机/锻造台/机械动力等模组机器），返回指定物品如何制作及包内已有材料情况。", object(recipeProps)));

        JsonObject saveSkillProps = new JsonObject();
        saveSkillProps.add("id", prop("string", "物品或方块的注册ID（如 create:hand_crank 或 tacz:modern_kinetic_gun）"));
        saveSkillProps.add("category", prop("string", "block_station | ranged_weapon | melee_weapon | accessory | utility_item"));
        saveSkillProps.add("mode", prop("string", "hold_use | pulse_use | sneak_use | attack | charge_release | passive_curio"));
        saveSkillProps.add("interval_ticks", prop("integer", "推荐触发间隔tick（如曲柄4、半自动枪10）"));
        saveSkillProps.add("note", prop("string", "简短用法笔记"));
        arr.add(fn("save_learned_skill", "把玩家教你的整合包机关/枪械/饰品用法永久记入知识库。", object(saveSkillProps)));

        JsonObject expProps = new JsonObject();
        expProps.add("mode", prop("string", "roam(自己到处逛逛/大范围散步观光并留意村庄矿脉，结束后自动回来) | scout(分头向前侦察探路并汇报发现) | raid(自主推进清剿下界要塞/刷怪笼/据点并搜刮战利品)"));
        expProps.add("target", prop("string", "可选探索目标描述（如 下界要塞、刷怪笼、前方洞穴）"));
        expProps.add("direction", prop("string", "可选方向：forward(玩家朝向，默认)/north/south/east/west"));
        expProps.add("distance", prop("integer", "探索推进距离（默认72格，范围24-140）"));
        expProps.add("duration_seconds", prop("integer", "最长外派秒数（默认75秒，结束后自动返回玩家身边汇报）"));
        arr.add(fn("start_expedition", "当玩家让你『自己逛逛吧/到处转转』(mode='roam')、分头探索探路(mode='scout')或去把前面的地狱要塞/据点刷了(mode='raid')时调用！", object(expProps)));

        JsonObject qProps = new JsonObject();
        qProps.add("action", prop("string", "队列操作：list(查看当前队列) | add(追加到队尾) | add_front(插队到队首立即优先) | add_batch(一次性按顺序排入多个步骤) | move_up(把index项上移) | move_down(把index项下移) | remove(取消index项) | clear(清空整个队列)"));
        qProps.add("kind", prop("string", "任务类型（add/add_front 必填）：mine(挖矿) | chop(砍树) | harvest(收庄稼) | obtain(收集某物品) | build(建造蓝图) | explore(探索:roam/scout/raid) | fish(钓鱼) | farm(打理农田) | smelt(熔炉烧炼) | guard(原地驻守) | follow(跟随同行)"));
        qProps.add("param", prop("string", "可选参数：obtain填物品名(如 钻石/铁锭)，build填蓝图名(modern_villa/cozy_cottage/japanese_house/greenhouse/cabin/tower/bridge/wall/platform/warehouse/pen/stairs_down)，explore填模式(roam/scout/raid)"));
        qProps.add("count", prop("integer", "数量/尺寸/探索距离/钓鱼秒数"));
        qProps.add("index", prop("integer", "任务序号（从0开始，remove/move_up/move_down 使用）"));
        JsonObject batchItemProps = new JsonObject();
        batchItemProps.add("kind", prop("string", "mine|chop|harvest|obtain|build|explore|fish|farm|smelt|guard|follow"));
        batchItemProps.add("param", prop("string", "物品名/蓝图名/探索模式"));
        batchItemProps.add("count", prop("integer", "数量/距离/尺寸"));
        JsonObject batchArr = new JsonObject();
        batchArr.addProperty("type", "array");
        batchArr.addProperty("description", "add_batch 专用：按先后顺序排列的任务数组，如先砍树再挖矿再建小屋再跟随");
        batchArr.add("items", object(batchItemProps));
        qProps.add("tasks", batchArr);
        arr.add(fn("manage_task_queue", "统一管理与面板同步的任务队列！当玩家一口气交代多件事（例如『先砍树、再挖矿、然后搭个小木屋、最后跟我走』）或想查看/调整/清空任务队列时优先调用。", object(qProps)));
        return arr;
    }

    public static String execute(MinecraftServer server, ElaraEntity elara, ServerPlayerEntity owner,
                                 String name, JsonObject args) {
        return onServer(server, () -> {
            if (owner != null && elara.getOwnerUuid() == null) elara.setOwnerUuid(owner.getUuid());
            switch (name) {
                case "follow_player":
                case "come_to_player":
                    recallToOwner(elara, owner);
                    return ok();
                case "stop_moving":
                    if (elara.getExpedition() != null
                            && "roam".equalsIgnoreCase(elara.getExpedition().mode)
                            && elara.getExpedition().stepIndex <= 1) {
                        return "{\"ok\":true,\"roaming\":true}";
                    }
                    elara.setFollowing(false);
                    elara.clearTask();
                    elara.getNavigation().stop();
                    return ok();
                case "guard_area":
                    elara.setGarrison(elara.getBlockPos());
                    elara.setFollowing(false);
                    elara.getNavigation().stop();
                    return ok();
                case "mine_ore": {
                    Task t = Task.mine(count(args, ConfigManager.get().behavior.defaultGatherCount));
                    elara.enqueueTask(t);
                    return queued(elara, t);
                }
                case "chop_logs": {
                    Task t = Task.chop(count(args, ConfigManager.get().behavior.defaultGatherCount));
                    elara.enqueueTask(t);
                    return queued(elara, t);
                }
                case "harvest_crops": {
                    Task t = Task.harvest();
                    elara.enqueueTask(t);
                    return queued(elara, t);
                }
                case "hunt_food":
                    return huntFood(elara);
                case "obtain_item":
                    return obtain(elara, args);
                case "craft_item":
                    return craft(elara, args);
                case "smelt_item":
                case "interact_furnace":
                    return smeltNearby(elara);
                case "share_supplies":
                    return shareSupplies(elara, owner, str(args, "category"));
                case "remember_need":
                    return remember(elara, args);
                case "give_items_to_player":
                    return give(elara, args);
                case "inspect_surroundings":
                    return inspectSurroundings(elara);
                case "set_home":
                    elara.setHomePos(elara.getBlockPos());
                    return ok();
                case "set_combat":
                    elara.setCombatEnabled(enabled(args, true));
                    return "{\"ok\":true,\"combat\":" + elara.isCombatEnabled() + "}";
                case "set_gather":
                    elara.setGatherEnabled(enabled(args, true));
                    return "{\"ok\":true,\"gather\":" + elara.isGatherEnabled() + "}";
                case "board_boat":
                    return "{\"ok\":true,\"boarded\":" + BoatUtil.boardNearest(elara, 8.0) + "}";
                case "leave_boat":
                    return "{\"ok\":true,\"left\":" + BoatUtil.disembark(elara) + "}";
                case "go_fishing":
                    return goFishing(elara);
                case "tend_farm":
                    elara.setFreeRoam(1200);
                    return "{\"ok\":true,\"hasHome\":" + (elara.getHomePos() != null) + ",\"hasSeeds\":" + hasSeeds(elara) + "}";
                case "sleep_now":
                    return sleepNow(elara);
                case "unleash_astral_form":
                    return "{\"ok\":" + elara.tryDeployDomain() + ",\"formTwo\":" + elara.isFormTwo() + "}";
                case "avoid_item": {
                    Item item = WorkUtil.resolveItem(str(args, "item"));
                    if (item == null) return err("不认识这个物品");
                    elara.addGatherBlacklist(item);
                    elara.getNeeds().remove(item);
                    return "{\"ok\":true,\"avoided\":\"" + WorkUtil.displayName(item) + "\"}";
                }
                case "allow_item": {
                    Item item = WorkUtil.resolveItem(str(args, "item"));
                    if (item == null) return err("不认识这个物品");
                    return "{\"ok\":true,\"wasAvoided\":" + elara.removeGatherBlacklist(item) + "}";
                }
                case "use_item": {
                    Item item = WorkUtil.resolveItem(str(args, "item"));
                    if (item == null) return err("找不到指定物品");
                    return "{\"ok\":" + ActionExecutor.useItem(elara, item) + "}";
                }
                case "build_pillar": {
                    int h = args != null && args.has("height") ? Math.max(1, Math.min(5, args.get("height").getAsInt())) : 2;
                    return "{\"ok\":" + ActionExecutor.scaffoldPillar(elara, h) + "}";
                }
                case "place_block": {
                    Item item = WorkUtil.resolveItem(str(args, "item"));
                    if (item == null) return err("找不到指定物品");
                    BlockPos p = (args != null && args.has("x") && args.has("y") && args.has("z"))
                        ? new BlockPos(args.get("x").getAsInt(), args.get("y").getAsInt(), args.get("z").getAsInt())
                        : elara.getBlockPos().offset(elara.getHorizontalFacing());
                    return "{\"ok\":" + ActionExecutor.placeBlockAt(elara, p, item) + "}";
                }
                case "emergency_shelter":
                    return "{\"ok\":" + ActionExecutor.buildSimpleShelter(elara) + "}";
                case "interact_chest":
                    return interactChest(elara, args);
                case "evaluate_inventory": {
                    int up = elara.evaluateAndEquipBest();
                    return "{\"ok\":true,\"upgraded\":" + up + ",\"summary\":\"" + ItemAppraiser.summarizeInventory(elara).replace('"', ' ') + "\"}";
                }
                case "build_structure":
                    return startBuildStructure(elara, owner, args);
                case "learn_structure":
                    return learnStructure(elara, owner, args);
                case "operate_block_station":
                    return startOperateStation(elara, owner, args);
                case "use_modded_item":
                    return useModdedItemNow(elara, args);
                case "inspect_modded_stuff":
                    return ModpackIntrospector.inspectModdedEnvironment(elara, owner);
                case "inspect_recipe_chain": {
                    if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return err("世界不可用");
                    Item target = WorkUtil.resolveItem(str(args, "item"));
                    int depth = (args != null && args.has("depth") && args.get("depth").isJsonPrimitive())
                        ? Math.clamp(args.get("depth").getAsInt(), 1, 5) : 3;
                    return xyz.apollodorus.elara.modpack.ModpackRecipeInspector.inspectRecipeChainJson(sw, elara, target, depth);
                }
                case "save_learned_skill":
                    return saveLearnedSkill(args);
                case "start_expedition":
                    return startExpedition(elara, owner, args);
                case "manage_task_queue":
                    return manageTaskQueue(elara, owner, args);
                default:
                    return "{\"ok\":false,\"error\":\"unknown tool\"}";
            }
        });
    }

    // --- Play-Together Tool Implementations ---

    /**
     * Unconditionally clears blocking jobs/expeditions/garrison/roam flags, re-enables following,
     * and actively navigates or teleports Elara right back to {@code owner}!
     */
    public static void recallToOwner(ElaraEntity elara, ServerPlayerEntity owner) {
        if (elara == null) return;
        if (owner != null) elara.setOwnerUuid(owner.getUuid());
        if (elara.isSleeping()) elara.wakeUp();
        elara.clearTask();
        elara.clearGarrison();
        elara.clearSelfBusy();
        elara.setFreeRoam(0);
        elara.setIdleWorking(false);
        elara.setLeadingChest(false);
        elara.setFollowing(true);

        if (owner != null && owner.isAlive() && !owner.isSpectator()) {
            double tpDist = ConfigManager.get().behavior.teleportDistance;
            if (elara.getEntityWorld() != owner.getEntityWorld() && owner.getEntityWorld() instanceof ServerWorld destSw) {
                elara.teleport(destSw, owner.getX(), owner.getY(), owner.getZ(), java.util.Set.of(), owner.getYaw(), 0.0f, false);
            } else if (elara.squaredDistanceTo(owner) > tpDist * tpDist) {
                elara.getNavigation().stop();
                elara.requestTeleport(owner.getX(), owner.getY(), owner.getZ());
            } else {
                elara.getNavigation().startMovingTo(owner, ConfigManager.get().behavior.moveSpeed * 1.4);
            }
        }
    }

    private static String huntFood(ElaraEntity elara) {
        List<AnimalEntity> animals = elara.getEntityWorld().getEntitiesByClass(
            AnimalEntity.class, elara.getBoundingBox().expand(18.0),
            a -> a.isAlive() && !a.isBaby() && (a instanceof net.minecraft.entity.passive.PigEntity
                || a instanceof net.minecraft.entity.passive.CowEntity
                || a instanceof net.minecraft.entity.passive.SheepEntity
                || a instanceof net.minecraft.entity.passive.ChickenEntity));
        if (animals.isEmpty()) return "{\"ok\":false,\"reason\":\"附近没有可狩猎的动物\"}";
        AnimalEntity nearest = animals.get(0);
        double best = elara.squaredDistanceTo(nearest);
        for (AnimalEntity a : animals) {
            double d = elara.squaredDistanceTo(a);
            if (d < best) { best = d; nearest = a; }
        }
        elara.markAssistTarget(nearest);
        elara.setTarget(nearest);
        return "{\"ok\":true,\"target\":\"" + nearest.getName().getString() + "\"}";
    }

    private static String shareSupplies(ElaraEntity elara, ServerPlayerEntity owner, String category) {
        if (owner == null) return err("找不到玩家");
        String cat = category == null ? "any" : category.toLowerCase();
        var inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (st.isEmpty()) continue;
            boolean isFood = st.contains(DataComponentTypes.FOOD)
                && !st.isOf(Items.ROTTEN_FLESH) && !st.isOf(Items.SPIDER_EYE) && !st.isOf(Items.PUFFERFISH);
            boolean isTorch = st.isOf(Items.TORCH) || st.isOf(Items.SOUL_TORCH);
            boolean isTool = ItemAppraiser.isWeaponLike(st, "") || st.isOf(Items.IRON_PICKAXE) || st.isOf(Items.DIAMOND_PICKAXE) || st.isOf(Items.STONE_PICKAXE);

            boolean match = switch (cat) {
                case "food" -> isFood;
                case "torch" -> isTorch;
                case "tool" -> isTool;
                default -> (owner.getHungerManager().getFoodLevel() <= 14 && isFood) || isTorch || isFood;
            };
            if (match) {
                int giveCnt = isTool ? 1 : Math.min(st.getCount(), isTorch ? 8 : 4);
                int given = elara.giveToOwner(st.getItem(), giveCnt);
                if (given > 0) {
                    return "{\"ok\":true,\"item\":\"" + WorkUtil.displayName(st.getItem()) + "\",\"given\":" + given + "}";
                }
            }
        }
        return "{\"ok\":false,\"reason\":\"背包里暂时没有合适的补给\"}";
    }

    public static String smeltNearbyPublic(ElaraEntity elara) { return smeltNearby(elara); }

    private static String smeltNearby(ElaraEntity elara) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return err("世界不可用");
        if (elara.getActiveSmeltJob() != null) {
            return "{\"ok\":false,\"reason\":\"已经在熔炉旁烧制中了\"}";
        }
        // Auto-detect smeltable raw ore/food in Elara's inventory and run the Furnace + Fuel + Smelt chain (capped to 8 items per batch = 1 coal)!
        Item[] candidates = {
            Items.IRON_INGOT, Items.GOLD_INGOT, Items.COPPER_INGOT,
            Items.COOKED_BEEF, Items.COOKED_PORKCHOP, Items.COOKED_MUTTON, Items.COOKED_CHICKEN, Items.GLASS
        };
        for (Item out : candidates) {
            int rawCnt = SmeltUtil.countMatchingRawInput(sw, elara, out);
            if (rawCnt > 0) {
                int batch = Math.min(rawCnt, 8);
                var plan = SurvivalTechPlanner.planForItem(sw, elara, out, elara.countItem(out) + batch);
                return "{\"ok\":" + (plan.status() != SurvivalTechPlanner.Status.BLOCKED)
                    + ",\"detail\":\"" + plan.detail().replace('"', ' ') + "\"}";
            }
        }
        // Fallback: auto-detect ANY modded smeltable/blastable/smokable raw ore or food in Elara's inventory!
        Item moddedOut = SmeltUtil.findAnySmeltableOutputInInventory(sw, elara);
        if (moddedOut != null) {
            int rawCnt = SmeltUtil.countMatchingRawInput(sw, elara, moddedOut);
            if (rawCnt > 0) {
                int batch = Math.min(rawCnt, 8);
                var plan = SurvivalTechPlanner.planForItem(sw, elara, moddedOut, elara.countItem(moddedOut) + batch);
                return "{\"ok\":" + (plan.status() != SurvivalTechPlanner.Status.BLOCKED)
                    + ",\"detail\":\"" + plan.detail().replace('"', ' ') + "\"}";
            }
        }
        List<BlockPos> furnaces = ContainerInteractUtil.findNearbyFurnaces(sw, elara.getBlockPos(), 12);
        if (!furnaces.isEmpty()) {
            String res = ContainerInteractUtil.interactWithFurnace(sw, furnaces.get(0), elara);
            return "{\"ok\":true,\"result\":\"" + res.replace('"', ' ') + "\"}";
        }
        return err("背包里暂时没有需要烧炼的粗矿或生肉");
    }

    private static String sleepNow(ElaraEntity elara) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return err("世界不可用");
        BlockPos bed = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 16, st -> st.isIn(BlockTags.BEDS), null);
        if (bed == null) return "{\"ok\":false,\"reason\":\"附近16格内没看到床\"}";
        BlockState st = sw.getBlockState(bed);
        if (st.contains(BedBlock.PART) && st.contains(BedBlock.FACING) && st.get(BedBlock.PART) == BedPart.FOOT) {
            bed = bed.offset(st.get(BedBlock.FACING));
        }
        elara.clearTask();
        boolean started = xyz.apollodorus.elara.entity.CompanionImmersionManager.startExternalBedNap(sw, elara, bed);
        if (!started) return "{\"ok\":false,\"reason\":\"那张床现在不方便睡\"}";
        return "{\"ok\":true,\"sleeping\":true}";
    }

    public static String inspectSurroundings(ElaraEntity elara) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return "{}";
        BlockPos pos = elara.getBlockPos();
        int ores = 0, logs = 0, chests = 0, furnaces = 0, beds = 0, crops = 0;
        for (BlockPos p : BlockPos.iterate(pos.add(-12, -5, -12), pos.add(12, 6, 12))) {
            BlockState st = sw.getBlockState(p);
            if (st.isAir()) continue;
            if (st.isIn(BlockTags.COAL_ORES) || st.isIn(BlockTags.IRON_ORES) || st.isIn(BlockTags.GOLD_ORES)
                || st.isIn(BlockTags.DIAMOND_ORES) || st.isIn(BlockTags.REDSTONE_ORES) || st.isIn(BlockTags.LAPIS_ORES)) ores++;
            else if (st.isIn(BlockTags.LOGS)) logs++;
            else if (st.isOf(Blocks.CHEST) || st.isOf(Blocks.BARREL)) chests++;
            else if (st.isOf(Blocks.FURNACE) || st.isOf(Blocks.BLAST_FURNACE) || st.isOf(Blocks.SMOKER)) furnaces++;
            else if (st.isIn(BlockTags.BEDS)) beds++;
            else if (st.isIn(BlockTags.CROPS)) crops++;
        }
        int hostiles = sw.getOtherEntities(elara, elara.getBoundingBox().expand(16), e -> e instanceof HostileEntity && e.isAlive()).size();
        int animals = sw.getEntitiesByClass(AnimalEntity.class, elara.getBoundingBox().expand(16), Entity::isAlive).size();
        int light = sw.getLightLevel(pos);
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("lightLevel", light);
        o.addProperty("oresNearby", ores);
        o.addProperty("logsNearby", logs);
        o.addProperty("cropsNearby", crops);
        o.addProperty("chestsNearby", chests);
        o.addProperty("furnacesNearby", furnaces);
        o.addProperty("bedsNearby", beds);
        o.addProperty("hostilesNearby", hostiles);
        o.addProperty("animalsNearby", animals);
        return o.toString();
    }

    public static String goFishingPublic(ElaraEntity elara, int ticks) {
        elara.setFreeRoam(Math.max(200, ticks));
        boolean hasRod = elara.countItem(Items.FISHING_ROD) > 0;
        boolean crafted = false;
        if (!hasRod && ConfigManager.get().behavior.autoCraft) {
            CraftUtil.Result r = CraftUtil.craft(elara, Items.FISHING_ROD, 1);
            if (r.ok()) { hasRod = true; crafted = true; craftFx(elara); }
        }
        return "{\"ok\":true,\"hasRod\":" + hasRod + ",\"craftedRod\":" + crafted + ",\"waterNearby\":" + hasNearbyWater(elara) + "}";
    }

    private static String goFishing(ElaraEntity elara) {
        return goFishingPublic(elara, 1200);
    }

    private static String interactChest(ElaraEntity elara, JsonObject args) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return err("操作失败");
        List<BlockPos> containers = ContainerInteractUtil.findNearbyContainers(sw, elara.getBlockPos(), 8);
        if (containers.isEmpty()) return err("附近没有箱子");
        BlockPos cPos = containers.get(0);
        String action = str(args, "action");
        if ("withdraw".equalsIgnoreCase(action)) {
            Item item = WorkUtil.resolveItem(str(args, "item"));
            if (item == null) return err("找不到指定物品");
            int cnt = args != null && args.has("count") ? args.get("count").getAsInt() : 1;
            return "{\"ok\":true,\"taken\":" + ContainerInteractUtil.takeItemFromContainer(sw, cPos, elara, item, cnt) + "}";
        }
        Item item = str(args, "item") != null ? WorkUtil.resolveItem(str(args, "item")) : null;
        int cnt = args != null && args.has("count") ? args.get("count").getAsInt() : 64;
        return "{\"ok\":true,\"deposited\":" + ContainerInteractUtil.depositItemToContainer(sw, cPos, elara, item, cnt) + "}";
    }

    private static String obtain(ElaraEntity elara, JsonObject args) {
        Item item = WorkUtil.resolveItem(str(args, "item"));
        if (item == null) return err("不认识这个物品");
        elara.removeGatherBlacklist(item);
        int fallback = WorkGoal.isGettable(Task.obtain(item, 1)) ? ConfigManager.get().behavior.defaultGatherCount : 1;
        int want = count(args, fallback);
        int given = elara.countItem(item) > 0 ? elara.giveToOwner(item, Math.min(elara.countItem(item), want)) : 0;
        int remaining = want - given;
        if (remaining <= 0) return "{\"ok\":true,\"gave\":" + given + "}";

        if (elara.getEntityWorld() instanceof ServerWorld sw) {
            var plan = SurvivalTechPlanner.planForItem(sw, elara, item, remaining);
            if (plan.status() == SurvivalTechPlanner.Status.READY_NOW && elara.countItem(item) > 0) {
                int more = elara.giveToOwner(item, Math.min(elara.countItem(item), remaining));
                return "{\"ok\":true,\"gave\":" + (given + more) + ",\"crafted\":true}";
            }
            if (plan.status() == SurvivalTechPlanner.Status.STEP_QUEUED) {
                // Keep final obtain goal at tail of queue so she hands it over when all prerequisites complete!
                Task finalTask = Task.obtain(item, remaining);
                boolean alreadyTail = elara.getTasks().stream().anyMatch(x -> x.kind == Task.Kind.OBTAIN && x.item == item);
                if (!alreadyTail && WorkGoal.isGettable(finalTask)) {
                    elara.enqueueTask(finalTask);
                }
                return "{\"ok\":true,\"gave\":" + given + ",\"techPlan\":\"" + plan.detail().replace('"', ' ') + "\"}";
            }
            if (plan.status() == SurvivalTechPlanner.Status.BLOCKED && !WorkGoal.isGettable(Task.obtain(item, remaining))) {
                return "{\"ok\":false,\"reason\":\"" + plan.detail().replace('"', ' ') + "\"}";
            }
        }

        Task t = Task.obtain(item, remaining);
        if (!WorkGoal.isGettable(t)) {
            return "{\"ok\":true,\"gave\":" + given + ",\"canSource\":false}";
        }
        boolean nearby = WorkGoal.hasNearbyTarget(elara, t);
        elara.enqueueTask(t);
        return "{\"ok\":true,\"gave\":" + given + ",\"willGather\":" + remaining + ",\"nearby\":" + nearby + "}";
    }

    private static String craft(ElaraEntity elara, JsonObject args) {
        Item item = WorkUtil.resolveItem(str(args, "item"));
        if (item == null) return err("不认识这个物品");
        if (!ConfigManager.get().behavior.autoCraft) return err("合成未开启");
        int want = count(args, 1);
        CraftUtil.Result r = CraftUtil.craft(elara, item, want);
        if (r.ok()) {
            craftFx(elara);
            MemoryStore.record(elara, "一起做了" + WorkUtil.displayName(item) + "。");
            return "{\"ok\":true,\"crafted\":" + r.crafted() + ",\"item\":\"" + WorkUtil.displayName(item) + "\"}";
        }
        // If missing smelted/mined sub-ingredients (e.g. iron_pickaxe missing smelted iron_ingot + furnace + coal!), run SurvivalTechPlanner!
        if (elara.getEntityWorld() instanceof ServerWorld sw) {
            var plan = SurvivalTechPlanner.planForItem(sw, elara, item, elara.countItem(item) + want);
            if (plan.status() == SurvivalTechPlanner.Status.READY_NOW) {
                craftFx(elara);
                return "{\"ok\":true,\"crafted\":" + want + ",\"item\":\"" + WorkUtil.displayName(item) + "\"}";
            }
            return "{\"ok\":" + (plan.status() == SurvivalTechPlanner.Status.STEP_QUEUED)
                + ",\"crafted\":0,\"item\":\"" + WorkUtil.displayName(item)
                + "\",\"plan\":\"" + plan.detail().replace('"', ' ') + "\"}";
        }
        return "{\"ok\":false,\"crafted\":0,\"missing\":\"" + (r.missing() == null ? "" : r.missing()) + "\"}";
    }

    private static void craftFx(ElaraEntity elara) {
        elara.swingHand(Hand.MAIN_HAND);
        if (elara.getEntityWorld() instanceof ServerWorld sw) {
            sw.spawnParticles(ParticleTypes.END_ROD, elara.getX(), elara.getY() + 1.0, elara.getZ(), 10, 0.35, 0.45, 0.35, 0.03);
            sw.playSound(null, elara.getX(), elara.getY(), elara.getZ(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.NEUTRAL, 0.7f, 1.45f);
        }
    }

    private static String remember(ElaraEntity elara, JsonObject args) {
        Item item = WorkUtil.resolveItem(str(args, "item"));
        if (item == null) return err("不认识这个物品");
        elara.removeGatherBlacklist(item);
        elara.addNeed(item, count(args, 1));
        return ok();
    }

    private static String give(ElaraEntity elara, JsonObject args) {
        Item item = WorkUtil.resolveItem(str(args, "item"));
        if (item == null) return err("不认识这个物品");
        return "{\"ok\":true,\"gave\":" + elara.giveToOwner(item, count(args, elara.countItem(item))) + "}";
    }

    private static String queued(ElaraEntity elara, Task t) {
        return "{\"ok\":true,\"nearby\":" + WorkGoal.hasNearbyTarget(elara, t) + "}";
    }

    // --- Building, Station Duty & Modpack Extensibility Implementations ---

    public static String startBuildStructure(ElaraEntity elara, ServerPlayerEntity owner, JsonObject args) {
        String bpName = str(args, "blueprint");
        int size = (args != null && args.has("size") && args.get("size").isJsonPrimitive()) ? args.get("size").getAsInt() : 0;
        String material = str(args, "material");
        BlueprintManager.Blueprint bp = BlueprintManager.resolve(bpName, size, material);
        if (bp == null) {
            return err("未知蓝图，可用：" + String.join("/", BlueprintManager.listAvailableNames()));
        }
        BlockPos anchor = owner != null ? owner.getBlockPos() : elara.getBlockPos();
        Direction facing = owner != null ? owner.getHorizontalFacing() : elara.getHorizontalFacing();
        elara.setStationDuty(null);
        elara.setActiveBuildJob(new BuildStructureGoal.BuildJob(bp, anchor, facing));
        return "{\"ok\":true,\"building\":\"" + bp.name() + "\",\"steps\":" + bp.steps().size() + "}";
    }

    public static String learnStructure(ElaraEntity elara, ServerPlayerEntity owner, JsonObject args) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return err("世界不可用");
        String name = str(args, "name");
        if (name == null || name.isBlank()) name = "learned_build";
        int radius = (args != null && args.has("radius") && args.get("radius").isJsonPrimitive()) ? args.get("radius").getAsInt() : 4;
        BlockPos origin = owner != null ? owner.getBlockPos() : elara.getBlockPos();
        Direction facing = owner != null ? owner.getHorizontalFacing() : elara.getHorizontalFacing();
        try {
            BlueprintManager.Blueprint bp = BlueprintManager.learnFromWorld(sw, origin, facing, radius, name);
            return "{\"ok\":true,\"learned\":\"" + bp.name() + "\",\"blocks\":" + bp.steps().size() + "}";
        } catch (Exception e) {
            return err(e.getMessage());
        }
    }

    public static String startOperateStation(ElaraEntity elara, ServerPlayerEntity owner, JsonObject args) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return err("世界不可用");
        String blockQuery = str(args, "block");
        BlockPos targetPos = null;

        // 1. If blank or "crosshair", use the block the player is currently looking at!
        if (owner != null && (blockQuery == null || blockQuery.isBlank() || "crosshair".equalsIgnoreCase(blockQuery))) {
            HitResult hit = owner.raycast(6.5, 0.0f, false);
            if (hit instanceof BlockHitResult bhr && !sw.getBlockState(bhr.getBlockPos()).isAir()) {
                targetPos = bhr.getBlockPos().toImmutable();
            }
        }

        // 2. Otherwise search within 16 blocks by Block ID or localized name
        if (targetPos == null && blockQuery != null && !blockQuery.isBlank()) {
            Block resolved = WorkUtil.resolveBlock(blockQuery);
            if (resolved != null) {
                targetPos = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 16, st -> st.isOf(resolved), null);
            }
            if (targetPos == null) {
                String q = blockQuery.trim().toLowerCase();
                targetPos = WorkUtil.findNearestBlock(sw, elara.getBlockPos(), 16, st -> {
                    String bid = Registries.BLOCK.getId(st.getBlock()).toString().toLowerCase();
                    String loc = st.getBlock().getName().getString().toLowerCase();
                    return bid.contains(q) || loc.contains(q);
                }, null);
            }
        }

        if (targetPos == null) {
            return err("附近 16 格内没找到对应机关方块（可对着它或报出方块名）");
        }

        Block block = sw.getBlockState(targetPos).getBlock();
        String idStr = Registries.BLOCK.getId(block).toString();
        String locName = block.getName().getString();
        var learned = LearnedKnowledgeStore.get(idStr);

        String mode = str(args, "mode");
        if (mode == null || mode.isBlank()) {
            mode = learned != null ? learned.mode : "hold_use";
        }
        int interval = (args != null && args.has("interval_ticks") && args.get("interval_ticks").isJsonPrimitive())
            ? Math.max(1, args.get("interval_ticks").getAsInt())
            : (learned != null ? learned.intervalTicks : 5);
        int durSec = (args != null && args.has("duration_seconds") && args.get("duration_seconds").isJsonPrimitive())
            ? args.get("duration_seconds").getAsInt() : 0;
        long endTick = durSec > 0 ? sw.getTime() + durSec * 20L : 0L;

        elara.setActiveBuildJob(null);
        elara.setStationDuty(new OperateStationGoal.StationDuty(targetPos, locName, mode, interval, endTick));
        return "{\"ok\":true,\"station\":\"" + locName + "\",\"id\":\"" + idStr + "\",\"mode\":\"" + mode + "\",\"intervalTicks\":" + interval + "}";
    }

    private static String useModdedItemNow(ElaraEntity elara, JsonObject args) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return err("世界不可用");
        String query = str(args, "item");
        if (query != null && !query.isBlank()) {
            Item targetItem = WorkUtil.resolveItem(query);
            if (targetItem != null) {
                var inv = elara.getInventory();
                for (int i = 0; i < inv.size(); i++) {
                    if (inv.getStack(i).isOf(targetItem)) {
                        ItemStack prev = elara.getEquippedStack(EquipmentSlot.MAINHAND);
                        elara.equipStack(EquipmentSlot.MAINHAND, inv.removeStack(i));
                        if (!prev.isEmpty()) inv.addStack(prev);
                        break;
                    }
                }
            }
        }
        String mode = str(args, "mode");
        boolean charge = "charge_release".equalsIgnoreCase(mode);
        boolean used = FakePlayerBridge.useHeldItem(sw, elara, elara.getTarget(), false, charge);
        return "{\"ok\":" + used + ",\"held\":\"" + elara.getEquippedStack(EquipmentSlot.MAINHAND).getName().getString() + "\"}";
    }

    private static String saveLearnedSkill(JsonObject args) {
        String id = str(args, "id");
        if (id == null || id.isBlank()) return err("缺少物品或方块注册ID");
        String cat = str(args, "category");
        if (cat == null || cat.isBlank()) cat = "block_station";
        String mode = str(args, "mode");
        if (mode == null || mode.isBlank()) mode = "hold_use";
        int interval = (args != null && args.has("interval_ticks") && args.get("interval_ticks").isJsonPrimitive())
            ? args.get("interval_ticks").getAsInt() : 5;
        String note = str(args, "note");
        LearnedKnowledgeStore.learn(id, cat, mode, interval, note);
        return "{\"ok\":true,\"saved\":\"" + id + "\"}";
    }

    public static String startExpedition(ElaraEntity elara, ServerPlayerEntity owner, JsonObject args) {
        elara.clearTask();
        return startExpeditionFromQueue(elara, owner, args);
    }

    /** Launches an expedition WITHOUT wiping remaining tasks in Elara's unified task queue! */
    public static String startExpeditionFromQueue(ElaraEntity elara, ServerPlayerEntity owner, JsonObject args) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return err("世界不可用");
        String mode = str(args, "mode");
        if (mode == null || mode.isBlank()) mode = "scout";
        String target = str(args, "target");
        String dirStr = str(args, "direction");
        Direction heading = (owner != null) ? owner.getHorizontalFacing() : elara.getHorizontalFacing();
        if (dirStr != null) {
            switch (dirStr.trim().toLowerCase()) {
                case "north", "北" -> heading = Direction.NORTH;
                case "south", "南" -> heading = Direction.SOUTH;
                case "east",  "东" -> heading = Direction.EAST;
                case "west",  "西" -> heading = Direction.WEST;
                default -> {}
            }
        }
        int dist = (args != null && args.has("distance") && args.get("distance").isJsonPrimitive())
            ? args.get("distance").getAsInt() : 72;
        int durSec = (args != null && args.has("duration_seconds") && args.get("duration_seconds").isJsonPrimitive())
            ? args.get("duration_seconds").getAsInt() : 75;
        long endTick = sw.getTime() + Math.clamp(durSec, 15, 300) * 20L;

        elara.setExpedition(new ExpeditionGoal.ExpeditionState(mode, target, elara.getBlockPos(), heading, dist, endTick));
        elara.setActivity("raid".equalsIgnoreCase(mode) ? "自主清剿探索中"
            : ("roam".equalsIgnoreCase(mode) ? "自由逛逛中" : "前方独立探路中"));
        return "{\"ok\":true,\"mode\":\"" + mode + "\",\"heading\":\"" + heading.asString() + "\",\"distance\":" + dist + "}";
    }

    /** Shared parser turning Panel UI or LLM task specs into a unified {@link Task}. */
    public static Task buildTaskFromSpec(String kindRaw, String param, int count) {
        if (kindRaw == null || kindRaw.isBlank()) return null;
        String k = kindRaw.trim().toLowerCase(java.util.Locale.ROOT);
        int defCnt = ConfigManager.get().behavior.defaultGatherCount;
        return switch (k) {
            case "mine", "挖矿" -> Task.mine(count > 0 ? count : defCnt);
            case "chop", "砍树" -> Task.chop(count > 0 ? count : defCnt);
            case "harvest", "收菜", "收庄稼" -> Task.harvest();
            case "obtain", "收集" -> {
                Item item = WorkUtil.resolveItem(param);
                yield item != null ? Task.obtain(item, count > 0 ? count : defCnt) : null;
            }
            case "build", "建造" -> Task.build(param == null || param.isBlank() ? "cabin" : param.trim(), Math.max(0, count));
            case "explore", "探索", "roam", "scout", "raid" -> {
                String mode = ("roam".equals(k) || "scout".equals(k) || "raid".equals(k))
                    ? k : (param == null || param.isBlank() ? "scout" : param.trim());
                yield Task.explore(mode, count > 0 ? count : 72);
            }
            case "fish", "钓鱼" -> Task.fish(count > 0 ? count : 60);
            case "farm", "农田", "种地" -> Task.farm();
            case "smelt", "烧炼", "熔炉" -> Task.smelt();
            case "guard", "驻守" -> Task.guard();
            case "follow", "跟随" -> Task.follow();
            default -> null;
        };
    }

    /** Unified LLM + UI Task Queue manager (supports list, add, add_front, add_batch, move_up, move_down, remove, clear). */
    public static String manageTaskQueue(ElaraEntity elara, ServerPlayerEntity owner, JsonObject args) {
        String action = str(args, "action");
        if (action == null || action.isBlank()) action = "list";
        String act = action.trim().toLowerCase(java.util.Locale.ROOT);
        int added = 0;

        switch (act) {
            case "add", "add_front" -> {
                String k = str(args, "kind");
                String p = str(args, "param");
                int cnt = (args != null && args.has("count") && args.get("count").isJsonPrimitive()) ? args.get("count").getAsInt() : 0;
                Task t = buildTaskFromSpec(k, p, cnt);
                if (t == null) return err("无法识别任务类型或物品名: " + k + " / " + p);
                if ("add_front".equals(act)) elara.enqueueTaskFront(t);
                else elara.enqueueTask(t);
                added = 1;
            }
            case "add_batch" -> {
                if (args != null && args.has("tasks") && args.get("tasks").isJsonArray()) {
                    for (var elem : args.getAsJsonArray("tasks")) {
                        if (!elem.isJsonObject()) continue;
                        JsonObject itemObj = elem.getAsJsonObject();
                        String k = str(itemObj, "kind");
                        String p = str(itemObj, "param");
                        int cnt = itemObj.has("count") && itemObj.get("count").isJsonPrimitive() ? itemObj.get("count").getAsInt() : 0;
                        Task t = buildTaskFromSpec(k, p, cnt);
                        if (t != null) { elara.enqueueTask(t); added++; }
                    }
                }
                if (added == 0) return err("任务数组为空或格式不正确");
            }
            case "remove", "cancel" -> {
                int idx = (args != null && args.has("index") && args.get("index").isJsonPrimitive()) ? args.get("index").getAsInt() : 0;
                if (!elara.cancelTask(idx)) return err("无效的任务序号: " + idx);
            }
            case "move_up" -> {
                int idx = (args != null && args.has("index") && args.get("index").isJsonPrimitive()) ? args.get("index").getAsInt() : 0;
                if (!elara.moveTask(idx, idx - 1)) return err("无法上移该任务");
            }
            case "move_down" -> {
                int idx = (args != null && args.has("index") && args.get("index").isJsonPrimitive()) ? args.get("index").getAsInt() : 0;
                if (!elara.moveTask(idx, idx + 1)) return err("无法下移该任务");
            }
            case "clear" -> elara.clearTask();
            case "list" -> {}
            default -> { return err("未知队列动作: " + action); }
        }

        // Push live queue snapshot to owner client if they have the Task Queue panel open!
        if (owner != null) {
            xyz.apollodorus.elara.platform.ElaraPlatform.sendToPlayer(owner,
                new xyz.apollodorus.elara.net.TaskQueueSyncPayload(
                    elara.getId(), elara.getActivity(), String.join("\n", elara.taskLabels())));
        }

        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("action", act);
        if (added > 0) out.addProperty("added", added);
        out.addProperty("size", elara.getTasks().size());
        JsonArray list = new JsonArray();
        for (String lbl : elara.taskLabels()) list.add(lbl);
        out.add("queue", list);
        return out.toString();
    }

    private static final Predicate<BlockState> IS_WATER = st -> st.getFluidState().isIn(FluidTags.WATER);
    private static boolean hasNearbyWater(ElaraEntity elara) {
        return WorkUtil.findNearestBlock(elara.getEntityWorld(), elara.getBlockPos(), ConfigManager.get().behavior.idleGatherRadius, IS_WATER, null) != null;
    }
    private static boolean hasSeeds(ElaraEntity elara) {
        return elara.countItem(Items.WHEAT_SEEDS) > 0 || elara.countItem(Items.CARROT) > 0
            || elara.countItem(Items.POTATO) > 0 || elara.countItem(Items.BEETROOT_SEEDS) > 0;
    }

    private static String str(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }
    private static int count(JsonObject o, int fallback) {
        try {
            if (o != null && o.has("count") && o.get("count").isJsonPrimitive()) {
                int c = o.get("count").getAsInt();
                if (c > 0) return Math.min(c, 256);
            }
        } catch (Exception ignored) {}
        return fallback;
    }
    private static boolean enabled(JsonObject o, boolean fallback) {
        try {
            if (o != null && o.has("enabled") && o.get("enabled").isJsonPrimitive()) return o.get("enabled").getAsBoolean();
        } catch (Exception ignored) {}
        return fallback;
    }
    private static String ok() { return "{\"ok\":true}"; }
    private static String err(String m) { return "{\"ok\":false,\"error\":\"" + m + "\"}"; }

    private static JsonObject fn(String name, String desc, JsonObject params) {
        JsonObject f = new JsonObject();
        f.addProperty("name", name); f.addProperty("description", desc); f.add("parameters", params);
        JsonObject t = new JsonObject();
        t.addProperty("type", "function"); t.add("function", f);
        return t;
    }
    private static JsonObject emptyParams() {
        JsonObject p = new JsonObject(); p.addProperty("type", "object"); p.add("properties", new JsonObject()); return p;
    }
    private static JsonObject countParam(String desc) {
        JsonObject props = new JsonObject(); props.add("count", prop("integer", desc)); return object(props);
    }
    private static JsonObject categoryParams(String desc) {
        JsonObject props = new JsonObject(); props.add("category", prop("string", desc)); return object(props);
    }
    private static JsonObject enabledParam() {
        JsonObject props = new JsonObject(); props.add("enabled", prop("boolean", "true 开启，false 关闭"));
        JsonObject p = object(props); JsonArray req = new JsonArray(); req.add("enabled"); p.add("required", req); return p;
    }
    private static JsonObject itemCountParams(String itemDesc, String countDesc) {
        JsonObject props = new JsonObject();
        props.add("item", prop("string", itemDesc)); props.add("count", prop("integer", countDesc));
        JsonObject p = object(props); JsonArray req = new JsonArray(); req.add("item"); p.add("required", req); return p;
    }
    private static JsonObject itemOnlyParams(String desc) {
        JsonObject props = new JsonObject(); props.add("item", prop("string", desc));
        JsonObject p = object(props); JsonArray req = new JsonArray(); req.add("item"); p.add("required", req); return p;
    }
    private static JsonObject object(JsonObject props) {
        JsonObject p = new JsonObject(); p.addProperty("type", "object"); p.add("properties", props); return p;
    }
    private static JsonObject prop(String type, String desc) {
        JsonObject o = new JsonObject(); o.addProperty("type", type); o.addProperty("description", desc); return o;
    }
    private static String onServer(MinecraftServer server, Supplier<String> action) {
        if (server.isOnThread()) return action.get();
        try { return server.submit(action::get).get(); } catch (Exception e) { return err("执行异常"); }
    }
}
