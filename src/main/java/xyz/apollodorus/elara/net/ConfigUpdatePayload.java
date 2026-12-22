package xyz.apollodorus.elara.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.config.ElaraConfig;

/**
 * Client -> server: updates custom displayName, Form 1/Form 2 skins, dual-model LLM,
 * Breeze TTS (custom speaker + independent voice volume), independent SFX volume,
 * Mem0 RAG vector memory (Cloudflare / OpenAI), and autonomous play-together toggles.
 */
public record ConfigUpdatePayload(
        String displayName, String skinTexture, String skinTextureForm2,
        String llmBaseURL, String llmApiKey, String llmModel, String llmFastModel,
        String ttsUrl, String ttsSpeaker, String ttsSpeakerForm2, String ttsInstruction,
        float ttsVolume, float sfxVolume,
        int ttsMaxQueueSize, float ttsCasualVoiceChance,
        boolean ragEnabled, String ragProvider,
        String ragOpenaiBaseUrl, String ragOpenaiApiKey, String ragOpenaiModel,
        String ragCfAccountId, String ragCfApiToken, String ragCfModel,
        boolean ttsEnabled, boolean fastDecisionEnabled,
        boolean autoGatherWood, boolean autoPickup, boolean autoGatherCrops,
        boolean autoStorage, boolean autoLight, boolean autoFish, boolean autoFarm,
        boolean momMode
) implements CustomPayload {

    public static final CustomPayload.Id<ConfigUpdatePayload> ID =
        new CustomPayload.Id<>(Identifier.of(ElaraMod.MOD_ID, "config_update"));

    public static final PacketCodec<RegistryByteBuf, ConfigUpdatePayload> CODEC =
        PacketCodec.of(ConfigUpdatePayload::write, ConfigUpdatePayload::read);

    private void write(RegistryByteBuf buf) {
        buf.writeString(safe(displayName));
        buf.writeString(safe(skinTexture));
        buf.writeString(safe(skinTextureForm2));
        buf.writeString(safe(llmBaseURL));
        buf.writeString(safe(llmApiKey));
        buf.writeString(safe(llmModel));
        buf.writeString(safe(llmFastModel));
        buf.writeString(safe(ttsUrl));
        buf.writeString(safe(ttsSpeaker));
        buf.writeString(safe(ttsSpeakerForm2));
        buf.writeString(safe(ttsInstruction));
        buf.writeFloat(ttsVolume);
        buf.writeFloat(sfxVolume);
        buf.writeVarInt(Math.max(1, Math.min(6, ttsMaxQueueSize)));
        buf.writeFloat(Math.max(0.0f, Math.min(1.0f, ttsCasualVoiceChance)));
        buf.writeString(safe(ragProvider));
        buf.writeString(safe(ragOpenaiBaseUrl));
        buf.writeString(safe(ragOpenaiApiKey));
        buf.writeString(safe(ragOpenaiModel));
        buf.writeString(safe(ragCfAccountId));
        buf.writeString(safe(ragCfApiToken));
        buf.writeString(safe(ragCfModel));
        buf.writeVarInt(flags());
    }

    private static ConfigUpdatePayload read(RegistryByteBuf buf) {
        String displayName = buf.readString();
        String skinTexture = buf.readString();
        String skinTextureForm2 = buf.readString();
        String llmBaseURL = buf.readString();
        String llmApiKey = buf.readString();
        String llmModel = buf.readString();
        String llmFastModel = buf.readString();
        String ttsUrl = buf.readString();
        String ttsSpeaker = buf.readString();
        String ttsSpeakerForm2 = buf.readString();
        String ttsInstruction = buf.readString();
        float ttsVolume = buf.readFloat();
        float sfxVolume = buf.readFloat();
        int ttsMaxQueueSize = Math.max(1, Math.min(6, buf.readVarInt()));
        float ttsCasualVoiceChance = Math.max(0.0f, Math.min(1.0f, buf.readFloat()));
        String ragProvider = buf.readString();
        String ragOpenaiBaseUrl = buf.readString();
        String ragOpenaiApiKey = buf.readString();
        String ragOpenaiModel = buf.readString();
        String ragCfAccountId = buf.readString();
        String ragCfApiToken = buf.readString();
        String ragCfModel = buf.readString();
        int flags = buf.readVarInt();
        return new ConfigUpdatePayload(
            displayName, skinTexture, skinTextureForm2,
            llmBaseURL, llmApiKey, llmModel, llmFastModel,
            ttsUrl, ttsSpeaker, ttsSpeakerForm2, ttsInstruction,
            ttsVolume, sfxVolume,
            ttsMaxQueueSize, ttsCasualVoiceChance,
            (flags & 512) != 0, ragProvider,
            ragOpenaiBaseUrl, ragOpenaiApiKey, ragOpenaiModel,
            ragCfAccountId, ragCfApiToken, ragCfModel,
            (flags & 1) != 0, (flags & 2) != 0,
            (flags & 4) != 0, (flags & 8) != 0, (flags & 16) != 0,
            (flags & 32) != 0, (flags & 64) != 0, (flags & 128) != 0, (flags & 256) != 0,
            (flags & 1024) != 0
        );
    }

    public static ConfigUpdatePayload fromConfig(ElaraConfig cfg) {
        return new ConfigUpdatePayload(
            safe(cfg.persona.displayName), safe(cfg.persona.skinTexture), safe(cfg.persona.skinTextureForm2),
            safe(cfg.llm.baseURL), safe(cfg.llm.apiKey), safe(cfg.llm.model), safe(cfg.llm.fastModel),
            safe(cfg.tts.url), safe(cfg.tts.speaker), safe(cfg.tts.speakerForm2), safe(cfg.tts.instruction),
            (float) cfg.tts.volume, (float) cfg.behavior.sfxVolume,
            Math.max(1, Math.min(6, cfg.tts.maxQueueSize)), (float) Math.max(0.0, Math.min(1.0, cfg.tts.casualVoiceChance)),
            cfg.rag.enabled, safe(cfg.rag.provider),
            safe(cfg.rag.openaiBaseUrl), safe(cfg.rag.openaiApiKey), safe(cfg.rag.openaiModel),
            safe(cfg.rag.cloudflareAccountId), safe(cfg.rag.cloudflareApiToken), safe(cfg.rag.cloudflareModel),
            cfg.tts.enabled, cfg.llm.fastDecisionEnabled,
            cfg.behavior.autoGatherWood, cfg.behavior.autoPickup, cfg.behavior.autoGatherCrops,
            cfg.behavior.autoStorage, cfg.behavior.autoLight, cfg.behavior.autoFish, cfg.behavior.autoFarm,
            cfg.behavior.momMode
        );
    }

    private int flags() {
        return (ttsEnabled ? 1 : 0)
            | (fastDecisionEnabled ? 2 : 0)
            | (autoGatherWood ? 4 : 0)
            | (autoPickup ? 8 : 0)
            | (autoGatherCrops ? 16 : 0)
            | (autoStorage ? 32 : 0)
            | (autoLight ? 64 : 0)
            | (autoFish ? 128 : 0)
            | (autoFarm ? 256 : 0)
            | (ragEnabled ? 512 : 0)
            | (momMode ? 1024 : 0);
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    @Override
    public CustomPayload.Id<ConfigUpdatePayload> getId() {
        return ID;
    }
}
