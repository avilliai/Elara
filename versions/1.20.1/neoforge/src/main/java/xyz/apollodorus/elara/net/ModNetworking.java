package xyz.apollodorus.elara.net;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import xyz.apollodorus.elara.ElaraMod;

/** NeoForge 1.20.1 SimpleChannel networking (zero server-side client classloading!). */
public final class ModNetworking {
    private static final String PROTOCOL = "1";
    private static SimpleChannel CHANNEL;

    private ModNetworking() {}

    public static void registerCommon() {
        if (CHANNEL != null) return;
        CHANNEL = NetworkRegistry.newSimpleChannel(
            new Identifier(ElaraMod.MOD_ID, "main"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

        int id = 0;
        CHANNEL.messageBuilder(SpeechPayload.class, id++, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(SpeechPayload::write).decoder(SpeechPayload::read)
            .consumerMainThread((p, ctx) -> ClientBridge.handleSpeech(p)).add();
        CHANNEL.messageBuilder(TaskQueueSyncPayload.class, id++, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(TaskQueueSyncPayload::write).decoder(TaskQueueSyncPayload::read)
            .consumerMainThread((p, ctx) -> ClientBridge.handleTaskQueueSync(p)).add();
        CHANNEL.messageBuilder(CinematicPayload.class, id++, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(CinematicPayload::write).decoder(CinematicPayload::read)
            .consumerMainThread((p, ctx) -> ClientBridge.handleCinematic(p)).add();
        CHANNEL.messageBuilder(InteractPromptPayload.class, id++, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(InteractPromptPayload::write).decoder(InteractPromptPayload::read)
            .consumerMainThread((p, ctx) -> ClientBridge.handleInteractPrompt(p)).add();
        CHANNEL.messageBuilder(VfxEventPayload.class, id++, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(VfxEventPayload::write).decoder(VfxEventPayload::read)
            .consumerMainThread((p, ctx) -> ClientBridge.handleVfxEvent(p)).add();

        CHANNEL.messageBuilder(ConfigUpdatePayload.class, id++, NetworkDirection.PLAY_TO_SERVER)
            .encoder(ConfigUpdatePayload::write).decoder(ConfigUpdatePayload::read)
            .consumerMainThread((p, ctx) -> ElaraMod.applyConfigUpdate(ctx.get().getSender(), p)).add();
        CHANNEL.messageBuilder(AppearanceUpdatePayload.class, id++, NetworkDirection.PLAY_TO_SERVER)
            .encoder(AppearanceUpdatePayload::write).decoder(AppearanceUpdatePayload::read)
            .consumerMainThread((p, ctx) -> ElaraMod.applyAppearanceUpdate(ctx.get().getSender(), p)).add();
        CHANNEL.messageBuilder(OreFilterPayload.class, id++, NetworkDirection.PLAY_TO_SERVER)
            .encoder(OreFilterPayload::write).decoder(OreFilterPayload::read)
            .consumerMainThread((p, ctx) -> ElaraMod.applyOreFilterUpdate(ctx.get().getSender(), p)).add();
        CHANNEL.messageBuilder(TaskCancelPayload.class, id++, NetworkDirection.PLAY_TO_SERVER)
            .encoder(TaskCancelPayload::write).decoder(TaskCancelPayload::read)
            .consumerMainThread((p, ctx) -> ElaraMod.applyTaskCancel(ctx.get().getSender(), p)).add();
        CHANNEL.messageBuilder(TaskQueueActionPayload.class, id++, NetworkDirection.PLAY_TO_SERVER)
            .encoder(TaskQueueActionPayload::write).decoder(TaskQueueActionPayload::read)
            .consumerMainThread((p, ctx) -> ElaraMod.applyTaskQueueAction(ctx.get().getSender(), p)).add();
    }

    public static void sendToPlayer(ServerPlayerEntity player, ElaraPacket pkt) {
        if (CHANNEL != null && player != null && pkt != null) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), pkt);
        }
    }

    public static void sendToServer(ElaraPacket pkt) {
        if (CHANNEL != null && pkt != null) {
            CHANNEL.sendToServer(pkt);
        }
    }

    private static final class ClientBridge {
        static void handleSpeech(SpeechPayload p) {
            xyz.apollodorus.elara.client.ElaraClient.onSpeechPayload(net.minecraft.client.MinecraftClient.getInstance(), p);
        }
        static void handleTaskQueueSync(TaskQueueSyncPayload p) {
            xyz.apollodorus.elara.client.ElaraClient.onTaskQueueSyncPayload(net.minecraft.client.MinecraftClient.getInstance(), p);
        }
        static void handleCinematic(CinematicPayload p) {
            xyz.apollodorus.elara.client.ElaraClient.onCinematicPayload(p);
        }
        static void handleInteractPrompt(InteractPromptPayload p) {
            xyz.apollodorus.elara.client.ElaraClient.onInteractPromptPayload(p);
        }
        static void handleVfxEvent(VfxEventPayload p) {
            xyz.apollodorus.elara.client.ElaraClient.onVfxEventPayload(p);
        }
    }
}
