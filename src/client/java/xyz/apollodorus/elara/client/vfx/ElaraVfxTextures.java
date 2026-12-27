package xyz.apollodorus.elara.client.vfx;

import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

/** Registry of procedural emissive 3D VFX textures shared across all Minecraft versions. */
public final class ElaraVfxTextures {
    private ElaraVfxTextures() {}

    public static final int TEX_SLASH_RIBBON   = 0;
    public static final int TEX_ENERGY_BEAM    = 1;
    public static final int TEX_ASTROLABE_RING = 2;
    public static final int TEX_SHOCKWAVE_RING = 3;
    public static final int TEX_STAR_BUTTERFLY = 4;
    public static final int TEX_SPATIAL_RIFT   = 5;
    public static final int TEX_STAR_LANCE     = 6;
    public static final int COUNT              = 7;

    private static final Identifier[] TEXTURES = new Identifier[] {
        Identifier.of(ElaraMod.MOD_ID, "textures/vfx/slash_ribbon.png"),
        Identifier.of(ElaraMod.MOD_ID, "textures/vfx/energy_beam.png"),
        Identifier.of(ElaraMod.MOD_ID, "textures/vfx/astrolabe_ring.png"),
        Identifier.of(ElaraMod.MOD_ID, "textures/vfx/shockwave_ring.png"),
        Identifier.of(ElaraMod.MOD_ID, "textures/vfx/star_butterfly.png"),
        Identifier.of(ElaraMod.MOD_ID, "textures/vfx/spatial_rift.png"),
        Identifier.of(ElaraMod.MOD_ID, "textures/vfx/star_lance.png")
    };

    public static Identifier get(int texId) {
        if (texId < 0 || texId >= TEXTURES.length) return TEXTURES[0];
        return TEXTURES[texId];
    }
}
