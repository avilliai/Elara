package xyz.apollodorus.elara.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.platform.ElaraPlatform;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Manages built-in outfit presets + external user-imported 64x64 PNG skins in {@code config/elara-skins/}.
 */
public final class SkinManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/skins");

    public static final String DEFAULT_F1 = "elara:textures/entity/elara.png";
    public static final String DEFAULT_F2 = "elara:textures/entity/elara_astral.png";

    public record SkinPreset(String id, String label, String skin1Spec, String skin2Spec, boolean builtIn) {}

    private static final Map<String, Identifier> RESOLVED_CACHE = new ConcurrentHashMap<>();

    private SkinManager() {}

    public static void clearCache() {
        RESOLVED_CACHE.clear();
    }

    /**
     * Normalizes a skin spec before syncing to a multiplayer server so local OS absolute paths inside
     * {@code config/elara-skins/} become clean relative filenames (no host path leakage!).
     */
    public static String normalizeSpecForSync(String spec) {
        if (spec == null || spec.isBlank()) return "";
        String trimmed = spec.trim();
        if (trimmed.startsWith("elara:") || (trimmed.contains(":") && !trimmed.contains("\\") && !trimmed.contains("/"))) {
            return trimmed;
        }
        try {
            Path p = Path.of(trimmed).toAbsolutePath().normalize();
            Path dir = skinsDir().toAbsolutePath().normalize();
            if (p.startsWith(dir)) {
                return p.getFileName().toString();
            }
        } catch (Exception ignored) {}
        return trimmed;
    }

    /** Cached per-entity skin lookup so each player's Elara can render a distinct synced skin at 0 per-frame I/O cost. */
    public static Identifier resolveCachedTexture(String spec, Identifier fallback) {
        if (spec == null || spec.isBlank()) return fallback;
        String trimmed = spec.trim();
        return RESOLVED_CACHE.computeIfAbsent(trimmed, key -> {
            String safeHash = Integer.toHexString(key.hashCode());
            return resolveTexture(key, fallback, "entity_skin_" + safeHash);
        });
    }

    public static Path skinsDir() {
        Path dir = ElaraPlatform.configDir().resolve("elara-skins");
        try {
            Files.createDirectories(dir);
        } catch (Exception ignored) {}
        return dir;
    }

    /** Returns built-in default outfit followed by all external .png files in {@code config/elara-skins/}. */
    public static List<SkinPreset> listPresets() {
        List<SkinPreset> out = new ArrayList<>();
        out.add(new SkinPreset("default", "默认套装（Elara）", DEFAULT_F1, DEFAULT_F2, true));

        Path dir = skinsDir();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .forEach(p -> {
                        String fname = p.getFileName().toString();
                        String spec = p.toAbsolutePath().toString();
                        out.add(new SkinPreset("ext:" + fname, "外部 · " + fname, spec, spec, false));
                    });
            } catch (Exception e) {
                LOGGER.warn("[elara] failed scanning config/elara-skins: {}", e.toString());
            }
        }
        return out;
    }

    /** Validates a 64x64 (or compatible) PNG file and copies it into {@code config/elara-skins/}. */
    public static Path importExternalPng(Path source) throws Exception {
        if (source == null || !Files.isRegularFile(source)) {
            throw new IllegalArgumentException("文件不存在: " + source);
        }
        try (InputStream in = Files.newInputStream(source)) {
            NativeImage img = NativeImage.read(in);
            int w = img.getWidth(), h = img.getHeight();
            img.close();
            if (w < 32 || h < 32) {
                throw new IllegalArgumentException("PNG 尺寸过小 (" + w + "x" + h + ")，需要 64x64 皮肤贴图");
            }
        }
        String rawName = source.getFileName().toString().replaceAll("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]", "_");
        if (!rawName.toLowerCase(Locale.ROOT).endsWith(".png")) rawName += ".png";
        Path dest = skinsDir().resolve(rawName);
        if (!source.toAbsolutePath().normalize().equals(dest.toAbsolutePath().normalize())) {
            Files.copy(source, dest, StandardCopyOption.REPLACE_EXISTING);
        }
        LOGGER.info("[elara] imported external skin -> {}", dest);
        return dest;
    }

    /** Resolves a config spec (blank, Identifier string, relative config/elara-skins name, or absolute Path) to a live Texture Identifier. */
    public static Identifier resolveTexture(String spec, Identifier fallback, String dynamicKey) {
        if (spec == null || spec.isBlank()) return fallback;
        String trimmed = spec.trim();
        try {
            Path direct = Path.of(trimmed);
            if (!Files.isRegularFile(direct)) {
                Path inSkins = skinsDir().resolve(trimmed);
                if (Files.isRegularFile(inSkins)) direct = inSkins;
            }
            if (Files.isRegularFile(direct)) {
                try (InputStream in = Files.newInputStream(direct)) {
                    NativeImage image = NativeImage.read(in);
                    NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> "elara-" + dynamicKey, image);
                    Identifier id = Identifier.of(ElaraMod.MOD_ID, dynamicKey);
                    MinecraftClient.getInstance().getTextureManager().registerTexture(id, tex);
                    return id;
                }
            }
            Identifier parsed = Identifier.tryParse(trimmed);
            if (parsed != null) return parsed;
        } catch (Exception e) {
            LOGGER.warn("[elara] failed to resolve skin '{}', falling back: {}", trimmed, e.toString());
        }
        return fallback;
    }
}
