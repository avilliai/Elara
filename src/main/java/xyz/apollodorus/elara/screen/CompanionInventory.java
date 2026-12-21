package xyz.apollodorus.elara.screen;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import xyz.apollodorus.elara.entity.ElaraEntity;

/**
 * Inventory view over Elara for the companion panel:
 * <ul>
 *   <li>Slots {@code 0..53}: 54-slot large backpack ({@code 9x6} Double Chest capacity!)</li>
 *   <li>Slots {@code 54..59}: live equipment ({@code head, chest, legs, feet, offhand, mainhand})</li>
 * </ul>
 */
public class CompanionInventory implements Inventory {
    public static final int BACKPACK = ElaraEntity.BACKPACK_SIZE; // 54
    public static final int SIZE = BACKPACK + 6;                  // 60

    private static final EquipmentSlot[] GEAR = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
        EquipmentSlot.FEET, EquipmentSlot.OFFHAND, EquipmentSlot.MAINHAND
    };

    private final ElaraEntity elara;

    public CompanionInventory(ElaraEntity elara) { this.elara = elara; }

    private static boolean isGear(int slot) { return slot >= BACKPACK && slot < SIZE; }
    private static EquipmentSlot gearSlot(int slot) { return GEAR[slot - BACKPACK]; }

    @Override
    public int size() { return SIZE; }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < SIZE; i++) if (!getStack(i).isEmpty()) return false;
        return true;
    }

    @Override
    public ItemStack getStack(int slot) {
        return isGear(slot) ? elara.getEquippedStack(gearSlot(slot)) : elara.getInventory().getStack(slot);
    }

    @Override
    public ItemStack removeStack(int slot, int amount) {
        if (!isGear(slot)) return elara.getInventory().removeStack(slot, amount);
        ItemStack cur = getStack(slot).copy();
        if (cur.isEmpty() || amount <= 0) return ItemStack.EMPTY;
        ItemStack taken = cur.split(amount);
        setStack(slot, cur.isEmpty() ? ItemStack.EMPTY : cur);
        return taken;
    }

    @Override
    public ItemStack removeStack(int slot) {
        if (!isGear(slot)) return elara.getInventory().removeStack(slot);
        ItemStack cur = getStack(slot).copy();
        setStack(slot, ItemStack.EMPTY);
        return cur;
    }

    @Override
    public void setStack(int slot, ItemStack stack) {
        if (isGear(slot)) elara.equipStack(gearSlot(slot), stack);
        else elara.getInventory().setStack(slot, stack);
    }

    @Override
    public void markDirty() {
        elara.getInventory().markDirty();
        if (!elara.getEntityWorld().isClient()) {
            xyz.apollodorus.elara.modpack.AccessoryBridge.syncAndTick(elara);
        }
    }

    @Override
    public boolean canPlayerUse(PlayerEntity player) {
        return elara.isAlive() && elara.isOwner(player) && elara.squaredDistanceTo(player) < 64.0;
    }

    @Override
    public void clear() {
        for (int i = 0; i < SIZE; i++) setStack(i, ItemStack.EMPTY);
    }
}
