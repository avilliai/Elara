package xyz.apollodorus.elara.neoforge;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.entity.FlyingItemEntityRenderer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import xyz.apollodorus.elara.block.ModBlocks;
import xyz.apollodorus.elara.client.ClientCinematicController;
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.client.render.ArcaneGrimoireEntityRenderer;
import xyz.apollodorus.elara.client.render.ElaraEntityModel;
import xyz.apollodorus.elara.client.render.ElaraEntityRenderer;
import xyz.apollodorus.elara.client.render.ModEntityModelLayers;
import xyz.apollodorus.elara.client.screen.CompanionScreen;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.platform.ElaraPlatform;
import xyz.apollodorus.elara.screen.ModScreens;

/** NeoForge 1.21.1 client setup (loaded strictly on Dist.CLIENT). */
public final class ElaraNeoForgeClient {
    private ElaraNeoForgeClient() {}

    public static void init(IEventBus modBus) {
        ElaraPlatform.setC2SSender(PacketDistributor::sendToServer);

        modBus.addListener((FMLClientSetupEvent e) -> e.enqueueWork(() -> {
            ElaraClient.initCommon();
            RenderLayers.setRenderLayer(ModBlocks.STARLIGHT_BLOCK, RenderLayer.getTranslucent());
            RenderLayers.setRenderLayer(ModBlocks.ASTRAL_METEOR_BLOCK, RenderLayer.getTranslucent());
        }));

        modBus.addListener((EntityRenderersEvent.RegisterLayerDefinitions e) ->
            e.registerLayerDefinition(ModEntityModelLayers.ELARA, ElaraEntityModel::getTexturedModelData));

        modBus.addListener((EntityRenderersEvent.RegisterRenderers e) -> {
            e.registerEntityRenderer(ElaraEntities.COMPANION, ElaraEntityRenderer::new);
            e.registerEntityRenderer(ElaraEntities.STAR_BOLT, FlyingItemEntityRenderer::new);
            e.registerEntityRenderer(ElaraEntities.STAR_BEACON, FlyingItemEntityRenderer::new);
            e.registerEntityRenderer(ElaraEntities.ARCANE_GRIMOIRE, ArcaneGrimoireEntityRenderer::new);
        });

        modBus.addListener((RegisterMenuScreensEvent e) ->
            e.register(ModScreens.COMPANION, CompanionScreen::new));

        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) ->
            ClientCinematicController.tickHandHoldAutopilot(MinecraftClient.getInstance()));
    }
}
