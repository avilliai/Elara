package xyz.apollodorus.elara.modpack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persistent Modpack Skill &amp; Knowledge Base ({@code config/elara-knowledge.json}).
 * Stores how Elara interacts with modded blocks (e.g. Create hand crank), modded guns/weapons,
 * and curios/accessories — learned via player observation or natural-language teaching!
 */
public final class LearnedKnowledgeStore {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/knowledge");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<LinkedHashMap<String, SkillEntry>>() {}.getType();

    public static final class SkillEntry {
        public String id = "";
        public String category = "block_station"; // block_station | ranged_weapon | melee_weapon | accessory | utility_item
        public String mode = "hold_use";          // hold_use | pulse_use | sneak_use | attack | charge_release | passive_curio
        public int intervalTicks = 5;
        public String note = "";
        public long updatedAt = System.currentTimeMillis();

        public SkillEntry() {}
        public SkillEntry(String id, String category, String mode, int intervalTicks, String note) {
            this.id = id;
            this.category = category;
            this.mode = mode;
            this.intervalTicks = Math.clamp(intervalTicks, 1, 200);
            this.note = note == null ? "" : note;
            this.updatedAt = System.currentTimeMillis();
        }
    }

    private static final Map<String, SkillEntry> ENTRIES = new ConcurrentHashMap<>();
    private static volatile boolean loaded = false;

    private LearnedKnowledgeStore() {}

    public static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("elara-knowledge.json");
    }

    public static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        // Built-in starter modpack intuition (user/LLM teaching overrides freely)
        seedDefault("create:hand_crank", "block_station", "hold_use", 4, "机械动力手摇曲柄：守在旁边高频右键持续输出旋转应力(SU)");
        seedDefault("create:valve_handle", "block_station", "pulse_use", 20, "机械动力阀门手轮：右键旋转调节角度");
        seedDefault("create:deployer", "block_station", "pulse_use", 20, "机械动力动力臂：可交互配置或补给物品");
        seedDefault("minecraft:lever", "block_station", "pulse_use", 40, "拉杆开关：右键切换红石信号");
        seedDefault("minecraft:bell", "block_station", "pulse_use", 30, "钟：右键敲响");

        Path f = file();
        if (Files.isRegularFile(f)) {
            try {
                Map<String, SkillEntry> disk = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), MAP_TYPE);
                if (disk != null) ENTRIES.putAll(disk);
            } catch (Exception e) {
                LOGGER.warn("[elara] failed reading {}: {}", f, e.toString());
            }
        }
    }

    private static void seedDefault(String id, String cat, String mode, int interval, String note) {
        ENTRIES.putIfAbsent(id, new SkillEntry(id, cat, mode, interval, note));
    }

    public static SkillEntry get(String id) {
        ensureLoaded();
        return id == null ? null : ENTRIES.get(id.trim().toLowerCase());
    }

    public static Collection<SkillEntry> all() {
        ensureLoaded();
        return ENTRIES.values();
    }

    public static synchronized SkillEntry learn(String id, String category, String mode, int intervalTicks, String note) {
        ensureLoaded();
        String key = id.trim().toLowerCase();
        SkillEntry entry = new SkillEntry(key, category, mode, intervalTicks, note);
        ENTRIES.put(key, entry);
        save();
        LOGGER.info("[elara] learned skill [{}] ({}/{}, {}t): {}", key, category, mode, entry.intervalTicks, note);
        return entry;
    }

    public static synchronized void save() {
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            Files.writeString(f, GSON.toJson(new LinkedHashMap<>(ENTRIES)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("[elara] failed saving elara-knowledge.json: {}", e.toString());
        }
    }
}
