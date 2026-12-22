package xyz.apollodorus.elara.block;

import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.Identifier;
import net.neoforged.neoforge.registries.RegisterEvent;
import xyz.apollodorus.elara.ElaraMod;

/** NeoForge 1.21.1 block registration via RegisterEvent. */
public final class ModBlocks {
    private ModBlocks() {}

    public static Block STARLIGHT_BLOCK;
    public static Block ASTRAL_METEOR_BLOCK;

    public static void onRegister(RegisterEvent event) {
        event.register(RegistryKeys.BLOCK, helper -> {
            STARLIGHT_BLOCK = createBlock(13);
            ASTRAL_METEOR_BLOCK = createBlock(15);
            helper.register(Identifier.of(ElaraMod.MOD_ID, "starlight_block"), STARLIGHT_BLOCK);
            helper.register(Identifier.of(ElaraMod.MOD_ID, "astral_meteor_block"), ASTRAL_METEOR_BLOCK);
        });
        event.register(RegistryKeys.ITEM, helper -> {
            helper.register(Identifier.of(ElaraMod.MOD_ID, "starlight_block"), new BlockItem(STARLIGHT_BLOCK, new Item.Settings()));
            helper.register(Identifier.of(ElaraMod.MOD_ID, "astral_meteor_block"), new BlockItem(ASTRAL_METEOR_BLOCK, new Item.Settings()));
        });
    }

    private static Block createBlock(int light) {
        return new Block(AbstractBlock.Settings.create()
            .strength(0.6f, 6.0f)
            .luminance(st -> light)
            .sounds(BlockSoundGroup.AMETHYST_BLOCK)
            .nonOpaque());
    }

    public static void register() {}
}
