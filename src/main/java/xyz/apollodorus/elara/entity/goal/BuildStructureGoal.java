package xyz.apollodorus.elara.entity.goal;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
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
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.BlueprintManager;
import xyz.apollodorus.elara.entity.work.BlueprintManager.Blueprint;
import xyz.apollodorus.elara.entity.work.BlueprintManager.Step;
import xyz.apollodorus.elara.entity.work.CraftUtil;
import xyz.apollodorus.elara.entity.work.WorkUtil;

import java.util.EnumSet;

/**
 * Physically executes an active {@link Blueprint} step-by-step:
 * walks within 5 blocks of each target coordinate, clears obstructions when {@code blockId == "air"},
 * substitutes compatible building blocks from Elara's inventory (auto-crafting planks/torches from logs/coal when needed!),
 * and places blocks with hand-swing + block sound.
 */
public class BuildStructureGoal extends Goal {
    private static final double BUILD_REACH_SQ = 5.2 * 5.2;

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
            SpeechBus.speak(elara, job.blueprint().name() + "搭好啦，共处理了 " + placedCount + " 格~");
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
            if ("air".equals(step.blockId())) {
                if (existing.isAir() || existing.getHardness(sw, pos) < 0f) {
                    cursor++;
                    continue;
                }
            } else {
                Block desired = resolveDesiredBlock(step.blockId());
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
            if (stuckTicks % 10 == 0) {
                elara.getNavigation().startMovingTo(center.x, center.y, center.z, ConfigManager.get().behavior.moveSpeed);
            }
            if (++stuckTicks < 50) return;
            // Even if blocked by wall/gap, build from current spot if within 8 blocks so bridges/roofs finish cleanly
            if (elara.squaredDistanceTo(center) > 64.0) {
                cursor++;
                stuckTicks = 0;
                return;
            }
        }

        elara.getNavigation().stop();
        stuckTicks = 0;
        tickCd = 3; // crisp ~6.6 blocks/sec survival build pace

        if ("air".equals(step.blockId())) {
            BlockState st = sw.getBlockState(pos);
            if (!st.isAir() && st.getHardness(sw, pos) >= 0f) {
                WorkUtil.equipBestForBlock(elara, st);
                WorkUtil.breakBlock(sw, elara, pos);
                WorkUtil.vacuumDrops(sw, elara, 4.5);
                placedCount++;
            }
            cursor++;
            return;
        }

        // Move Elara slightly aside if she is standing inside the target block!
        if (!"minecraft:torch".equals(step.blockId()) && elara.getBoundingBox().intersects(new Box(pos))) {
            elara.requestTeleport(elara.getX() - fwd.getOffsetX(), elara.getY() + 1.0, elara.getZ() - fwd.getOffsetZ());
        }

        Block toPlace = consumeMatchingBlockFromInventory(step.blockId());
        if (toPlace == Blocks.AIR) { cursor++; return; }
        if (toPlace == null) {
            // Abort cleanly and tell the player what building material she ran out of!
            if (missingWarned == null) {
                missingWarned = step.blockId();
                SpeechBus.speak(elara, "建到一半材料不够啦（缺 " + step.blockId().replace("minecraft:", "") + " 或木板/圆石），给我补一点就能继续建~");
            }
            elara.setActiveBuildJob(null);
            return;
        }

        BlockState cur = sw.getBlockState(pos);
        if (!cur.isAir() && !cur.isReplaceable() && cur.getHardness(sw, pos) >= 0f) {
            WorkUtil.breakBlock(sw, elara, pos);
            WorkUtil.vacuumDrops(sw, elara, 4.0);
        }

        BlockState placedState = toPlace.getDefaultState();
        if (placedState.canPlaceAt(sw, pos)) {
            sw.setBlockState(pos, placedState, Block.NOTIFY_ALL);
            var snd = placedState.getSoundGroup();
            sw.playSound(null, pos, snd.getPlaceSound(), SoundCategory.BLOCKS, 0.85f, snd.getPitch());
            elara.swingHand(Hand.MAIN_HAND);
            placedCount++;
        }
        cursor++;
    }

    private static Block resolveDesiredBlock(String idStr) {
        Identifier id = Identifier.tryParse(idStr);
        if (id == null || !Registries.BLOCK.containsId(id)) return null;
        Block b = Registries.BLOCK.get(id);
        return b == Blocks.AIR ? null : b;
    }

    /**
     * Pulls 1 matching block from Elara's inventory:
     * 1. Exact block match;
     * 2. Auto-craft planks from logs or torches from coal+sticks;
     * 3. Smart structural substitute (any planks/stone/cobblestone/bricks when building generic walls/floors/bridges!).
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

        // Auto-craft planks or torches if needed!
        if (blockId.contains("planks")) {
            CraftUtil.craft(elara, Items.OAK_PLANKS, 4);
            ItemStack planks = consumeOne(inv, s -> s.isIn(ItemTags.PLANKS) && s.getItem() instanceof BlockItem);
            if (planks != null && planks.getItem() instanceof BlockItem bi) return bi.getBlock();
        }
        if (blockId.contains("log")) {
            ItemStack log = consumeOne(inv, s -> s.isIn(ItemTags.LOGS) && s.getItem() instanceof BlockItem);
            if (log != null && log.getItem() instanceof BlockItem bi) return bi.getBlock();
        }
        if (blockId.contains("torch")) {
            CraftUtil.craft(elara, Items.TORCH, 4);
            if (consumeOne(inv, s -> s.isOf(Items.TORCH)) != null) return Blocks.TORCH;
            // Optional decoration: skip missing torch without aborting structural build!
            return Blocks.AIR;
        }

        // Generic structural substitute (planks <-> cobblestone <-> stone <-> deepslate <-> bricks)
        if (blockId.contains("planks") || blockId.contains("cobblestone") || blockId.contains("stone") || blockId.contains("log")) {
            ItemStack sub = consumeOne(inv, s -> {
                if (!(s.getItem() instanceof BlockItem bi)) return false;
                if (s.isIn(ItemTags.PLANKS) || s.isIn(ItemTags.LOGS)) return true;
                Block b = bi.getBlock();
                return b == Blocks.COBBLESTONE || b == Blocks.COBBLED_DEEPSLATE || b == Blocks.STONE
                    || b == Blocks.STONE_BRICKS || b == Blocks.ANDESITE || b == Blocks.DIORITE
                    || b == Blocks.GRANITE || b == Blocks.DIRT;
            });
            if (sub != null && sub.getItem() instanceof BlockItem bi) return bi.getBlock();
        }
        return null;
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
