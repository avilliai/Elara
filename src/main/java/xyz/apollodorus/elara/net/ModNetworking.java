package xyz.apollodorus.elara.net;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/** Registers custom S2C and C2S payloads. */
public final class ModNetworking {
    private ModNetworking() {}

    public static void registerCommon() {
        PayloadTypeRegistry.playS2C().register(SpeechPayload.ID, SpeechPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ConfigUpdatePayload.ID, ConfigUpdatePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(OreFilterPayload.ID, OreFilterPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(TaskCancelPayload.ID, TaskCancelPayload.CODEC);
    }
}
