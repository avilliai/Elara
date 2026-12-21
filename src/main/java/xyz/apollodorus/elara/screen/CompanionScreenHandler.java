package xyz.apollodorus.elara.screen;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.modpack.AccessoryBridge;

/**
 * Expanded Companion ScreenHandler (`222 x 244`):
 * <ul>
 *   <li>Left vertical equipment column ({@code x=8, y=28}): Head, Chest, Legs, Feet, Mainhand, Offhand</li>
 *   <li>Center {@code 9x6} 54-slot backpack ({@code x=30, y=28..136})</li>
 *   <li>Right vertical 6-slot Accessory / Artifact / Trinket column ({@code x=198, y=28..136})!</li>
 *   <li>Player {@code 9x3} inventory ({@code x=30, y=142..196}) + {@code 9x1} hotbar ({@code x=30, y=200})</li>
 *   <li>Waystone dispenser slot at ({@code x=8, y=142})</li>
 * </ul>
 */
public class CompanionScreenHandler extends ScreenHandler {
    private final Inventory companion;
    private final CompanionScreenData data;
    private final Inventory beaconSource = new BeaconSource();

    public CompanionScreenHandler(int syncId, PlayerInventory playerInv) {
        this(syncId, playerInv, new CompanionScreenData(
            -1, 50, xyz.apollodorus.elara.config.ConfigManager.get().persona.displayName, "同行中", "", ""));
    }

    public CompanionScreenHandler(int syncId, PlayerInventory playerInv, CompanionScreenData data) {
        this(syncId, playerInv, new SimpleInventory(CompanionInventory.SIZE), data);
    }

    public CompanionScreenHandler(int syncId, PlayerInventory playerInv, Inventory companion, CompanionScreenData data) {
        super(ModScreens.COMPANION, syncId);
        checkSize(companion, CompanionInventory.SIZE);
        this.companion = companion;
        this.data = data;

        int bp = CompanionInventory.BACKPACK;   // 54
        int acc = CompanionInventory.GEAR_END;  // 60

        // Slots 0..5: Left vertical equipment column (x=8, y=28 + i*18): Head, Chest, Legs, Feet, Mainhand, Offhand
        addSlot(new ArmorSlot(companion, bp,     8, 28,      EquipmentSlot.HEAD));
        addSlot(new ArmorSlot(companion, bp + 1, 8, 28 + 18, EquipmentSlot.CHEST));
        addSlot(new ArmorSlot(companion, bp + 2, 8, 28 + 36, EquipmentSlot.LEGS));
        addSlot(new ArmorSlot(companion, bp + 3, 8, 28 + 54, EquipmentSlot.FEET));
        addSlot(new Slot(companion,      bp + 5, 8, 28 + 72)); // Mainhand
        addSlot(new Slot(companion,      bp + 4, 8, 28 + 90)); // Offhand

        // Slots 6..11: Right vertical 6 dedicated Accessory / Artifact / Trinket slots (x=198, y=28 + i*18)
        for (int i = 0; i < CompanionInventory.ACCESSORIES; i++) {
            addSlot(new AccessorySlot(companion, acc + i, 198, 28 + i * 18));
        }

        // Slots 12..65: Expanded 9x6 (54-slot) backpack (x=30, y=28)
        for (int row = 0; row < 6; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(companion, row * 9 + col, 30 + col * 18, 28 + row * 18));
            }
        }

        // Slots 66..92: Player inventory, 9x3 (x=30, y=142)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(playerInv, 9 + row * 9 + col, 30 + col * 18, 142 + row * 18));
            }
        }

        // Slots 93..101: Player hotbar, 9x1 (x=30, y=200)
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(playerInv, col, 30 + col * 18, 200));
        }

        // Slot 102: Infinite Waystone slot (x=8, y=142)
        addSlot(new BeaconSlot(beaconSource, 0, 8, 142));
    }

    public CompanionScreenData data() { return data; }

    @Override
    public boolean canUse(PlayerEntity player) {
        return companion.canPlayerUse(player);
    }

    @Override
    public ItemStack quickMove(PlayerEntity player, int index) {
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasStack()) return ItemStack.EMPTY;

        int companionEnd = CompanionInventory.SIZE; // 66 (6 gear + 6 accessories + 54 backpack)
        int playerEnd = companionEnd + 36;

        if (slot instanceof BeaconSlot) {
            ItemStack give = new ItemStack(ModItems.STAR_BEACON, 16);
            insertItem(give, companionEnd, playerEnd, true);
            return ItemStack.EMPTY;
        }

        ItemStack stack = slot.getStack();
        ItemStack original = stack.copy();
        if (index < companionEnd) {
            if (!insertItem(stack, companionEnd, playerEnd, true)) return ItemStack.EMPTY;
        } else {
            // Try armor slots (0..3), then dedicated accessory slots (6..11), then 54-slot backpack (12..65)!
            if (!insertItem(stack, 0, 4, false)
                    && !insertItem(stack, 6, 12, false)
                    && !insertItem(stack, 12, companionEnd, false)) {
                return ItemStack.EMPTY;
            }
        }

        if (stack.isEmpty()) slot.setStack(ItemStack.EMPTY);
        else slot.markDirty();
        return original;
    }

    /** Dedicated accessory/artifact/trinket slot on Elara's right panel column! */
    public static class AccessorySlot extends Slot {
        public AccessorySlot(Inventory inv, int index, int x, int y) {
            super(inv, index, x, y);
        }

        @Override
        public boolean canInsert(ItemStack stack) {
            return AccessoryBridge.isAccessory(stack);
        }

        @Override
        public int getMaxItemCount() {
            return 1;
        }
    }

    private static class ArmorSlot extends Slot {
        private final EquipmentSlot slot;

        ArmorSlot(Inventory inv, int index, int x, int y, EquipmentSlot slot) {
            super(inv, index, x, y);
            this.slot = slot;
        }

        @Override
        public boolean canInsert(ItemStack stack) {
            EquippableComponent eq = stack.get(DataComponentTypes.EQUIPPABLE);
            return eq != null && eq.slot() == slot;
        }

        @Override
        public int getMaxItemCount() {
            return 1;
        }
    }

    private static class BeaconSlot extends Slot {
        BeaconSlot(Inventory inv, int index, int x, int y) { super(inv, index, x, y); }
        @Override public boolean canInsert(ItemStack stack) { return false; }
        @Override public ItemStack takeStack(int amount) { return new ItemStack(ModItems.STAR_BEACON, Math.min(amount, 16)); }
    }

    private static class BeaconSource implements Inventory {
        @Override public int size() { return 1; }
        @Override public boolean isEmpty() { return false; }
        @Override public ItemStack getStack(int slot) { return new ItemStack(ModItems.STAR_BEACON, 16); }
        @Override public ItemStack removeStack(int slot, int amount) { return new ItemStack(ModItems.STAR_BEACON, Math.min(amount, 16)); }
        @Override public ItemStack removeStack(int slot) { return new ItemStack(ModItems.STAR_BEACON, 16); }
        @Override public void setStack(int slot, ItemStack stack) {}
        @Override public void markDirty() {}
        @Override public boolean canPlayerUse(PlayerEntity player) { return true; }
        @Override public void clear() {}
    }
}
