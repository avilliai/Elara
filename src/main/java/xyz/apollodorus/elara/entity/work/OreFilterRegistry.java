package xyz.apollodorus.elara.entity.work;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Modpack-Compatible Dynamic Ore Category Registry, Default Exclusion Rules &amp; Priority Engine:
 * <ul>
 *   <li>Dynamically discovers ALL ore blocks across vanilla AND installed modpacks from {@link Registries#BLOCK}
 *       (grouping variants like {@code diamond_ore} + {@code deepslate_diamond_ore} into one clean {@link OreFamily}).</li>
 *   <li><b>Vanilla Defaults</b>: Copper, Gold, and Nether Quartz are excluded by default; Diamond, Ancient Debris,
 *       Emerald, Iron, Redstone, Lapis, and Coal are enabled by default.</li>
 *   <li><b>Modpack Defaults</b>: ALL non-vanilla ores ({@code !namespace.equals("minecraft")}) are
 *       <b>excluded by default</b> until the player explicitly toggles them on in the Ore Filter UI or via {@code /elara allow}!</li>
 *   <li><b>Rare Ore Priority</b>: Ancient Debris (100) &gt; Diamond (95) &gt; Emerald (85) &gt; Iron (55) &gt; ... so visible
 *       rare ores ALWAYS outrank closer common ores!</li>
 * </ul>
 */
public final class OreFilterRegistry {
    private OreFilterRegistry() {}

    public static final int RARE_PRIORITY_THRESHOLD = 80;

    public static final List<String> DEFAULT_EXCLUDED_VANILLA_ORES = List.of(
        "minecraft:copper",
        "minecraft:gold",
        "minecraft:quartz"
    );

    public record OreFamily(
        String id,
        String displayName,
        String namespace,
        boolean vanilla,
        int priority,
        Block iconBlock,
        List<Block> blocks
    ) {}

    private static volatile List<OreFamily> cachedFamilies;
    private static volatile Map<Block, OreFamily> cachedByBlock;
    private static volatile int lastRegistrySize = -1;

    private static synchronized void ensureBuilt() {
        int curSize = Registries.BLOCK.size();
        if (cachedFamilies != null && lastRegistrySize == curSize) return;

        Map<String, List<Block>> grouped = new LinkedHashMap<>();
        for (Block b : Registries.BLOCK) {
            if (b == Blocks.AIR) continue;
            if (!WorkUtil.isOre(b.getDefaultState())) continue;
            String famId = canonicalFamilyId(b);
            grouped.computeIfAbsent(famId, k -> new ArrayList<>()).add(b);
        }

        List<OreFamily> families = new ArrayList<>(grouped.size());
        Map<Block, OreFamily> byBlock = new HashMap<>();

        for (Map.Entry<String, List<Block>> entry : grouped.entrySet()) {
            String famId = entry.getKey();
            List<Block> blocks = List.copyOf(entry.getValue());
            String ns = famId.contains(":") ? famId.substring(0, famId.indexOf(':')) : "minecraft";
            boolean vanilla = "minecraft".equals(ns);
            Block icon = pickIconBlock(blocks);
            int prio = computePriority(famId, vanilla);
            String label = buildDisplayName(famId, icon, vanilla);

            OreFamily fam = new OreFamily(famId, label, ns, vanilla, prio, icon, blocks);
            families.add(fam);
            for (Block b : blocks) byBlock.put(b, fam);
        }

        // Sort: vanilla first (by priority descending), then modded ores alphabetically by namespace & id
        families.sort(Comparator
            .comparing((OreFamily f) -> !f.vanilla())
            .thenComparing(Comparator.comparingInt(OreFamily::priority).reversed())
            .thenComparing(OreFamily::id));

        cachedFamilies = List.copyOf(families);
        cachedByBlock = Map.copyOf(byBlock);
        lastRegistrySize = curSize;
    }

    /** Returns all dynamically discovered vanilla + modpack ore families. */
    public static List<OreFamily> allFamilies() {
        ensureBuilt();
        return cachedFamilies;
    }

    /** Looks up the {@link OreFamily} for any ore block, or null if not an ore. */
    public static OreFamily familyOf(Block block) {
        if (block == null) return null;
        ensureBuilt();
        return cachedByBlock.get(block);
    }

    /** Looks up the {@link OreFamily} corresponding to an Item (ore block, raw ore, gem, ingot, scrap). */
    public static OreFamily familyOfItem(Item item) {
        if (item == null || item == Items.AIR) return null;
        Block b = Block.getBlockFromItem(item);
        if (b != Blocks.AIR) {
            OreFamily f = familyOf(b);
            if (f != null) return f;
        }
        Identifier id = Registries.ITEM.getId(item);
        String ns = id.getNamespace();
        String p = id.getPath().toLowerCase(Locale.ROOT);
        if ("minecraft".equals(ns)) {
            if (p.contains("ancient_debris") || p.contains("netherite_scrap")) return findById("minecraft:ancient_debris");
            if (p.contains("diamond")) return findById("minecraft:diamond");
            if (p.contains("emerald")) return findById("minecraft:emerald");
            if (p.contains("iron")) return findById("minecraft:iron");
            if (p.contains("gold")) return findById("minecraft:gold");
            if (p.contains("copper")) return findById("minecraft:copper");
            if (p.contains("coal")) return findById("minecraft:coal");
            if (p.contains("redstone")) return findById("minecraft:redstone");
            if (p.contains("lapis")) return findById("minecraft:lapis");
            if (p.contains("quartz")) return findById("minecraft:quartz");
        }
        String base = normalizeOreToken(p);
        OreFamily exact = findById(ns + ":" + base);
        if (exact != null) return exact;
        for (OreFamily f : allFamilies()) {
            if (f.namespace().equals(ns) && f.id().endsWith(":" + base)) return f;
        }
        return null;
    }

    public static OreFamily findById(String familyId) {
        if (familyId == null || familyId.isBlank()) return null;
        ensureBuilt();
        for (OreFamily f : cachedFamilies) {
            if (f.id().equals(familyId)) return f;
        }
        return null;
    }

    /** Returns true if this ore family is currently enabled for autonomous / generic mining in global config. */
    public static boolean isFamilyEnabledInConfig(OreFamily fam) {
        if (fam == null) return true;
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        List<String> excluded = b.excludedOres;
        List<String> enabledModded = b.enabledModdedOres;
        if (fam.vanilla()) {
            return excluded == null || !excluded.contains(fam.id());
        }
        // Non-vanilla modpack ores: EXCLUDED BY DEFAULT unless explicitly opted in via enabledModdedOres!
        if (enabledModded == null || !enabledModded.contains(fam.id())) {
            return false;
        }
        return excluded == null || !excluded.contains(fam.id());
    }

    /** Full check combining global Ore Filter config (with modpack default-skip) AND per-entity blacklist. */
    public static boolean isOreAllowed(BlockState st, ElaraEntity entity) {
        if (st == null || st.isAir()) return false;
        OreFamily fam = familyOf(st.getBlock());
        if (fam != null && !isFamilyEnabledInConfig(fam)) {
            return false;
        }
        if (entity != null && !entity.getGatherBlacklist().isEmpty()) {
            Item blockItem = st.getBlock().asItem();
            if (blockItem != Items.AIR && entity.isGatherBlacklisted(blockItem)) return false;
            if (fam != null) {
                for (Block member : fam.blocks()) {
                    Item mi = member.asItem();
                    if (mi != Items.AIR && entity.isGatherBlacklisted(mi)) return false;
                }
            }
        }
        return true;
    }

    /** Updates global config exclusion/enablement for one ore family and persists it to {@code config/elara.json}. */
    public static void setFamilyEnabled(OreFamily fam, boolean enabled) {
        if (fam == null) return;
        ElaraConfig cfg = ConfigManager.get();
        List<String> excluded = new ArrayList<>(cfg.behavior.excludedOres != null ? cfg.behavior.excludedOres : List.of());
        List<String> enabledModded = new ArrayList<>(cfg.behavior.enabledModdedOres != null ? cfg.behavior.enabledModdedOres : List.of());
        if (fam.vanilla()) {
            if (enabled) excluded.remove(fam.id());
            else if (!excluded.contains(fam.id())) excluded.add(fam.id());
        } else {
            if (enabled) {
                excluded.remove(fam.id());
                if (!enabledModded.contains(fam.id())) enabledModded.add(fam.id());
            } else {
                enabledModded.remove(fam.id());
            }
        }
        cfg.behavior.excludedOres = excluded;
        cfg.behavior.enabledModdedOres = enabledModded;
        ConfigManager.save(cfg);
    }

    /** Returns mining priority for {@code st} (Ancient Debris=100, Diamond=95, Emerald=85, Iron=55, ...). */
    public static int orePriority(BlockState st) {
        if (st == null || st.isAir()) return 0;
        OreFamily fam = familyOf(st.getBlock());
        return fam != null ? fam.priority() : 0;
    }

    public static boolean isRarePriorityOre(BlockState st) {
        return orePriority(st) >= RARE_PRIORITY_THRESHOLD;
    }

    // ---- Internal Normalization ----

    private static String canonicalFamilyId(Block block) {
        if (block == Blocks.ANCIENT_DEBRIS) return "minecraft:ancient_debris";
        if (block == Blocks.DIAMOND_ORE || block == Blocks.DEEPSLATE_DIAMOND_ORE) return "minecraft:diamond";
        if (block == Blocks.EMERALD_ORE || block == Blocks.DEEPSLATE_EMERALD_ORE) return "minecraft:emerald";
        if (block == Blocks.IRON_ORE || block == Blocks.DEEPSLATE_IRON_ORE) return "minecraft:iron";
        if (block == Blocks.COAL_ORE || block == Blocks.DEEPSLATE_COAL_ORE) return "minecraft:coal";
        if (block == Blocks.REDSTONE_ORE || block == Blocks.DEEPSLATE_REDSTONE_ORE) return "minecraft:redstone";
        if (block == Blocks.LAPIS_ORE || block == Blocks.DEEPSLATE_LAPIS_ORE) return "minecraft:lapis";
        if (block == Blocks.GOLD_ORE || block == Blocks.DEEPSLATE_GOLD_ORE || block == Blocks.NETHER_GOLD_ORE) return "minecraft:gold";
        if (block == Blocks.COPPER_ORE || block == Blocks.DEEPSLATE_COPPER_ORE) return "minecraft:copper";
        if (block == Blocks.NETHER_QUARTZ_ORE) return "minecraft:quartz";

        Identifier id = Registries.BLOCK.getId(block);
        String base = normalizeOreToken(id.getPath().toLowerCase(Locale.ROOT));
        return id.getNamespace() + ":" + base;
    }

    private static String normalizeOreToken(String path) {
        String s = path;
        String[] prefixes = {
            "deepslate_", "nether_", "end_stone_", "endstone_", "end_",
            "blackstone_", "stone_", "granite_", "diorite_", "andesite_", "tuff_", "raw_"
        };
        boolean stripped;
        do {
            stripped = false;
            for (String pre : prefixes) {
                if (s.startsWith(pre) && s.length() > pre.length()) {
                    s = s.substring(pre.length());
                    stripped = true;
                }
            }
        } while (stripped);

        if (s.endsWith("_ores") && s.length() > 5) s = s.substring(0, s.length() - 5);
        else if (s.endsWith("_ore") && s.length() > 4) s = s.substring(0, s.length() - 4);
        else if (s.endsWith("_ingot") && s.length() > 6) s = s.substring(0, s.length() - 6);
        else if (s.endsWith("_nugget") && s.length() > 7) s = s.substring(0, s.length() - 7);
        return s.isBlank() ? path : s;
    }

    private static Block pickIconBlock(List<Block> blocks) {
        for (Block b : blocks) {
            String p = Registries.BLOCK.getId(b).getPath();
            if (!p.startsWith("deepslate_") && !p.startsWith("nether_")) return b;
        }
        return blocks.get(0);
    }

    private static int computePriority(String famId, boolean vanilla) {
        return switch (famId) {
            case "minecraft:ancient_debris" -> 100;
            case "minecraft:diamond"        -> 95;
            case "minecraft:emerald"        -> 85;
            case "minecraft:iron"           -> 55;
            case "minecraft:redstone"       -> 45;
            case "minecraft:lapis"          -> 45;
            case "minecraft:gold"           -> 40;
            case "minecraft:coal"           -> 35;
            case "minecraft:quartz"         -> 30;
            case "minecraft:copper"         -> 25;
            default -> {
                if (!vanilla) {
                    // If a player manually enables a modded rare ore (e.g. titanium/mythril/vibranium/debris/diamond), still score cleanly
                    if (famId.contains("diamond") || famId.contains("debris") || famId.contains("emerald")
                            || famId.contains("netherite") || famId.contains("allthemodium") || famId.contains("vibranium")
                            || famId.contains("unobtainium")) {
                        yield 90;
                    }
                    yield 50;
                }
                yield 40;
            }
        };
    }

    private static String buildDisplayName(String famId, Block icon, boolean vanilla) {
        if (vanilla) {
            return switch (famId) {
                case "minecraft:ancient_debris" -> "远古残骸";
                case "minecraft:diamond"        -> "钻石矿";
                case "minecraft:emerald"        -> "绿宝石矿";
                case "minecraft:iron"           -> "铁矿";
                case "minecraft:redstone"       -> "红石矿";
                case "minecraft:lapis"          -> "青金石矿";
                case "minecraft:gold"           -> "金矿";
                case "minecraft:coal"           -> "煤矿";
                case "minecraft:quartz"         -> "下界石英矿";
                case "minecraft:copper"         -> "铜矿";
                default -> icon.getName().getString();
            };
        }
        String loc = icon.getName().getString();
        return (loc == null || loc.isBlank()) ? famId : loc;
    }
}
