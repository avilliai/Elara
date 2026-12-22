package xyz.apollodorus.elara.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.platform.ElaraPlatform;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Loads / saves {@link ElaraConfig} from {@code config/elara.json}. */
public final class ConfigManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/config");
    private static final Type STRING_LIST_TYPE = new TypeToken<List<String>>() {}.getType();

    private static final Gson GSON = new GsonBuilder()
        .setPrettyPrinting()
        .registerTypeAdapter(STRING_LIST_TYPE, (JsonDeserializer<List<String>>) (json, type, ctx) -> {
            List<String> out = new ArrayList<>();
            if (json == null || json.isJsonNull()) return out;
            if (json.isJsonArray()) {
                for (JsonElement e : json.getAsJsonArray()) {
                    if (e != null && !e.isJsonNull()) out.add(e.getAsString());
                }
            } else if (json.isJsonPrimitive()) {
                out.add(json.getAsString());
            }
            return out;
        })
        .create();

    private static volatile ElaraConfig config = new ElaraConfig();
    public static final int CURRENT_CONFIG_VERSION = 7;

    private ConfigManager() {}

    private static Path path() {
        return ElaraPlatform.configDir().resolve("elara.json");
    }

    public static ElaraConfig get() {
        return config;
    }

    public static ElaraConfig load() {
        Path file = path();
        try {
            if (Files.notExists(file)) {
                ElaraConfig fresh = new ElaraConfig();
                fresh.configVersion = CURRENT_CONFIG_VERSION;
                save(fresh);
                config = fresh;
                LOGGER.info("[elara] wrote default config to {}", file);
                return config;
            }
            String json = Files.readString(file, StandardCharsets.UTF_8);
            ElaraConfig loaded = GSON.fromJson(json, ElaraConfig.class);
            if (loaded == null) loaded = new ElaraConfig();
            sanitizeDefaults(loaded);
            if (loaded.configVersion < CURRENT_CONFIG_VERSION) {
                if (loaded.configVersion < 5 && loaded.behavior != null && loaded.behavior.reviveMaxCost > 10) {
                    loaded.behavior.reviveMaxCost = 10;
                }
                if (loaded.configVersion < 6 && loaded.behavior != null) {
                    if (loaded.behavior.domainRadius <= 15) loaded.behavior.domainRadius = 30;
                    loaded.behavior.momMode = true;
                }
                if (loaded.configVersion < 7 && loaded.behavior != null) {
                    if (loaded.behavior.momSlowFallCooldownSeconds >= 20) loaded.behavior.momSlowFallCooldownSeconds = 10;
                    if (loaded.behavior.momSprintBuffCooldownSeconds >= 24) loaded.behavior.momSprintBuffCooldownSeconds = 14;
                }
                loaded.configVersion = CURRENT_CONFIG_VERSION;
                save(loaded);
            }
            // Optional env-var key override (never written back to disk)
            String envKey = System.getenv("ELARA_API_KEY");
            if (envKey == null || envKey.isBlank()) envKey = System.getenv("MC_BOT_API_KEY");
            if (envKey == null || envKey.isBlank()) envKey = System.getenv("OPENAI_API_KEY");
            if (envKey != null && !envKey.isBlank()) loaded.llm.apiKey = envKey;
            config = loaded;
            LOGGER.info("[elara] loaded config from {}", file);
            return config;
        } catch (Exception e) {
            LOGGER.error("[elara] failed to load config, using defaults", e);
            config = new ElaraConfig();
            return config;
        }
    }

    private static void sanitizeDefaults(ElaraConfig c) {
        if (c.persona == null) c.persona = new ElaraConfig.Persona();
        if (c.llm == null) c.llm = new ElaraConfig.Llm();
        if (c.rag == null) c.rag = new ElaraConfig.Rag();
        if (c.tts == null) c.tts = new ElaraConfig.Tts();
        if (c.bridge == null) c.bridge = new ElaraConfig.Bridge();
        if (c.multiplayer == null) c.multiplayer = new ElaraConfig.Multiplayer();
        if (c.behavior == null) c.behavior = new ElaraConfig.Behavior();
        if (c.prompts == null) c.prompts = new ElaraConfig.Prompts();
        if (c.persona.displayName == null || c.persona.displayName.isBlank()) c.persona.displayName = "Elara";
        if (c.persona.skinTexture == null) c.persona.skinTexture = "";
        if (c.persona.skinTextureForm2 == null) c.persona.skinTextureForm2 = "";
        if (c.llm.fastModel == null) c.llm.fastModel = "";
        if (c.llm.fastDecisionIntervalSeconds < 6) c.llm.fastDecisionIntervalSeconds = 18;
        if (c.llm.rejectedResponseModels == null) c.llm.rejectedResponseModels = List.of("ministral-3-3b");
        if (c.llm.rejectedModelMaxRetries < 12) c.llm.rejectedModelMaxRetries = 20;

        if (c.rag.provider == null || c.rag.provider.isBlank()) c.rag.provider = "cloudflare";
        if (c.rag.openaiBaseUrl == null) c.rag.openaiBaseUrl = "";
        if (c.rag.openaiApiKey == null) c.rag.openaiApiKey = "";
        if (c.rag.openaiModel == null || c.rag.openaiModel.isBlank()) c.rag.openaiModel = "text-embedding-3-small";
        if (c.rag.openaiQueryInstruction == null) c.rag.openaiQueryInstruction = "";
        if (c.rag.cloudflareAccountId == null) c.rag.cloudflareAccountId = "";
        if (c.rag.cloudflareApiToken == null) c.rag.cloudflareApiToken = "";
        if (c.rag.cloudflareModel == null || c.rag.cloudflareModel.isBlank()) c.rag.cloudflareModel = "@cf/baai/bge-m3";
        if (c.rag.cloudflareQueryInstruction == null) c.rag.cloudflareQueryInstruction = "";
        if (c.rag.topK <= 0) c.rag.topK = 5;
        if (c.rag.minScore < 0.0 || c.rag.minScore > 1.0) c.rag.minScore = 0.34;
        if (c.rag.extractEveryTurns <= 0) c.rag.extractEveryTurns = 2;
        if (c.rag.timeoutSeconds < 5) c.rag.timeoutSeconds = 25;
        if (c.rag.maxFactsPerOwner < 20) c.rag.maxFactsPerOwner = 300;

        if (c.tts.outputFormat == null || c.tts.outputFormat.isBlank()) c.tts.outputFormat = "wav";
        if (c.tts.speed <= 0.0) c.tts.speed = 1.0;
        if (Double.isNaN(c.tts.volume) || c.tts.volume < 0.0) c.tts.volume = 1.0;
        if (c.tts.volume > 2.0) c.tts.volume = 2.0;
        if (c.tts.instruction == null) c.tts.instruction = "";
        if (c.tts.apiKey == null) c.tts.apiKey = "";
        if (c.tts.speaker == null) c.tts.speaker = "";
        if (c.tts.speakerForm2 == null) c.tts.speakerForm2 = "";
        if (c.tts.maxQueueSize < 1) c.tts.maxQueueSize = 2;
        if (c.tts.maxQueueSize > 6) c.tts.maxQueueSize = 6;
        if (Double.isNaN(c.tts.casualVoiceChance)) c.tts.casualVoiceChance = 0.30;
        if (c.tts.casualVoiceChance < 0.0) c.tts.casualVoiceChance = 0.0;
        if (c.tts.casualVoiceChance > 1.0) c.tts.casualVoiceChance = 1.0;

        if (c.behavior.skillEnergyCost <= 0) c.behavior.skillEnergyCost = 100;
        if (c.behavior.skillEnergyPerHit <= 0) c.behavior.skillEnergyPerHit = 18;
        if (c.behavior.skillEnergyPerDodge <= 0) c.behavior.skillEnergyPerDodge = 22;
        if (c.behavior.form1DodgeChance <= 0.0 || c.behavior.form1DodgeChance > 1.0) c.behavior.form1DodgeChance = 0.20;
        if (c.behavior.form2DodgeChance <= 0.0 || c.behavior.form2DodgeChance > 1.0) c.behavior.form2DodgeChance = 0.40;
        if (Double.isNaN(c.behavior.sfxVolume) || c.behavior.sfxVolume < 0.0) c.behavior.sfxVolume = 1.0;
        if (c.behavior.sfxVolume > 2.0) c.behavior.sfxVolume = 2.0;
        if (c.behavior.excludedOres == null) {
            c.behavior.excludedOres = new ArrayList<>(List.of("minecraft:copper", "minecraft:gold", "minecraft:quartz"));
        }
        if (c.behavior.enabledModdedOres == null) {
            c.behavior.enabledModdedOres = new ArrayList<>();
        }

        if (c.behavior.reviveBaseCost < 0) c.behavior.reviveBaseCost = 1;
        if (c.behavior.reviveMaxCost <= 0) c.behavior.reviveMaxCost = 10;
        if (c.behavior.domainRadius < 6) c.behavior.domainRadius = 30;
        if (c.behavior.momHealCooldownSeconds < 10) c.behavior.momHealCooldownSeconds = 150;
        if (c.behavior.momPurifyCooldownSeconds < 5) c.behavior.momPurifyCooldownSeconds = 35;
        if (c.behavior.momSlowFallCooldownSeconds < 3) c.behavior.momSlowFallCooldownSeconds = 10;
        if (c.behavior.momSprintBuffCooldownSeconds < 3) c.behavior.momSprintBuffCooldownSeconds = 14;
        if (c.behavior.momReviveCooldownSeconds < 15) c.behavior.momReviveCooldownSeconds = 180;

        if (c.multiplayer.chatTriggerMode == null || c.multiplayer.chatTriggerMode.isBlank()) {
            c.multiplayer.chatTriggerMode = "auto";
        }
        if (c.multiplayer.mentionPrefix == null || c.multiplayer.mentionPrefix.isBlank()) {
            c.multiplayer.mentionPrefix = "@";
        }
        if (c.multiplayer.chatCooldownSeconds < 0) c.multiplayer.chatCooldownSeconds = 2;
        if (c.multiplayer.maxConcurrentLlmThreads < 2) c.multiplayer.maxConcurrentLlmThreads = 8;

        if (c.bridge.adapterSource == null || c.bridge.adapterSource.isBlank()) c.bridge.adapterSource = "minecraft";
        if (c.bridge.httpHost == null || c.bridge.httpHost.isBlank()) c.bridge.httpHost = "127.0.0.1";
        if (c.bridge.httpPort <= 0) c.bridge.httpPort = 25580;
    }

    public static void save(ElaraConfig cfg) {
        Path file = path();
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(cfg), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.error("[elara] failed to save config", e);
        }
    }
}
