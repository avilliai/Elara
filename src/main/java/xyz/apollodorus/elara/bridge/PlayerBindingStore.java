package xyz.apollodorus.elara.bridge;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.WorldSavePath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persists Minecraft Player UUID <-> QQ user_id bindings in {@code <world>/data/elara_qq_bindings.json},
 * mirroring Eridanus's {@code /bind <qq_id>} cross-platform memory sharing convention.
 */
public final class PlayerBindingStore {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/bridge");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, Long>>() {}.getType();

    private static final Map<UUID, Long> BINDINGS = new ConcurrentHashMap<>();
    private static Path filePath;

    private PlayerBindingStore() {}

    public static void init(MinecraftServer server) {
        BINDINGS.clear();
        filePath = server.getSavePath(WorldSavePath.ROOT).resolve("data").resolve("elara_qq_bindings.json");
        if (Files.exists(filePath)) {
            try {
                String json = Files.readString(filePath, StandardCharsets.UTF_8);
                Map<String, Long> loaded = GSON.fromJson(json, MAP_TYPE);
                if (loaded != null) {
                    for (Map.Entry<String, Long> e : loaded.entrySet()) {
                        try {
                            if (e.getValue() != null && e.getValue() > 0) {
                                BINDINGS.put(UUID.fromString(e.getKey()), e.getValue());
                            }
                        } catch (IllegalArgumentException ignored) {}
                    }
                }
                LOGGER.info("[elara/bridge] loaded {} QQ player bindings", BINDINGS.size());
            } catch (Exception e) {
                LOGGER.warn("[elara/bridge] failed to read bindings: {}", e.toString());
            }
        }
    }

    public static void bind(UUID playerUuid, long qqId) {
        if (playerUuid == null || qqId <= 0) return;
        BINDINGS.put(playerUuid, qqId);
        save();
    }

    public static boolean unbind(UUID playerUuid) {
        if (playerUuid == null) return false;
        boolean removed = BINDINGS.remove(playerUuid) != null;
        if (removed) save();
        return removed;
    }

    public static long getQqId(UUID playerUuid, long fallback) {
        if (playerUuid == null) return fallback;
        return BINDINGS.getOrDefault(playerUuid, fallback);
    }

    public static Map<UUID, Long> snapshot() {
        return Collections.unmodifiableMap(BINDINGS);
    }

    public static void flush() {
        save();
        BINDINGS.clear();
        filePath = null;
    }

    private static void save() {
        if (filePath == null) return;
        try {
            Files.createDirectories(filePath.getParent());
            Map<String, Long> out = new java.util.LinkedHashMap<>();
            for (Map.Entry<UUID, Long> e : BINDINGS.entrySet()) {
                out.put(e.getKey().toString(), e.getValue());
            }
            Files.writeString(filePath, GSON.toJson(out), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("[elara/bridge] failed to save bindings: {}", e.toString());
        }
    }
}
