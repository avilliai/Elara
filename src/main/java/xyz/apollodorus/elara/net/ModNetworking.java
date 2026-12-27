package xyz.apollodorus.elara.net;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/** Registers custom S2C and C2S payloads. */
public final class ModNetworking {
    private ModNetworking() {}

    public static void registerCommon() {
        PayloadTypeRegistry.playS2C().register(SpeechPayload.ID, SpeechPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(TaskQueueSyncPayload.ID, TaskQueueSyncPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(CinematicPayload.ID, CinematicPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(InteractPromptPayload.ID, InteractPromptPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(VfxEventPayload.ID, VfxEventPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ConfigUpdatePayload.ID, ConfigUpdatePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(AppearanceUpdatePayload.ID, AppearanceUpdatePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(OreFilterPayload.ID, OreFilterPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(TaskCancelPayload.ID, TaskCancelPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(TaskQueueActionPayload.ID, TaskQueueActionPayload.CODEC);
    }
}
