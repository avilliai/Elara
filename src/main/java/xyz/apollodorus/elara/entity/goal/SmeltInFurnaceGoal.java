package xyz.apollodorus.elara.entity.goal;

import net.minecraft.block.BlockState;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.CraftUtil;
import xyz.apollodorus.elara.entity.work.SmeltUtil;
import xyz.apollodorus.elara.entity.work.WorkUtil;

import java.util.EnumSet;

/**
 * Physically walks Elara to a placed {@link AbstractFurnaceBlockEntity}, loads raw ore/food into Slot 0
 * and coal/charcoal/planks into Slot 1, tends the lit furnace until {@code targetCount} items finish smelting,
 * extracts them from Slot 2 into her inventory, and automatically crafts any follow-up tool (e.g. {@code iron_pickaxe})!
 */
public class SmeltInFurnaceGoal extends Goal {
    private static final double FURNACE_REACH_SQ = 4.0 * 4.0;

    public record SmeltJob(BlockPos furnacePos, Item outputItem, int targetCount, Item craftAfter) {}

    private final ElaraEntity elara;
    private int repathCd = 0;
    private int timeoutTicks = 0;

    public SmeltInFurnaceGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        return elara.getTarget() == null && elara.getActiveSmeltJob() != null;
    }

    @Override
    public boolean shouldContinue() {
        return elara.getTarget() == null && elara.getActiveSmeltJob() != null && timeoutTicks < 1200;
    }

    @Override
    public void start() {
        this.repathCd = 0;
        this.timeoutTicks = 0;
        SmeltJob job = elara.getActiveSmeltJob();
        if (job != null) {
            elara.setActivity("在熔炉旁烧制" + WorkUtil.displayName(job.outputItem()));
        }
    }

    @Override
    public void stop() {
        if (timeoutTicks >= 1200) {
            elara.setActiveSmeltJob(null);
        }
        elara.getNavigation().stop();
        if (elara.getActiveSmeltJob() == null && elara.getTask() == null) {
            elara.setActivity("闲着");
        }
    }

    @Override
    public void tick() {
        SmeltJob job = elara.getActiveSmeltJob();
        if (job == null || !(elara.getEntityWorld() instanceof ServerWorld sw)) return;
        timeoutTicks++;

        BlockPos fPos = job.furnacePos();
        AbstractFurnaceBlockEntity be;
        if (sw.getBlockEntity(fPos) instanceof AbstractFurnaceBlockEntity existingBe) {
            be = existingBe;
        } else {
            fPos = SmeltUtil.ensurePlacedFurnace(sw, elara, job.outputItem());
            if (fPos == null || !(sw.getBlockEntity(fPos) instanceof AbstractFurnaceBlockEntity placedBe)) {
                elara.setActiveSmeltJob(null);
                return;
            }
            job = new SmeltJob(fPos, job.outputItem(), job.targetCount(), job.craftAfter());
            elara.setActiveSmeltJob(job);
            be = placedBe;
        }

        Vec3d center = Vec3d.ofCenter(fPos);
        elara.getLookControl().lookAt(center);

        if (elara.getEyePos().squaredDistanceTo(center) > FURNACE_REACH_SQ) {
            if (--repathCd <= 0) {
                repathCd = 10;
                elara.getNavigation().startMovingTo(center.x, center.y, center.z, ConfigManager.get().behavior.moveSpeed);
            }
            return;
        }

        elara.getNavigation().stop();
        SimpleInventory inv = elara.getInventory();

        // 1. Pull any finished items from Furnace OUTPUT (slot 2)
        ItemStack outSlot = be.getStack(2);
        if (!outSlot.isEmpty()) {
            elara.addToInventory(outSlot.copy());
            be.setStack(2, ItemStack.EMPTY);
            be.markDirty();
            elara.swingHand(Hand.MAIN_HAND);
        }

        // Check if we already reached targetCount in inventory!
        if (elara.countItem(job.outputItem()) >= job.targetCount()) {
            reclaimLeftoverInput(be);
            completeSmeltJob(job);
            return;
        }

        // 2. Load raw input into Furnace INPUT (slot 0)
        int stillNeeded = job.targetCount() - elara.countItem(job.outputItem());
        ItemStack curIn = be.getStack(0);
        int inFurnaceCount = curIn.isEmpty() ? 0 : curIn.getCount();
        if (inFurnaceCount < stillNeeded) {
            int rawSlot = SmeltUtil.findRawInputSlot(sw, inv, job.outputItem());
            if (rawSlot >= 0) {
                ItemStack rawStack = inv.getStack(rawSlot);
                if (curIn.isEmpty()) {
                    int move = Math.min(stillNeeded, rawStack.getCount());
                    be.setStack(0, rawStack.split(move));
                    if (rawStack.isEmpty()) inv.setStack(rawSlot, ItemStack.EMPTY);
                    be.markDirty();
                    elara.swingHand(Hand.MAIN_HAND);
                } else if (ItemStack.areItemsAndComponentsEqual(curIn, rawStack)) {
                    int move = Math.min(stillNeeded - inFurnaceCount, Math.min(rawStack.getCount(), curIn.getMaxCount() - curIn.getCount()));
                    if (move > 0) {
                        curIn.increment(move);
                        rawStack.decrement(move);
                        if (rawStack.isEmpty()) inv.setStack(rawSlot, ItemStack.EMPTY);
                        be.markDirty();
                    }
                }
            }
        }

        // 3. Load fuel into Furnace FUEL (slot 1) when needed
        BlockState fState = sw.getBlockState(fPos);
        boolean isLit = fState.getOrEmpty(Properties.LIT).orElse(false);
        ItemStack curFuel = be.getStack(1);
        if (!isLit && curFuel.isEmpty() && !be.getStack(0).isEmpty()) {
            int fuelSlot = SmeltUtil.findBestFuelSlot(elara, job.craftAfter() != null);
            if (fuelSlot >= 0) {
                ItemStack fuelStack = inv.getStack(fuelSlot);
                int move = Math.min(fuelStack.getCount(), Math.max(1, (stillNeeded + 1) / 2 + 1));
                be.setStack(1, fuelStack.split(move));
                if (fuelStack.isEmpty()) inv.setStack(fuelSlot, ItemStack.EMPTY);
                be.markDirty();
                elara.swingHand(Hand.MAIN_HAND);
            } else {
                // Ran out of fuel mid-smelt! Abort cleanly so SurvivalTechPlanner gathers more coal/wood!
                reclaimLeftoverInput(be);
                elara.setActiveSmeltJob(null);
                return;
            }
        }

        // 4. If nothing is left in Slot 0 and nothing in Slot 2, finish!
        if (be.getStack(0).isEmpty() && be.getStack(2).isEmpty()) {
            completeSmeltJob(job);
            return;
        }

        // Gently stoke the real furnace while Elara actively tends it beside the fire (~3s per ingot, 100% real vanilla tick!)
        for (int i = 0; i < 2; i++) {
            AbstractFurnaceBlockEntity.tick(sw, fPos, sw.getBlockState(fPos), be);
        }
    }

    private void reclaimLeftoverInput(AbstractFurnaceBlockEntity be) {
        ItemStack remIn = be.getStack(0);
        if (!remIn.isEmpty()) {
            elara.addToInventory(remIn.copy());
            be.setStack(0, ItemStack.EMPTY);
            be.markDirty();
        }
    }

    private void completeSmeltJob(SmeltJob job) {
        elara.setActiveSmeltJob(null);
        if (job.craftAfter() != null) {
            CraftUtil.ensureSticks(elara, 2);
            CraftUtil.Result cr = CraftUtil.craft(elara, job.craftAfter(), 1);
            if (cr.ok()) {
                elara.notifyToolUpgraded();
                SpeechBus.speak(elara, WorkUtil.displayName(job.outputItem()) + "烧好啦，顺手做好了「"
                    + WorkUtil.displayName(job.craftAfter()) + "」，继续开工~");
                return;
            }
            if (elara.countItem(net.minecraft.item.Items.STICK) < 2) {
                SpeechBus.speak(elara, WorkUtil.displayName(job.outputItem()) + "已经烧好啦，但包里缺 2 根木棍合成「"
                    + WorkUtil.displayName(job.craftAfter()) + "」，洞里没树的话借我两根木棍或一块木板嘛~");
                return;
            }
        }
        SpeechBus.speak(elara, "熔炉里的「" + WorkUtil.displayName(job.outputItem()) + "」出炉收好啦~");
    }
}
