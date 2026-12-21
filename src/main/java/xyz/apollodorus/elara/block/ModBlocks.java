package xyz.apollodorus.elara.block;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

/** Registers Elara's translucent luminous 「星辉晶块」 (Starlight Crystal) transient block. */
public final class ModBlocks {
    private ModBlocks() {}

    public static final Block STARLIGHT_BLOCK = register("starlight_block", 13);
    public static final Block ASTRAL_METEOR_BLOCK = register("astral_meteor_block", 15);

    private static Block register(String name, int light) {
        Identifier id = Identifier.of(ElaraMod.MOD_ID, name);
        RegistryKey<Block> blockKey = RegistryKey.of(RegistryKeys.BLOCK, id);
        Block block = new Block(AbstractBlock.Settings.create()
            .registryKey(blockKey)
            .strength(0.6f, 6.0f)
            .luminance(st -> light)
            .sounds(BlockSoundGroup.AMETHYST_BLOCK)
            .nonOpaque());
        Registry.register(Registries.BLOCK, blockKey, block);

        RegistryKey<Item> itemKey = RegistryKey.of(RegistryKeys.ITEM, id);
        Registry.register(Registries.ITEM, itemKey,
            new BlockItem(block, new Item.Settings().registryKey(itemKey).useBlockPrefixedTranslationKey()));
        return block;
    }

    public static void register() {
        // Trigger static init
    }
}
