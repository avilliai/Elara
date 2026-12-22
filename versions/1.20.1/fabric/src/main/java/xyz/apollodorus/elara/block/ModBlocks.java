package xyz.apollodorus.elara.block;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

/** Fabric 1.20.1 block registration. */
public final class ModBlocks {
    private ModBlocks() {}

    public static final Block STARLIGHT_BLOCK = register("starlight_block", 13);
    public static final Block ASTRAL_METEOR_BLOCK = register("astral_meteor_block", 15);

    private static Block register(String name, int light) {
        Identifier id = new Identifier(ElaraMod.MOD_ID, name);
        Block block = new Block(AbstractBlock.Settings.create()
            .strength(0.6f, 6.0f)
            .luminance(st -> light)
            .sounds(BlockSoundGroup.AMETHYST_BLOCK)
            .nonOpaque());
        Registry.register(Registries.BLOCK, id, block);
        Registry.register(Registries.ITEM, id, new BlockItem(block, new Item.Settings()));
        return block;
    }

    public static void register() {}
}
