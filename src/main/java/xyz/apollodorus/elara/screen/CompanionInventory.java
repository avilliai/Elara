package xyz.apollodorus.elara.screen;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.modpack.AccessoryBridge;

/**
 * Inventory view over Elara for the companion panel:
 * <ul>
 *   <li>Slots {@code 0..53}: 54-slot large backpack ({@code 9x6} Double Chest capacity!)</li>
 *   <li>Slots {@code 54..59}: live equipment ({@code head, chest, legs, feet, offhand, mainhand})</li>
 *   <li>Slots {@code 60..65}: 6 dedicated Accessory / Trinket / Artifact slots!</li>
 * </ul>
 */
public class CompanionInventory implements Inventory {
    public static final int BACKPACK = ElaraEntity.BACKPACK_SIZE;         // 54
    public static final int GEAR_END = BACKPACK + 6;                      // 60
    public static final int ACCESSORIES = ElaraEntity.ACCESSORY_SIZE;     // 6
    public static final int SIZE = GEAR_END + ACCESSORIES;                // 66

    private static final EquipmentSlot[] GEAR = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
        EquipmentSlot.FEET, EquipmentSlot.OFFHAND, EquipmentSlot.MAINHAND
    };

    private final ElaraEntity elara;

    public CompanionInventory(ElaraEntity elara) { this.elara = elara; }

    private static boolean isGear(int slot) { return slot >= BACKPACK && slot < GEAR_END; }
    private static boolean isAccessory(int slot) { return slot >= GEAR_END && slot < SIZE; }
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
        if (isGear(slot)) return elara.getEquippedStack(gearSlot(slot));
        if (isAccessory(slot)) return elara.getAccessoryInventory().getStack(slot - GEAR_END);
        return elara.getInventory().getStack(slot);
    }

    @Override
    public ItemStack removeStack(int slot, int amount) {
        ItemStack out;
        if (isGear(slot)) {
            ItemStack cur = getStack(slot).copy();
            if (cur.isEmpty() || amount <= 0) return ItemStack.EMPTY;
            out = cur.split(amount);
            setStack(slot, cur.isEmpty() ? ItemStack.EMPTY : cur);
        } else if (isAccessory(slot)) {
            out = elara.getAccessoryInventory().removeStack(slot - GEAR_END, amount);
            syncAccessoriesNow();
        } else {
            out = elara.getInventory().removeStack(slot, amount);
            syncAccessoriesNow();
        }
        return out;
    }

    @Override
    public ItemStack removeStack(int slot) {
        ItemStack out;
        if (isGear(slot)) {
            ItemStack cur = getStack(slot).copy();
            setStack(slot, ItemStack.EMPTY);
            out = cur;
        } else if (isAccessory(slot)) {
            out = elara.getAccessoryInventory().removeStack(slot - GEAR_END);
            syncAccessoriesNow();
        } else {
            out = elara.getInventory().removeStack(slot);
            syncAccessoriesNow();
        }
        return out;
    }

    @Override
    public void setStack(int slot, ItemStack stack) {
        if (isGear(slot)) elara.equipStack(gearSlot(slot), stack);
        else if (isAccessory(slot)) elara.getAccessoryInventory().setStack(slot - GEAR_END, stack);
        else elara.getInventory().setStack(slot, stack);
        syncAccessoriesNow();
    }

    @Override
    public void markDirty() {
        elara.getInventory().markDirty();
        elara.getAccessoryInventory().markDirty();
        syncAccessoriesNow();
    }

    private void syncAccessoriesNow() {
        if (!elara.getEntityWorld().isClient()) {
            AccessoryBridge.syncAndTick(elara);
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
