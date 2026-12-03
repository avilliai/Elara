package xyz.apollodorus.elara.client.render;

import net.minecraft.client.render.entity.model.EntityModelLayer;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

public final class ModEntityModelLayers {
    public static final EntityModelLayer ELARA =
        new EntityModelLayer(Identifier.of(ElaraMod.MOD_ID, "elara"), "main");

    private ModEntityModelLayers() {}
}
