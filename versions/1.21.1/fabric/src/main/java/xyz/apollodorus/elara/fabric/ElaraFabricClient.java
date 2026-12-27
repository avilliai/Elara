package xyz.apollodorus.elara.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.gui.screen.ingame.HandledScreens;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.entity.FlyingItemEntityRenderer;
import xyz.apollodorus.elara.block.ModBlocks;
import xyz.apollodorus.elara.client.ClientCinematicController;
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.client.render.ArcaneGrimoireEntityRenderer;
import xyz.apollodorus.elara.client.render.ElaraEntityModel;
import xyz.apollodorus.elara.client.render.ElaraEntityRenderer;
import xyz.apollodorus.elara.client.render.ModEntityModelLayers;
import xyz.apollodorus.elara.client.screen.CompanionScreen;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.net.CinematicPayload;
import xyz.apollodorus.elara.net.InteractPromptPayload;
import xyz.apollodorus.elara.net.SpeechPayload;
import xyz.apollodorus.elara.net.TaskQueueSyncPayload;
import xyz.apollodorus.elara.net.VfxEventPayload;
import xyz.apollodorus.elara.platform.ElaraPlatform;
import xyz.apollodorus.elara.screen.ModScreens;

/** Fabric 1.21.1 client entrypoint. */
public final class ElaraFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ElaraPlatform.setC2SSender(payload -> {
            if (ClientPlayNetworking.canSend(payload.getId())) {
                ClientPlayNetworking.send(payload);
            }
        });
        ElaraClient.initCommon();

        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.STARLIGHT_BLOCK, RenderLayer.getTranslucent());
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.ASTRAL_METEOR_BLOCK, RenderLayer.getTranslucent());

        EntityModelLayerRegistry.registerModelLayer(ModEntityModelLayers.ELARA, ElaraEntityModel::getTexturedModelData);
        EntityRendererRegistry.register(ElaraEntities.COMPANION, ElaraEntityRenderer::new);
        EntityRendererRegistry.register(ElaraEntities.STAR_BOLT, FlyingItemEntityRenderer::new);
        EntityRendererRegistry.register(ElaraEntities.STAR_BEACON, FlyingItemEntityRenderer::new);
        EntityRendererRegistry.register(ElaraEntities.ARCANE_GRIMOIRE, ArcaneGrimoireEntityRenderer::new);

        HandledScreens.register(ModScreens.COMPANION, CompanionScreen::new);

        ClientPlayNetworking.registerGlobalReceiver(SpeechPayload.ID, (payload, ctx) ->
            ctx.client().execute(() -> ElaraClient.onSpeechPayload(ctx.client(), payload)));
        ClientPlayNetworking.registerGlobalReceiver(TaskQueueSyncPayload.ID, (payload, ctx) ->
            ctx.client().execute(() -> ElaraClient.onTaskQueueSyncPayload(ctx.client(), payload)));
        ClientPlayNetworking.registerGlobalReceiver(CinematicPayload.ID, (payload, ctx) ->
            ctx.client().execute(() -> ElaraClient.onCinematicPayload(payload)));
        ClientPlayNetworking.registerGlobalReceiver(InteractPromptPayload.ID, (payload, ctx) ->
            ctx.client().execute(() -> ElaraClient.onInteractPromptPayload(payload)));
        ClientPlayNetworking.registerGlobalReceiver(VfxEventPayload.ID, (payload, ctx) ->
            ctx.client().execute(() -> ElaraClient.onVfxEventPayload(payload)));

        ClientTickEvents.END_CLIENT_TICK.register(ClientCinematicController::tickHandHoldAutopilot);
    }
}
