package xyz.apollodorus.elara.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
    public static final int CURRENT_CONFIG_VERSION = 1;

    private ConfigManager() {}

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("elara.json");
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
        if (c.tts == null) c.tts = new ElaraConfig.Tts();
        if (c.bridge == null) c.bridge = new ElaraConfig.Bridge();
        if (c.behavior == null) c.behavior = new ElaraConfig.Behavior();
        if (c.prompts == null) c.prompts = new ElaraConfig.Prompts();
        if (c.persona.displayName == null || c.persona.displayName.isBlank()) c.persona.displayName = "Elara";
        if (c.persona.skinTexture == null) c.persona.skinTexture = "";
        if (c.persona.skinTextureForm2 == null) c.persona.skinTextureForm2 = "";
        if (c.llm.fastModel == null) c.llm.fastModel = "";
        if (c.llm.fastDecisionIntervalSeconds < 6) c.llm.fastDecisionIntervalSeconds = 18;
        if (c.tts.outputFormat == null || c.tts.outputFormat.isBlank()) c.tts.outputFormat = "wav";
        if (c.tts.speed <= 0.0) c.tts.speed = 1.0;
        if (c.tts.volume <= 0.0) c.tts.volume = 1.0;
        if (c.tts.instruction == null) c.tts.instruction = "";
        if (c.tts.apiKey == null) c.tts.apiKey = "";
        if (c.tts.speaker == null) c.tts.speaker = "";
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
