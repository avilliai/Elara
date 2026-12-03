package xyz.apollodorus.elara.item;

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;
import xyz.apollodorus.elara.ElaraMod;

/**
 * Registers Elara's original items:
 * <ul>
 *   <li>{@link #ASTRAL_LOCKET} — 「星契棱晶」 bond/summon/store/revive device</li>
 *   <li>{@link #STARBELL_STAFF} — 「星铃法杖」 Form 1 signature celestial staff</li>
 *   <li>{@link #STAR_BEACON} — 「星标」 thrown pathfinding guide crystal</li>
 * </ul>
 */
public final class ModItems {
    private ModItems() {}

    public static final Item ASTRAL_LOCKET = register("astral_locket",
        key -> new AstralLocketItem(new Item.Settings().registryKey(key).maxCount(1).rarity(Rarity.RARE)));

    public static final Item STARBELL_STAFF = register("starbell_staff",
        key -> new Item(new Item.Settings().registryKey(key).maxCount(1).rarity(Rarity.EPIC)));

    public static final Item STAR_BEACON = register("star_beacon",
        key -> new StarBeaconItem(new Item.Settings().registryKey(key).maxCount(16).rarity(Rarity.UNCOMMON)));

    private static Item register(String name, java.util.function.Function<RegistryKey<Item>, Item> factory) {
        RegistryKey<Item> key = RegistryKey.of(RegistryKeys.ITEM, Identifier.of(ElaraMod.MOD_ID, name));
        return Registry.register(Registries.ITEM, key, factory.apply(key));
    }

    public static void register() {
        ItemGroupEvents.modifyEntriesEvent(
                RegistryKey.of(RegistryKeys.ITEM_GROUP, Identifier.ofVanilla("tools")))
            .register(entries -> {
                entries.add(ASTRAL_LOCKET);
                entries.add(STARBELL_STAFF);
                entries.add(STAR_BEACON);
            });
    }
}
