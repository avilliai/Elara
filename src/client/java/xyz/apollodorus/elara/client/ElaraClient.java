package xyz.apollodorus.elara.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BlockRenderLayer;
import net.minecraft.client.render.entity.FlyingItemEntityRenderer;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.block.ModBlocks;
import xyz.apollodorus.elara.client.render.ElaraEntityModel;
import xyz.apollodorus.elara.client.render.ElaraEntityRenderer;
import xyz.apollodorus.elara.client.render.ModEntityModelLayers;
import xyz.apollodorus.elara.client.screen.CompanionScreen;
import xyz.apollodorus.elara.client.tts.TtsClient;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.net.SpeechPayload;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Client entrypoint: entity &amp; custom skin rendering, speech bubbles, and Breeze TTS playback. */
public class ElaraClient implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/client");

    private static final Identifier DEFAULT_SKIN  = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara.png");
    private static final Identifier DEFAULT_SKIN2 = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara_astral.png");

    public static volatile Identifier SKIN  = DEFAULT_SKIN;
    public static volatile Identifier SKIN2 = DEFAULT_SKIN2;

    @Override
    public void onInitializeClient() {
        reloadSkins();

        BlockRenderLayerMap.putBlock(ModBlocks.STARLIGHT_BLOCK, BlockRenderLayer.TRANSLUCENT);

        EntityModelLayerRegistry.registerModelLayer(ModEntityModelLayers.ELARA, ElaraEntityModel::getTexturedModelData);
        EntityRendererRegistry.register(ElaraEntities.COMPANION, ElaraEntityRenderer::new);
        EntityRendererRegistry.register(ElaraEntities.STAR_BOLT, FlyingItemEntityRenderer::new);
        EntityRendererRegistry.register(ElaraEntities.STAR_BEACON, FlyingItemEntityRenderer::new);

        CompanionScreen.register();

        ClientPlayNetworking.registerGlobalReceiver(SpeechPayload.ID, (payload, context) ->
            context.client().execute(() -> {
                SpeechBubbleManager.show(payload.entityId(), payload.text());
                boolean formTwo = context.client().world != null
                    && context.client().world.getEntityById(payload.entityId()) instanceof ElaraEntity comp
                    && comp.isFormTwo();
                TtsClient.speak(SpeechPayload.stripBars(payload.text()), formTwo);
            }));
    }

    /** Hot-reloads custom Form 1 &amp; Form 2 skins from config (supports resource IDs and disk .png paths). */
    public static void reloadSkins() {
        var persona = ConfigManager.get().persona;
        SKIN  = resolveSkin(persona.skinTexture, DEFAULT_SKIN, "dynamic_skin_f1");
        SKIN2 = resolveSkin(persona.skinTextureForm2, DEFAULT_SKIN2, "dynamic_skin_f2");
    }

    private static Identifier resolveSkin(String spec, Identifier fallback, String dynamicName) {
        if (spec == null || spec.isBlank()) return fallback;
        try {
            Path file = Path.of(spec.trim());
            if (Files.exists(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    NativeImage image = NativeImage.read(in);
                    NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> "elara-" + dynamicName, image);
                    Identifier id = Identifier.of(ElaraMod.MOD_ID, dynamicName);
                    MinecraftClient.getInstance().getTextureManager().registerTexture(id, tex);
                    LOGGER.info("[elara] loaded custom skin '{}' from {}", dynamicName, file);
                    return id;
                }
            }
            Identifier id = Identifier.tryParse(spec.trim());
            if (id != null) return id;
        } catch (Exception e) {
            LOGGER.warn("[elara] failed to load custom skin '{}', using built-in: {}", spec, e.toString());
        }
        return fallback;
    }
}
