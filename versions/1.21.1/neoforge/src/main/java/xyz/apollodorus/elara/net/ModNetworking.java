package xyz.apollodorus.elara.net;

import net.minecraft.server.network.ServerPlayerEntity;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import xyz.apollodorus.elara.ElaraMod;

/** NeoForge 1.21.1 payload registration (S2C & C2S with zero server-side client classloading!). */
public final class ModNetworking {
    private ModNetworking() {}

    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar reg = event.registrar("1");

        // S2C payloads (invokes client handler reflectively / lazily only on physical client)
        reg.playToClient(SpeechPayload.ID, SpeechPayload.CODEC, (payload, ctx) ->
            ctx.enqueueWork(() -> ClientBridge.handleSpeech(payload)));
        reg.playToClient(TaskQueueSyncPayload.ID, TaskQueueSyncPayload.CODEC, (payload, ctx) ->
            ctx.enqueueWork(() -> ClientBridge.handleTaskQueueSync(payload)));
        reg.playToClient(CinematicPayload.ID, CinematicPayload.CODEC, (payload, ctx) ->
            ctx.enqueueWork(() -> ClientBridge.handleCinematic(payload)));
        reg.playToClient(InteractPromptPayload.ID, InteractPromptPayload.CODEC, (payload, ctx) ->
            ctx.enqueueWork(() -> ClientBridge.handleInteractPrompt(payload)));
        reg.playToClient(VfxEventPayload.ID, VfxEventPayload.CODEC, (payload, ctx) ->
            ctx.enqueueWork(() -> ClientBridge.handleVfxEvent(payload)));

        // C2S payloads
        reg.playToServer(ConfigUpdatePayload.ID, ConfigUpdatePayload.CODEC, (payload, ctx) ->
            ctx.enqueueWork(() -> {
                if (ctx.player() instanceof ServerPlayerEntity sp) ElaraMod.applyConfigUpdate(sp, payload);
            }));
        reg.playToServer(AppearanceUpdatePayload.ID, AppearanceUpdatePayload.CODEC, (payload, ctx) ->
            ctx.enqueueWork(() -> {
                if (ctx.player() instanceof ServerPlayerEntity sp) ElaraMod.applyAppearanceUpdate(sp, payload);
            }));
        reg.playToServer(OreFilterPayload.ID, OreFilterPayload.CODEC, (payload, ctx) ->
            ctx.enqueueWork(() -> {
                if (ctx.player() instanceof ServerPlayerEntity sp) ElaraMod.applyOreFilterUpdate(sp, payload);
            }));
        reg.playToServer(TaskCancelPayload.ID, TaskCancelPayload.CODEC, (payload, ctx) ->
            ctx.enqueueWork(() -> {
                if (ctx.player() instanceof ServerPlayerEntity sp) ElaraMod.applyTaskCancel(sp, payload);
            }));
        reg.playToServer(TaskQueueActionPayload.ID, TaskQueueActionPayload.CODEC, (payload, ctx) ->
            ctx.enqueueWork(() -> {
                if (ctx.player() instanceof ServerPlayerEntity sp) ElaraMod.applyTaskQueueAction(sp, payload);
            }));
    }

    /** Lazy client dispatch holder so dedicated servers NEVER load net.minecraft.client.* classes! */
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

    public static void registerCommon() {}
}
