package xyz.apollodorus.elara.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.render.BlockRenderLayer;
import net.minecraft.client.render.entity.FlyingItemEntityRenderer;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.block.ModBlocks;
import xyz.apollodorus.elara.client.render.ArcaneGrimoireEntityRenderer;
import xyz.apollodorus.elara.client.render.ElaraEntityModel;
import xyz.apollodorus.elara.client.render.ElaraEntityRenderer;
import xyz.apollodorus.elara.client.render.ModEntityModelLayers;
import xyz.apollodorus.elara.client.screen.CompanionScreen;
import xyz.apollodorus.elara.client.screen.CompanionTaskScreen;
import xyz.apollodorus.elara.client.tts.TtsClient;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.client.vfx.ClientVfxDispatcher;
import xyz.apollodorus.elara.net.CinematicPayload;
import xyz.apollodorus.elara.net.InteractPromptPayload;
import xyz.apollodorus.elara.net.SpeechPayload;
import xyz.apollodorus.elara.net.TaskQueueSyncPayload;
import xyz.apollodorus.elara.net.VfxEventPayload;

/** Client entrypoint: entity &amp; custom skin rendering, speech bubbles, and Breeze TTS playback. */
public class ElaraClient implements ClientModInitializer {
    private static final Identifier DEFAULT_SKIN  = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara.png");
    private static final Identifier DEFAULT_SKIN2 = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara_astral.png");

    public static volatile Identifier SKIN  = DEFAULT_SKIN;
    public static volatile Identifier SKIN2 = DEFAULT_SKIN2;
    /** Non-null only during GUI paperdoll rendering in SkinSelectorScreen. */
    public static volatile Boolean FORCE_PREVIEW_FORM2 = null;

    @Override
    public void onInitializeClient() {
        xyz.apollodorus.elara.platform.ElaraPlatform.setC2SSender(payload -> {
            if (ClientPlayNetworking.canSend(payload.getId())) {
                ClientPlayNetworking.send(payload);
            }
        });
        SkinManager.skinsDir();
        reloadSkins();

        BlockRenderLayerMap.putBlock(ModBlocks.STARLIGHT_BLOCK, BlockRenderLayer.TRANSLUCENT);
        BlockRenderLayerMap.putBlock(ModBlocks.ASTRAL_METEOR_BLOCK, BlockRenderLayer.TRANSLUCENT);

        EntityModelLayerRegistry.registerModelLayer(ModEntityModelLayers.ELARA, ElaraEntityModel::getTexturedModelData);
        EntityRendererRegistry.register(ElaraEntities.COMPANION, ElaraEntityRenderer::new);
        EntityRendererRegistry.register(ElaraEntities.STAR_BOLT, FlyingItemEntityRenderer::new);
        EntityRendererRegistry.register(ElaraEntities.STAR_BEACON, FlyingItemEntityRenderer::new);
        EntityRendererRegistry.register(ElaraEntities.ARCANE_GRIMOIRE, ArcaneGrimoireEntityRenderer::new);

        CompanionScreen.register();

        ClientPlayNetworking.registerGlobalReceiver(SpeechPayload.ID, (payload, context) ->
            context.client().execute(() -> {
                SpeechBubbleManager.show(payload.entityId(), payload.text());
                if (!payload.playTts()) return;
                boolean formTwo = context.client().world != null
                    && context.client().world.getEntityById(payload.entityId()) instanceof ElaraEntity comp
                    && comp.isFormTwo();
                TtsClient.speak(SpeechPayload.stripBars(payload.text()), formTwo, payload.important());
            }));

        ClientPlayNetworking.registerGlobalReceiver(TaskQueueSyncPayload.ID, (payload, context) ->
            context.client().execute(() -> {
                if (context.client().currentScreen instanceof CompanionTaskScreen taskScreen) {
                    taskScreen.applySync(payload.entityId(), payload.activity(), payload.tasksData());
                }
            }));

        ClientPlayNetworking.registerGlobalReceiver(CinematicPayload.ID, (payload, context) ->
            context.client().execute(() -> ClientCinematicController.handleCinematic(payload)));

        ClientPlayNetworking.registerGlobalReceiver(InteractPromptPayload.ID, (payload, context) ->
            context.client().execute(() -> ClientCinematicController.handlePrompt(payload)));

        ClientPlayNetworking.registerGlobalReceiver(VfxEventPayload.ID, (payload, context) ->
            context.client().execute(() -> ClientVfxDispatcher.handle(payload)));

        // Hands-free hand-holding autopilot tick (smooth walking + auto-step/jump while Elara leads you!)
        ClientTickEvents.END_CLIENT_TICK.register(ClientCinematicController::tickHandHoldAutopilot);
    }

    /** Hot-reloads custom Form 1 &amp; Form 2 skins from saved config. */
    public static void reloadSkins() {
        SkinManager.clearCache();
        var persona = ConfigManager.get().persona;
        SKIN  = SkinManager.resolveTexture(persona.skinTexture, DEFAULT_SKIN, "dynamic_skin_f1");
        SKIN2 = SkinManager.resolveTexture(persona.skinTextureForm2, DEFAULT_SKIN2, "dynamic_skin_f2");
    }

    /** Temporarily applies candidate skin specs while previewing inside SkinSelectorScreen. */
    public static void previewSkins(String spec1, String spec2) {
        SKIN  = SkinManager.resolveTexture(spec1, DEFAULT_SKIN, "preview_skin_f1");
        SKIN2 = SkinManager.resolveTexture(spec2, DEFAULT_SKIN2, "preview_skin_f2");
    }
}
