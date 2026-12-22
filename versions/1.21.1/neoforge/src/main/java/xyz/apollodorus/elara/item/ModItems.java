package xyz.apollodorus.elara.item;

import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import xyz.apollodorus.elara.ElaraMod;

/** NeoForge 1.21.1 item registration via RegisterEvent. */
public final class ModItems {
    private ModItems() {}

    public static Item ASTRAL_LOCKET;
    public static Item STARBELL_STAFF;
    public static Item STAR_BEACON;

    public static void onRegister(RegisterEvent event) {
        event.register(RegistryKeys.ITEM, helper -> {
            ASTRAL_LOCKET = new AstralLocketItem(new Item.Settings().maxCount(1).rarity(Rarity.RARE));
            STARBELL_STAFF = new Item(new Item.Settings().maxCount(1).rarity(Rarity.EPIC));
            STAR_BEACON = new StarBeaconItem(new Item.Settings().maxCount(16).rarity(Rarity.UNCOMMON));
            helper.register(Identifier.of(ElaraMod.MOD_ID, "astral_locket"), ASTRAL_LOCKET);
            helper.register(Identifier.of(ElaraMod.MOD_ID, "starbell_staff"), STARBELL_STAFF);
            helper.register(Identifier.of(ElaraMod.MOD_ID, "star_beacon"), STAR_BEACON);
        });
    }

    public static void onBuildCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == ItemGroups.TOOLS) {
            event.add(ASTRAL_LOCKET);
            event.add(STARBELL_STAFF);
            event.add(STAR_BEACON);
        }
    }

    public static void register() {}
}
