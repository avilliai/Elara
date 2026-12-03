package xyz.apollodorus.elara.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

/**
 * Client -> server: updates custom displayName, Form 1/Form 2 skins, dual-model LLM,
 * Breeze TTS, and autonomous play-together toggles from the in-game config panel.
 */
public record ConfigUpdatePayload(
        String displayName, String skinTexture, String skinTextureForm2,
        String llmBaseURL, String llmApiKey, String llmModel, String llmFastModel,
        String ttsUrl, String ttsSpeaker, String ttsInstruction,
        boolean ttsEnabled, boolean fastDecisionEnabled,
        boolean autoGatherWood, boolean autoPickup, boolean autoGatherCrops,
        boolean autoStorage, boolean autoLight, boolean autoFish, boolean autoFarm
) implements CustomPayload {

    public static final CustomPayload.Id<ConfigUpdatePayload> ID =
        new CustomPayload.Id<>(Identifier.of(ElaraMod.MOD_ID, "config_update"));

    public static final PacketCodec<RegistryByteBuf, ConfigUpdatePayload> CODEC = PacketCodec.tuple(
        PacketCodecs.STRING, ConfigUpdatePayload::displayName,
        PacketCodecs.STRING, ConfigUpdatePayload::skinTexture,
        PacketCodecs.STRING, ConfigUpdatePayload::skinTextureForm2,
        PacketCodecs.STRING, ConfigUpdatePayload::llmBaseURL,
        PacketCodecs.STRING, ConfigUpdatePayload::llmApiKey,
        PacketCodecs.STRING, ConfigUpdatePayload::llmModel,
        PacketCodecs.STRING, ConfigUpdatePayload::llmFastModel,
        PacketCodecs.STRING, ConfigUpdatePayload::ttsUrl,
        PacketCodecs.STRING, ConfigUpdatePayload::ttsSpeaker,
        PacketCodecs.STRING, ConfigUpdatePayload::ttsInstruction,
        PacketCodecs.VAR_INT, ConfigUpdatePayload::flags,
        ConfigUpdatePayload::fromWire
    );

    private int flags() {
        return (ttsEnabled ? 1 : 0)
            | (fastDecisionEnabled ? 2 : 0)
            | (autoGatherWood ? 4 : 0)
            | (autoPickup ? 8 : 0)
            | (autoGatherCrops ? 16 : 0)
            | (autoStorage ? 32 : 0)
            | (autoLight ? 64 : 0)
            | (autoFish ? 128 : 0)
            | (autoFarm ? 256 : 0);
    }

    private static ConfigUpdatePayload fromWire(
            String displayName, String skinTexture, String skinTextureForm2,
            String llmBaseURL, String llmApiKey, String llmModel, String llmFastModel,
            String ttsUrl, String ttsSpeaker, String ttsInstruction, int flags) {
        return new ConfigUpdatePayload(
            displayName, skinTexture, skinTextureForm2,
            llmBaseURL, llmApiKey, llmModel, llmFastModel,
            ttsUrl, ttsSpeaker, ttsInstruction,
            (flags & 1) != 0, (flags & 2) != 0,
            (flags & 4) != 0, (flags & 8) != 0, (flags & 16) != 0,
            (flags & 32) != 0, (flags & 64) != 0, (flags & 128) != 0, (flags & 256) != 0);
    }

    @Override
    public CustomPayload.Id<ConfigUpdatePayload> getId() {
        return ID;
    }
}
