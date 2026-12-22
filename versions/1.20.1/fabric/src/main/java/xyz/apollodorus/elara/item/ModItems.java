package xyz.apollodorus.elara.item;

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;
import xyz.apollodorus.elara.ElaraMod;

/** Fabric 1.20.1 item registration. */
public final class ModItems {
    private ModItems() {}

    public static final Item ASTRAL_LOCKET = Registry.register(Registries.ITEM,
        new Identifier(ElaraMod.MOD_ID, "astral_locket"),
        new AstralLocketItem(new Item.Settings().maxCount(1).rarity(Rarity.RARE)));

    public static final Item STARBELL_STAFF = Registry.register(Registries.ITEM,
        new Identifier(ElaraMod.MOD_ID, "starbell_staff"),
        new Item(new Item.Settings().maxCount(1).rarity(Rarity.EPIC)));

    public static final Item STAR_BEACON = Registry.register(Registries.ITEM,
        new Identifier(ElaraMod.MOD_ID, "star_beacon"),
        new StarBeaconItem(new Item.Settings().maxCount(16).rarity(Rarity.UNCOMMON)));

    public static void register() {
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(entries -> {
            entries.add(ASTRAL_LOCKET);
            entries.add(STARBELL_STAFF);
            entries.add(STAR_BEACON);
        });
    }
}
