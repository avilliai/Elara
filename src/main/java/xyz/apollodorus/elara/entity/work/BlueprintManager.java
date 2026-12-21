package xyz.apollodorus.elara.entity.work;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Built-in &amp; player-taught JSON structure blueprints ({@code config/elara-blueprints/*.json}).
 * Supports orienting relative coordinates {@code (forward, up, right)} along any horizontal {@link Direction}.
 */
public final class BlueprintManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/blueprint");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /**
     * One build step relative to anchor &amp; facing:
     * {@code df} = forward (+ahead), {@code dy} = vertical (+up), {@code dr} = right (+clockwise),
     * {@code blockId} = registry id or {@code "air"} (to excavate/clear space!).
     */
    public record Step(int df, int dy, int dr, String blockId) {}

    public record Blueprint(String name, String description, List<Step> steps) {}

    private static final Set<Block> NATURAL_TERRAIN = Set.of(
        Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.PODZOL,
        Blocks.STONE, Blocks.DEEPSLATE, Blocks.ANDESITE, Blocks.DIORITE, Blocks.GRANITE,
        Blocks.TUFF, Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL, Blocks.BEDROCK,
        Blocks.WATER, Blocks.LAVA, Blocks.SHORT_GRASS, Blocks.TALL_GRASS, Blocks.SNOW
    );

    private BlueprintManager() {}

    public static Path blueprintsDir() {
        Path d = xyz.apollodorus.elara.platform.ElaraPlatform.configDir().resolve("elara-blueprints");
        try { Files.createDirectories(d); } catch (Exception ignored) {}
        return d;
    }

    public static List<String> listAvailableNames() {
        Set<String> names = new LinkedHashSet<>(List.of(
            "modern_villa(现代豪华双层别墅)", "cozy_cottage(精致斜顶田园木屋)", "japanese_house(和风庭院宅邸)",
            "greenhouse(玻璃阳光温室)", "cabin(小木屋/可调尺寸)", "tower(瞭望哨塔)", "warehouse(工棚仓库)",
            "pen(牧场围栏)", "bridge(向前搭桥)", "platform(平整平台)", "stairs_up(向上阶梯)", "stairs_down(向下矿道)", "wall(防御矮墙)"
        ));
        Path dir = blueprintsDir();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .forEach(p -> {
                        String fn = p.getFileName().toString();
                        names.add(fn.substring(0, fn.length() - 5));
                    });
            } catch (Exception ignored) {}
        }
        return new ArrayList<>(names);
    }

    /** Resolves a built-in template or custom JSON blueprint by name/alias, with optional size and material override! */
    public static Blueprint resolve(String rawName, int sizeParam) {
        return resolve(rawName, sizeParam, null);
    }

    public static Blueprint resolve(String rawName, int sizeParam, String materialParam) {
        String wallMat = resolveMaterialBlockId(materialParam);
        if (rawName == null || rawName.isBlank()) return applyMaterial(builtInCabin(5), wallMat);
        String key = rawName.trim().toLowerCase(Locale.ROOT);

        // 1. Check custom learned blueprint on disk first!
        Path custom = blueprintsDir().resolve(sanitizeFileName(rawName.trim()) + ".json");
        if (Files.isRegularFile(custom)) {
            try {
                Blueprint bp = GSON.fromJson(Files.readString(custom, StandardCharsets.UTF_8), Blueprint.class);
                if (bp != null && bp.steps != null && !bp.steps.isEmpty()) return applyMaterial(bp, wallMat);
            } catch (Exception e) {
                LOGGER.warn("[elara] failed reading blueprint {}: {}", custom, e.toString());
            }
        }

        // 2. High-Tier Architectural Blueprints (Modern Villa, Cozy Cottage, Japanese House, Greenhouse!)
        if (key.contains("villa") || key.contains("modern") || key.contains("mansion")
                || key.contains("别墅") || key.contains("豪宅") || key.contains("现代") || key.contains("洋房")) {
            return applyMaterial(builtInModernVilla(), wallMat);
        }
        if (key.contains("cottage") || key.contains("gable") || key.contains("田园")
                || key.contains("斜顶") || key.contains("精致木屋") || key.contains("双人小屋")) {
            return applyMaterial(builtInCozyCottage(), wallMat);
        }
        if (key.contains("japanese") || key.contains("zen") || key.contains("pagoda")
                || key.contains("和风") || key.contains("日式") || key.contains("庭院") || key.contains("温泉")) {
            return applyMaterial(builtInJapaneseHouse(), wallMat);
        }
        if (key.contains("greenhouse") || key.contains("glasshouse") || key.contains("温室") || key.contains("花房") || key.contains("玻璃房")) {
            return applyMaterial(builtInGreenhouse(), wallMat);
        }

        // 3. Built-in parametric survival blueprints
        if (key.contains("tower") || key.contains("塔") || key.contains("哨塔") || key.contains("瞭望")) {
            return applyMaterial(builtInWatchtower(Math.clamp(sizeParam > 0 ? sizeParam : 8, 5, 15)), wallMat);
        }
        if (key.contains("pen") || key.contains("fence") || key.contains("牧场") || key.contains("围栏")
                || key.contains("羊圈") || key.contains("牛圈") || key.contains("畜栏")) {
            return builtInAnimalPen(Math.clamp(sizeParam > 0 ? sizeParam : 7, 5, 15));
        }
        if (key.contains("warehouse") || key.contains("shed") || key.contains("pavilion")
                || key.contains("仓库") || key.contains("工棚") || key.contains("凉亭") || key.contains("亭")) {
            return applyMaterial(builtInPavilion(Math.clamp(sizeParam > 0 ? sizeParam : 7, 5, 11)), wallMat);
        }
        if (key.contains("cabin") || key.contains("house") || key.contains("hut") || key.contains("shelter")
                || key.contains("木屋") || key.contains("小屋") || key.contains("房子") || key.contains("庇护所") || key.contains("火柴盒")) {
            return applyMaterial(builtInCabin(Math.clamp(sizeParam > 0 ? sizeParam : 5, 5, 11)), wallMat);
        }
        if (key.contains("bridge") || key.contains("桥")) {
            return applyMaterial(builtInBridge(Math.clamp(sizeParam > 0 ? sizeParam : 10, 4, 24)), wallMat);
        }
        if (key.contains("platform") || key.contains("平") || key.contains("地基")) {
            return applyMaterial(builtInPlatform(Math.clamp(sizeParam > 0 ? sizeParam : 7, 3, 13)), wallMat);
        }
        if (key.contains("stairs_down") || key.contains("down") || key.contains("矿道") || key.contains("下挖") || key.contains("向下")) {
            return builtInStairsDown(Math.clamp(sizeParam > 0 ? sizeParam : 8, 3, 16));
        }
        if (key.contains("stair") || key.contains("梯")) {
            return applyMaterial(builtInStairsUp(Math.clamp(sizeParam > 0 ? sizeParam : 8, 3, 16)), wallMat);
        }
        if (key.contains("wall") || key.contains("墙") || key.contains("掩体")) {
            return applyMaterial(builtInWall(Math.clamp(sizeParam > 0 ? sizeParam : 7, 3, 15)), wallMat);
        }
        return null;
    }

    private static String resolveMaterialBlockId(String materialParam) {
        if (materialParam == null || materialParam.isBlank()) return null;
        Block b = WorkUtil.resolveBlock(materialParam.trim());
        if (b != null && b != Blocks.AIR) {
            return Registries.BLOCK.getId(b).toString();
        }
        return null;
    }

    private static Blueprint applyMaterial(Blueprint bp, String matBlockId) {
        if (bp == null || matBlockId == null) return bp;
        List<Step> out = new ArrayList<>(bp.steps().size());
        for (Step st : bp.steps()) {
            if ("minecraft:oak_planks".equals(st.blockId()) || "minecraft:cobblestone".equals(st.blockId())
                    || "minecraft:white_concrete".equals(st.blockId())) {
                out.add(new Step(st.df(), st.dy(), st.dr(), matBlockId));
            } else {
                out.add(st);
            }
        }
        return new Blueprint(bp.name(), bp.description() + " (" + matBlockId + ")", out);
    }

    /** Scans player-built blocks around {@code origin} and saves them as a reusable JSON blueprint! */
    public static Blueprint learnFromWorld(ServerWorld world, BlockPos origin, Direction facing, int radius, String name) throws Exception {
        int r = Math.clamp(radius, 2, 10);
        List<Step> steps = new ArrayList<>();
        Direction right = facing.rotateYClockwise();

        for (int dy = 0; dy <= r + 4; dy++) {
            for (int df = -r; df <= r; df++) {
                for (int dr = -r; dr <= r; dr++) {
                    BlockPos p = toWorld(origin, facing, right, df, dy, dr);
                    BlockState st = world.getBlockState(p);
                    if (st.isAir() || NATURAL_TERRAIN.contains(st.getBlock())) continue;
                    Identifier id = Registries.BLOCK.getId(st.getBlock());
                    steps.add(new Step(df, dy, dr, id.toString()));
                }
            }
        }
        steps.sort(Comparator.comparingInt(Step::dy).thenComparingInt(Step::df).thenComparingInt(Step::dr));
        if (steps.isEmpty()) {
            throw new IllegalStateException("周围 " + r + " 格内没有检测到非自然建筑方块");
        }
        String cleanName = sanitizeFileName(name);
        Blueprint bp = new Blueprint(cleanName, "玩家教学建筑 (" + steps.size() + " 块)", steps);
        Path out = blueprintsDir().resolve(cleanName + ".json");
        Files.writeString(out, GSON.toJson(bp), StandardCharsets.UTF_8);
        LOGGER.info("[elara] learned structure '{}' ({} blocks) -> {}", cleanName, steps.size(), out);
        return bp;
    }

    public static BlockPos toWorld(BlockPos anchor, Direction forward, Direction right, int df, int dy, int dr) {
        return anchor.add(
            forward.getOffsetX() * df + right.getOffsetX() * dr,
            dy,
            forward.getOffsetZ() * df + right.getOffsetZ() * dr
        );
    }

    private static String sanitizeFileName(String s) {
        String clean = s.replaceAll("[^a-zA-Z0-9_\\-\\u4e00-\\u9fa5]", "_");
        return clean.isBlank() ? "custom_build" : clean;
    }

    // --- Built-in Survival Blueprints ---

    private static Blueprint builtInCabin(int size) {
        int oddSize = (size % 2 == 0) ? size + 1 : size;
        int half = oddSize / 2;
        int dfStart = 2;
        int dfEnd = dfStart + oddSize - 1;
        int midDf = (dfStart + dfEnd) / 2;
        List<Step> s = new ArrayList<>();

        for (int df = dfStart; df <= dfEnd; df++) {
            for (int dr = -half; dr <= half; dr++) {
                s.add(new Step(df, -1, dr, "minecraft:cobblestone"));
                if (df > dfStart && df < dfEnd && dr > -half && dr < half) {
                    s.add(new Step(df, 0, dr, "air"));
                    s.add(new Step(df, 1, dr, "air"));
                    s.add(new Step(df, 2, dr, "air"));
                }
            }
        }
        for (int dy = 0; dy <= 2; dy++) {
            for (int df = dfStart; df <= dfEnd; df++) {
                for (int dr = -half; dr <= half; dr++) {
                    boolean edge = (df == dfStart || df == dfEnd || dr == -half || dr == half);
                    if (!edge) continue;
                    if (df == dfStart && dr == 0 && dy <= 1) {
                        s.add(new Step(df, dy, dr, "air"));
                        continue;
                    }
                    if (dy == 1 && df == midDf && Math.abs(dr) == half) {
                        s.add(new Step(df, dy, dr, "air"));
                        continue;
                    }
                    boolean corner = (df == dfStart || df == dfEnd) && Math.abs(dr) == half;
                    s.add(new Step(df, dy, dr, corner ? "minecraft:oak_log" : "minecraft:oak_planks"));
                }
            }
        }
        for (int df = dfStart; df <= dfEnd; df++) {
            for (int dr = -half; dr <= half; dr++) {
                s.add(new Step(df, 3, dr, "minecraft:oak_planks"));
            }
        }
        s.add(new Step(dfEnd - 1, 0, 0, "minecraft:torch"));
        return new Blueprint("cabin", oddSize + "x" + oddSize + " 实用生存小木屋", s);
    }

    private static Blueprint builtInWatchtower(int height) {
        List<Step> s = new ArrayList<>();
        for (int df = 2; df <= 6; df++) {
            for (int dr = -2; dr <= 2; dr++) {
                s.add(new Step(df, -1, dr, "minecraft:cobblestone"));
            }
        }
        for (int dy = 0; dy < height; dy++) {
            for (int df = 2; df <= 6; df++) {
                for (int dr = -2; dr <= 2; dr++) {
                    boolean edge = (df == 2 || df == 6 || Math.abs(dr) == 2);
                    if (!edge) {
                        s.add(new Step(df, dy, dr, "air"));
                        continue;
                    }
                    if (df == 2 && dr == 0 && dy <= 1) {
                        s.add(new Step(df, dy, dr, "air"));
                        continue;
                    }
                    if (dy % 3 == 2 && ((df == 4 && Math.abs(dr) == 2) || (dr == 0 && df == 6))) {
                        s.add(new Step(df, dy, dr, "air"));
                        continue;
                    }
                    boolean corner = (df == 2 || df == 6) && Math.abs(dr) == 2;
                    s.add(new Step(df, dy, dr, corner ? "minecraft:oak_log" : "minecraft:cobblestone"));
                }
            }
            // Internal spiral stepping blocks up the inside perimeter
            int stepSide = dy % 4;
            switch (stepSide) {
                case 0 -> s.add(new Step(3, dy, -1, "minecraft:oak_planks"));
                case 1 -> s.add(new Step(5, dy, -1, "minecraft:oak_planks"));
                case 2 -> s.add(new Step(5, dy,  1, "minecraft:oak_planks"));
                default -> s.add(new Step(3, dy,  1, "minecraft:oak_planks"));
            }
        }
        // Observation deck + battlements
        for (int df = 2; df <= 6; df++) {
            for (int dr = -2; dr <= 2; dr++) {
                if (df == 3 && dr == 1) continue; // stairwell exit opening
                s.add(new Step(df, height, dr, "minecraft:oak_planks"));
                boolean edge = (df == 2 || df == 6 || Math.abs(dr) == 2);
                if (edge && ((df + dr) & 1) == 0) {
                    s.add(new Step(df, height + 1, dr, "minecraft:cobblestone"));
                }
            }
        }
        s.add(new Step(4, height + 1, 0, "minecraft:torch"));
        return new Blueprint("tower", "5x5x" + height + " 瞭望哨塔", s);
    }

    private static Blueprint builtInPavilion(int size) {
        int odd = (size % 2 == 0) ? size + 1 : size;
        int half = odd / 2;
        int dfStart = 2, dfEnd = dfStart + odd - 1;
        List<Step> s = new ArrayList<>();
        for (int df = dfStart; df <= dfEnd; df++) {
            for (int dr = -half; dr <= half; dr++) {
                s.add(new Step(df, -1, dr, "minecraft:cobblestone"));
                boolean corner = (df == dfStart || df == dfEnd) && Math.abs(dr) == half;
                for (int dy = 0; dy <= 2; dy++) {
                    s.add(new Step(df, dy, dr, corner ? "minecraft:oak_log" : "air"));
                }
                s.add(new Step(df, 3, dr, "minecraft:oak_planks"));
            }
        }
        s.add(new Step((dfStart + dfEnd) / 2, 0, 0, "minecraft:torch"));
        return new Blueprint("warehouse", odd + "x" + odd + " 敞开式工棚/凉亭", s);
    }

    private static Blueprint builtInAnimalPen(int size) {
        int odd = (size % 2 == 0) ? size + 1 : size;
        int half = odd / 2;
        int dfStart = 2, dfEnd = dfStart + odd - 1;
        List<Step> s = new ArrayList<>();
        for (int df = dfStart; df <= dfEnd; df++) {
            for (int dr = -half; dr <= half; dr++) {
                boolean edge = (df == dfStart || df == dfEnd || Math.abs(dr) == half);
                if (!edge) {
                    s.add(new Step(df, 0, dr, "air"));
                    continue;
                }
                if (df == dfStart && dr == 0) {
                    s.add(new Step(df, 0, dr, "minecraft:oak_fence_gate"));
                } else {
                    s.add(new Step(df, 0, dr, "minecraft:oak_fence"));
                }
                if ((df == dfStart || df == dfEnd) && Math.abs(dr) == half) {
                    s.add(new Step(df, 1, dr, "minecraft:torch"));
                }
            }
        }
        return new Blueprint("pen", odd + "x" + odd + " 牧场木围栏", s);
    }

    private static Blueprint builtInBridge(int length) {
        List<Step> s = new ArrayList<>();
        for (int df = 1; df <= length; df++) {
            for (int dr = 0; dr <= 1; dr++) {
                s.add(new Step(df, -1, dr, "minecraft:oak_planks"));
                s.add(new Step(df, 0, dr, "air"));
                s.add(new Step(df, 1, dr, "air"));
            }
            if (df % 5 == 0) {
                s.add(new Step(df, 0, -1, "minecraft:cobblestone"));
                s.add(new Step(df, 1, -1, "minecraft:torch"));
            }
        }
        return new Blueprint("bridge", length + " 格双宽前向桥梁", s);
    }

    private static Blueprint builtInPlatform(int size) {
        int half = size / 2;
        List<Step> s = new ArrayList<>();
        for (int df = 1; df <= size; df++) {
            for (int dr = -half; dr <= half; dr++) {
                s.add(new Step(df, -1, dr, "minecraft:cobblestone"));
                s.add(new Step(df, 0, dr, "air"));
                s.add(new Step(df, 1, dr, "air"));
            }
        }
        return new Blueprint("platform", size + "x" + size + " 平整地基平台", s);
    }

    private static Blueprint builtInStairsUp(int stepsCount) {
        List<Step> s = new ArrayList<>();
        for (int i = 1; i <= stepsCount; i++) {
            s.add(new Step(i, i - 1, 0, "minecraft:cobblestone"));
            s.add(new Step(i, i, 0, "air"));
            s.add(new Step(i, i + 1, 0, "air"));
            s.add(new Step(i, i + 2, 0, "air"));
        }
        return new Blueprint("stairs_up", stepsCount + " 阶向上阶梯", s);
    }

    private static Blueprint builtInStairsDown(int stepsCount) {
        List<Step> s = new ArrayList<>();
        for (int i = 1; i <= stepsCount; i++) {
            int y = -i;
            s.add(new Step(i, y + 3, 0, "air"));
            s.add(new Step(i, y + 2, 0, "air"));
            s.add(new Step(i, y + 1, 0, "air"));
            s.add(new Step(i, y, 0, "minecraft:cobblestone"));
            if (i % 5 == 0) s.add(new Step(i, y + 2, 1, "minecraft:torch"));
        }
        return new Blueprint("stairs_down", stepsCount + " 阶安全下矿阶梯", s);
    }

    private static Blueprint builtInWall(int width) {
        int half = width / 2;
        List<Step> s = new ArrayList<>();
        for (int dy = 0; dy < 3; dy++) {
            for (int dr = -half; dr <= half; dr++) {
                s.add(new Step(2, dy, dr, "minecraft:cobblestone"));
            }
        }
        return new Blueprint("wall", width + "x3 防御矮墙", s);
    }

    // ==================== HIGH-TIER ARCHITECTURAL BLUEPRINTS ====================

    /**
     * 现代豪华双层别墅 (15x13 Modern Two-Story Villa):
     * <ul>
     *   <li>Sleek White Concrete / Smooth Quartz cantilevered architecture framed with Dark Slate trim &amp; warm Spruce decking!</li>
     *   <li>Ground Floor: Recessed turquoise courtyard swimming pool, poolside wooden deck, panoramic floor-to-ceiling
     *       glass walls, grand front entrance double doors, interior staircase to 2F, crafting/furnace/chest nook, &amp; ornamental leaf hedges!</li>
     *   <li>Second Floor: Overhanging cantilevered sky balcony with glass railings overlooking the pool, master panoramic suite,
     *       floating modern flat-slab eaves, &amp; warm recessed ceiling lanterns!</li>
     * </ul>
     */
    private static Blueprint builtInModernVilla() {
        List<Step> s = new ArrayList<>();
        // Footprint: df = 2..14 (13 deep), dr = -7..7 (15 wide), height dy = -1..9
        final int f0 = 2, f1 = 14, r0 = -7, r1 = 7;

        // 0. Clear interior & courtyard volume cleanly (dy = 0..9)
        for (int dy = 0; dy <= 9; dy++) {
            for (int df = f0; df <= f1; df++) {
                for (int dr = r0; dr <= r1; dr++) {
                    s.add(new Step(df, dy, dr, "air"));
                }
            }
        }

        // 1. Foundation, Courtyard Wood Deck & Recessed Turquoise Infinity Pool (dy = -1)
        // Pool occupies front-right courtyard: df = 3..7, dr = 2..6
        for (int df = f0; df <= f1; df++) {
            for (int dr = r0; dr <= r1; dr++) {
                boolean inPool = (df >= 3 && df <= 7 && dr >= 2 && dr <= 6);
                boolean poolBorder = (df >= 2 && df <= 8 && dr >= 1 && dr <= 7) && !inPool;
                boolean insideMain1F = (df >= 8 && df <= 13 && dr >= -6 && dr <= 6)
                    || (df >= 3 && df <= 8 && dr >= -6 && dr <= 0);
                if (inPool) {
                    s.add(new Step(df, -2, dr, "minecraft:smooth_quartz"));
                    s.add(new Step(df, -1, dr, "minecraft:water"));
                } else if (poolBorder) {
                    s.add(new Step(df, -1, dr, "minecraft:spruce_planks"));
                } else if (insideMain1F) {
                    s.add(new Step(df, -1, dr, "minecraft:spruce_planks"));
                } else {
                    s.add(new Step(df, -1, dr, "minecraft:gray_concrete"));
                }
            }
        }
        // Pool underwater corner glow + ornamental courtyard hedges
        s.add(new Step(3, -2, 2, "minecraft:sea_lantern"));
        s.add(new Step(7, -2, 6, "minecraft:sea_lantern"));
        for (int df = 2; df <= 8; df++) {
            s.add(new Step(df, 0, 7, "minecraft:oak_leaves[persistent=true]"));
        }
        s.add(new Step(2, 0, 2, "minecraft:oak_leaves[persistent=true]"));
        s.add(new Step(2, 0, 6, "minecraft:oak_leaves[persistent=true]"));

        // 2. Ground Floor L-Shaped Living Room & Glass Entryway (dy = 0..3)
        // Main rear wing: df = 8..13, dr = -6..6; Front-left lounge wing: df = 3..8, dr = -6..0
        for (int dy = 0; dy <= 3; dy++) {
            // Rear wall (df = 13, dr = -6..6)
            for (int dr = -6; dr <= 6; dr++) {
                boolean col = (dr == -6 || dr == 0 || dr == 6);
                boolean win = !col && (dy == 1 || dy == 2) && Math.abs(dr) >= 2 && Math.abs(dr) <= 4;
                s.add(new Step(13, dy, dr, col ? "minecraft:gray_concrete" : (win ? "minecraft:light_blue_stained_glass" : "minecraft:white_concrete")));
            }
            // Left outer wall (dr = -6, df = 3..13)
            for (int df = 3; df <= 12; df++) {
                boolean col = (df == 3 || df == 8);
                boolean win = !col && (dy == 1 || dy == 2) && ((df >= 4 && df <= 7) || (df >= 9 && df <= 12));
                s.add(new Step(df, dy, -6, col ? "minecraft:gray_concrete" : (win ? "minecraft:light_blue_stained_glass" : "minecraft:white_concrete")));
            }
            // Right wall of rear wing (dr = 6, df = 8..12)
            for (int df = 8; df <= 12; df++) {
                boolean col = (df == 8);
                boolean win = !col && (dy == 1 || dy == 2) && df >= 9 && df <= 11;
                s.add(new Step(df, dy, 6, col ? "minecraft:gray_concrete" : (win ? "minecraft:light_blue_stained_glass" : "minecraft:white_concrete")));
            }
            // Front wall of left lounge wing (df = 3, dr = -5..0) with grand double wooden door at dr = -3..-2!
            for (int dr = -5; dr <= 0; dr++) {
                boolean col = (dr == 0);
                if ((dr == -3 || dr == -2) && dy <= 1) {
                    if (dy == 0) s.add(new Step(3, 0, dr, "minecraft:oak_door[facing=front]"));
                    continue;
                }
                boolean win = !col && (dy == 1 || dy == 2) && (dr == -5 || dr == -4 || dr == -1);
                s.add(new Step(3, dy, dr, col ? "minecraft:gray_concrete" : (win ? "minecraft:light_blue_stained_glass" : "minecraft:white_concrete")));
            }
            // Courtyard panoramic glass wall facing the swimming pool (dr = 0, df = 4..8) & (df = 8, dr = 1..5)!
            for (int df = 4; df <= 8; df++) {
                boolean win = (dy <= 2) && df >= 4 && df <= 7;
                s.add(new Step(df, dy, 0, win ? "minecraft:light_blue_stained_glass" : "minecraft:white_concrete"));
            }
            for (int dr = 1; dr <= 5; dr++) {
                boolean doorToPool = (dr == 3 && dy <= 1);
                if (doorToPool) {
                    if (dy == 0) s.add(new Step(8, 0, 3, "minecraft:oak_door[facing=front]"));
                    continue;
                }
                boolean win = (dy <= 2);
                s.add(new Step(8, dy, dr, win ? "minecraft:light_blue_stained_glass" : "minecraft:white_concrete"));
            }
        }

        // 3. Modern 2nd-Floor Slab Ceiling & Cantilevered Terrace Overhang (dy = 4)
        for (int df = 2; df <= 14; df++) {
            for (int dr = -7; dr <= 7; dr++) {
                // Sleek floating white overhang covering the rear + left wing + cantilevered terrace out over the pool!
                boolean roofSlab = (df >= 7 && df <= 14 && dr >= -7 && dr <= 7)
                    || (df >= 2 && df <= 7 && dr >= -7 && dr <= 2);
                if (!roofSlab) continue;
                // Leave clean stairwell cutout at df = 9..12, dr = -5
                if (df >= 9 && df <= 12 && dr == -5) continue;
                boolean trimEdge = (df == 2 || df == 14 || dr == -7 || dr == 7 || (df == 7 && dr > 2) || (dr == 2 && df < 7));
                s.add(new Step(df, 4, dr, trimEdge ? "minecraft:gray_concrete" : "minecraft:white_concrete"));
            }
        }

        // Interior 1F -> 2F Staircase along left-rear wall (dr = -5, df = 9..12 ascending smoothly!)
        for (int stepIdx = 0; stepIdx < 4; stepIdx++) {
            s.add(new Step(9 + stepIdx, stepIdx, -5, "minecraft:spruce_stairs[facing=front]"));
        }
        // Cozy 1F Living Room utility nook + lighting
        s.add(new Step(12, 0, 5, "minecraft:crafting_table"));
        s.add(new Step(12, 0, 4, "minecraft:furnace"));
        s.add(new Step(12, 0, 3, "minecraft:chest"));
        s.add(new Step(5, 3, -3, "minecraft:lantern[hanging=true]"));
        s.add(new Step(10, 3, 2, "minecraft:lantern[hanging=true]"));
        s.add(new Step(10, 3, -2, "minecraft:lantern[hanging=true]"));
        s.add(new Step(2, 0, -4, "minecraft:lantern"));
        s.add(new Step(2, 0, -1, "minecraft:lantern"));

        // 4. Second Floor Master Bedroom Suite (df = 8..13, dr = -6..3) + Cantilevered Sky Terrace overlooking Pool!
        for (int dy = 5; dy <= 8; dy++) {
            for (int df = 8; df <= 13; df++) {
                for (int dr = -6; dr <= 3; dr++) {
                    boolean edge = (df == 8 || df == 13 || dr == -6 || dr == 3);
                    if (!edge) continue;
                    // Wide terrace doorway onto pool-view balcony (dr = 3, df = 10..11, dy = 5..6)
                    if (dr == 3 && (df == 10 || df == 11) && dy <= 6) {
                        if (dy == 5) s.add(new Step(df, 5, 3, "minecraft:oak_door[facing=right]"));
                        continue;
                    }
                    // Front balcony doorway (df = 8, dr = -2, dy = 5..6)
                    if (df == 8 && dr == -2 && dy <= 6) {
                        if (dy == 5) s.add(new Step(8, 5, -2, "minecraft:oak_door[facing=front]"));
                        continue;
                    }
                    boolean pillar = (df == 8 || df == 13) && (dr == -6 || dr == 3);
                    boolean panoGlass = !pillar && (dy == 6 || dy == 7);
                    s.add(new Step(df, dy, dr, pillar ? "minecraft:gray_concrete"
                        : (panoGlass ? "minecraft:light_blue_stained_glass" : "minecraft:white_concrete")));
                }
            }
        }

        // Sleek Glass Railings wrapping the 2nd-floor Cantilevered Sky Balcony (dy = 5)!
        for (int df = 3; df <= 7; df++) {
            s.add(new Step(df, 5, -6, "minecraft:light_blue_stained_glass_pane"));
            s.add(new Step(df, 5, 1, "minecraft:light_blue_stained_glass_pane"));
        }
        for (int dr = -6; dr <= 1; dr++) {
            s.add(new Step(3, 5, dr, "minecraft:light_blue_stained_glass_pane"));
        }
        for (int dr = 4; dr <= 6; dr++) {
            s.add(new Step(8, 5, dr, "minecraft:light_blue_stained_glass_pane"));
            s.add(new Step(13, 5, dr, "minecraft:light_blue_stained_glass_pane"));
        }
        for (int df = 8; df <= 13; df++) {
            s.add(new Step(df, 5, 6, "minecraft:light_blue_stained_glass_pane"));
        }

        // 5. Floating Modern 2nd-Floor Overhanging Flat Roof + Accent Slabs + Recessed Glow (dy = 9)
        for (int df = 7; df <= 14; df++) {
            for (int dr = -7; dr <= 4; dr++) {
                boolean outerRim = (df == 7 || df == 14 || dr == -7 || dr == 4);
                s.add(new Step(df, 9, dr, outerRim ? "minecraft:smooth_quartz_slab[type=top]" : "minecraft:white_concrete"));
            }
        }
        // 2nd floor mood lighting & terrace corner lanterns (placed cleanly inside balcony floor beside railings!)
        s.add(new Step(10, 8, -2, "minecraft:lantern[hanging=true]"));
        s.add(new Step(10, 8, 1, "minecraft:lantern[hanging=true]"));
        s.add(new Step(4, 5, -5, "minecraft:lantern"));
        s.add(new Step(4, 5, 0, "minecraft:lantern"));
        s.add(new Step(12, 5, 5, "minecraft:lantern"));

        return new Blueprint("modern_villa", "15x13 现代豪华双层别墅（带泳池与悬挑露台）", s);
    }

    /**
     * 精致斜顶田园木屋 (9x9 Cozy Pitched-Roof Cottage with Porch, Stone Chimney &amp; Panoramic Windows!).
     */
    private static Blueprint builtInCozyCottage() {
        List<Step> s = new ArrayList<>();
        // Main house: df = 4..10, dr = -4..4; Front Porch: df = 2..3, dr = -3..3
        for (int dy = 0; dy <= 8; dy++) {
            for (int df = 2; df <= 11; df++) {
                for (int dr = -5; dr <= 5; dr++) {
                    s.add(new Step(df, dy, dr, "air"));
                }
            }
        }
        // Stone-brick perimeter foundation & warm spruce floor
        for (int df = 2; df <= 10; df++) {
            for (int dr = -4; dr <= 4; dr++) {
                boolean edge = (df == 2 || df == 4 || df == 10 || Math.abs(dr) == 4);
                s.add(new Step(df, -1, dr, edge ? "minecraft:stone_bricks" : "minecraft:spruce_planks"));
            }
        }
        // Porch fence posts & lanterns
        s.add(new Step(2, 0, -4, "minecraft:oak_log"));
        s.add(new Step(2, 1, -4, "minecraft:oak_fence"));
        s.add(new Step(2, 2, -4, "minecraft:oak_fence"));
        s.add(new Step(2, 0, 4, "minecraft:oak_log"));
        s.add(new Step(2, 1, 4, "minecraft:oak_fence"));
        s.add(new Step(2, 2, 4, "minecraft:oak_fence"));
        s.add(new Step(2, 3, -4, "minecraft:spruce_slab[type=bottom]"));
        s.add(new Step(2, 3, 4, "minecraft:spruce_slab[type=bottom]"));
        for (int dr = -4; dr <= 4; dr++) {
            s.add(new Step(3, 3, dr, "minecraft:spruce_slab[type=top]"));
            if (Math.abs(dr) >= 2 && Math.abs(dr) <= 3) {
                s.add(new Step(2, 0, dr, "minecraft:oak_fence"));
            }
        }
        s.add(new Step(3, 2, -2, "minecraft:lantern[hanging=true]"));
        s.add(new Step(3, 2, 2, "minecraft:lantern[hanging=true]"));

        // Main Cottage Walls (df = 4..10, dr = -4..4, dy = 0..3)
        for (int dy = 0; dy <= 3; dy++) {
            for (int df = 4; df <= 10; df++) {
                for (int dr = -4; dr <= 4; dr++) {
                    boolean edge = (df == 4 || df == 10 || Math.abs(dr) == 4);
                    if (!edge) continue;
                    if (df == 4 && dr == 0 && dy <= 1) {
                        if (dy == 0) s.add(new Step(4, 0, 0, "minecraft:oak_door[facing=front]"));
                        continue;
                    }
                    boolean corner = (df == 4 || df == 10) && Math.abs(dr) == 4;
                    boolean win = !corner && (dy == 1 || dy == 2) && (
                        ((df == 4 || df == 10) && (Math.abs(dr) == 2))
                        || (Math.abs(dr) == 4 && (df == 6 || df == 7 || df == 8))
                    );
                    if (corner) {
                        s.add(new Step(df, dy, dr, "minecraft:oak_log"));
                    } else if (dy == 0) {
                        s.add(new Step(df, dy, dr, "minecraft:stone_bricks"));
                    } else if (win) {
                        s.add(new Step(df, dy, dr, "minecraft:glass_pane"));
                    } else {
                        s.add(new Step(df, dy, dr, "minecraft:oak_planks"));
                    }
                }
            }
        }

        // Authentic Pitched Gable Roof with Overhanging Eaves (dr = -5..5, df = 3..11)!
        for (int step = 0; step <= 4; step++) {
            int y = 3 + step;
            int rLeft = -5 + step;
            int rRight = 5 - step;
            for (int df = 3; df <= 11; df++) {
                if (rLeft == rRight) {
                    s.add(new Step(df, y, 0, "minecraft:spruce_slab[type=bottom]"));
                } else {
                    s.add(new Step(df, y, rLeft, "minecraft:spruce_stairs[facing=right]"));
                    s.add(new Step(df, y, rRight, "minecraft:spruce_stairs[facing=left]"));
                }
                // Fill gable end triangles cleanly at df = 4 & df = 10
                if ((df == 4 || df == 10) && step >= 1 && rLeft + 1 <= rRight - 1) {
                    for (int dr = rLeft + 1; dr <= rRight - 1; dr++) {
                        boolean atticWin = (step == 2 && dr == 0);
                        s.add(new Step(df, y, dr, atticWin ? "minecraft:glass_pane" : "minecraft:oak_planks"));
                    }
                }
            }
        }

        // Cozy Stone-Brick Chimney rising cleanly past the roofline + Interior crafting/furnace/chest/lanterns!
        for (int dy = 0; dy <= 8; dy++) {
            s.add(new Step(9, dy, 3, "minecraft:stone_bricks"));
        }
        s.add(new Step(9, 0, -3, "minecraft:crafting_table"));
        s.add(new Step(9, 0, -2, "minecraft:furnace"));
        s.add(new Step(9, 0, 2, "minecraft:chest"));
        s.add(new Step(7, 6, 0, "minecraft:lantern[hanging=true]"));
        s.add(new Step(5, 0, -3, "minecraft:lantern"));
        s.add(new Step(5, 0, 3, "minecraft:lantern"));
        s.add(new Step(3, 0, -3, "minecraft:oak_leaves[persistent=true]"));
        s.add(new Step(3, 0, 3, "minecraft:oak_leaves[persistent=true]"));
        return new Blueprint("cozy_cottage", "9x9 精致斜顶田园木屋（带门廊与烟囱）", s);
    }

    /**
     * 和风庭院宅邸 (11x11 Japanese Engawa Residence with Sweeping Dark Eaves, Veranda &amp; Lantern Courtyard!).
     */
    private static Blueprint builtInJapaneseHouse() {
        List<Step> s = new ArrayList<>();
        for (int dy = 0; dy <= 8; dy++) {
            for (int df = 2; df <= 12; df++) {
                for (int dr = -5; dr <= 5; dr++) {
                    s.add(new Step(df, dy, dr, "air"));
                }
            }
        }
        // Elevated wooden engawa veranda (df = 2..12, dr = -5..5)
        for (int df = 2; df <= 12; df++) {
            for (int dr = -5; dr <= 5; dr++) {
                boolean outer = (df == 2 || df == 12 || Math.abs(dr) == 5);
                s.add(new Step(df, -1, dr, outer ? "minecraft:stone_bricks" : "minecraft:spruce_planks"));
            }
        }
        // Veranda corner pillars
        for (int df : new int[]{2, 12}) {
            for (int dr : new int[]{-5, 5}) {
                for (int dy = 0; dy <= 3; dy++) s.add(new Step(df, dy, dr, "minecraft:dark_oak_log"));
            }
        }
        // Shoji-style White Plaster Walls with Dark Timber Beams (df = 4..10, dr = -3..3, dy = 0..3)
        for (int dy = 0; dy <= 3; dy++) {
            for (int df = 4; df <= 10; df++) {
                for (int dr = -3; dr <= 3; dr++) {
                    boolean edge = (df == 4 || df == 10 || Math.abs(dr) == 3);
                    if (!edge) continue;
                    if (df == 4 && dr == 0 && dy <= 1) {
                        if (dy == 0) s.add(new Step(4, 0, 0, "minecraft:oak_door[facing=front]"));
                        continue;
                    }
                    boolean post = ((df == 4 || df == 10) && (Math.abs(dr) == 3 || Math.abs(dr) == 1))
                        || (Math.abs(dr) == 3 && (df == 7));
                    boolean win = !post && (dy == 1 || dy == 2);
                    s.add(new Step(df, dy, dr, post ? "minecraft:dark_oak_planks"
                        : (win ? "minecraft:glass_pane" : "minecraft:white_concrete")));
                }
            }
        }
        // Tiered Sweeping Pagoda-Style Roof (dy = 4..7) with Upturned Corner Slabs!
        for (int layer = 0; layer <= 3; layer++) {
            int y = 4 + layer;
            int minF = 2 + layer;
            int maxF = 12 - layer;
            int maxR = 5 - layer;
            for (int df = minF; df <= maxF; df++) {
                for (int dr = -maxR; dr <= maxR; dr++) {
                    boolean edge = (df == minF || df == maxF || Math.abs(dr) == maxR);
                    if (!edge && layer < 3) continue;
                    if (layer == 3) {
                        s.add(new Step(df, y, dr, "minecraft:spruce_slab[type=bottom]"));
                    } else if (df == minF) {
                        s.add(new Step(df, y, dr, "minecraft:spruce_stairs[facing=front]"));
                    } else if (df == maxF) {
                        s.add(new Step(df, y, dr, "minecraft:spruce_stairs[facing=back]"));
                    } else if (dr == -maxR) {
                        s.add(new Step(df, y, dr, "minecraft:spruce_stairs[facing=right]"));
                    } else {
                        s.add(new Step(df, y, dr, "minecraft:spruce_stairs[facing=left]"));
                    }
                }
            }
        }
        // Upturned roof corner accents + eaves hanging lanterns + interior lanterns & craft corner
        s.add(new Step(2, 4, -5, "minecraft:spruce_slab[type=top]"));
        s.add(new Step(2, 4, 5, "minecraft:spruce_slab[type=top]"));
        s.add(new Step(12, 4, -5, "minecraft:spruce_slab[type=top]"));
        s.add(new Step(12, 4, 5, "minecraft:spruce_slab[type=top]"));
        for (int df : new int[]{2, 12}) {
            s.add(new Step(df, 3, -4, "minecraft:lantern[hanging=true]"));
            s.add(new Step(df, 3, 4, "minecraft:lantern[hanging=true]"));
        }
        s.add(new Step(7, 6, 0, "minecraft:lantern[hanging=true]"));
        s.add(new Step(6, 0, -2, "minecraft:lantern"));
        s.add(new Step(6, 0, 2, "minecraft:lantern"));
        s.add(new Step(9, 0, -2, "minecraft:crafting_table"));
        s.add(new Step(9, 0, 2, "minecraft:chest"));
        return new Blueprint("japanese_house", "11x11 和风庭院宅邸（带缘侧回廊与飞檐）", s);
    }

    /**
     * 玻璃阳光温室花房 (9x9 Glass Dome Greenhouse with Central Water Canal &amp; Planting Beds!).
     */
    private static Blueprint builtInGreenhouse() {
        List<Step> s = new ArrayList<>();
        for (int dy = 0; dy <= 6; dy++) {
            for (int df = 2; df <= 10; df++) {
                for (int dr = -4; dr <= 4; dr++) {
                    s.add(new Step(df, dy, dr, "air"));
                }
            }
        }
        // Stone border + central irrigation water channel + side soil beds!
        for (int df = 2; df <= 10; df++) {
            for (int dr = -4; dr <= 4; dr++) {
                boolean edge = (df == 2 || df == 10 || Math.abs(dr) == 4);
                if (edge) {
                    s.add(new Step(df, -1, dr, "minecraft:stone_bricks"));
                } else if (dr == 0 && df >= 3 && df <= 9) {
                    s.add(new Step(df, -1, dr, "minecraft:water"));
                } else {
                    s.add(new Step(df, -1, dr, "minecraft:dirt"));
                }
            }
        }
        // Framed timber & panoramic glass walls (dy = 0..3)
        for (int dy = 0; dy <= 3; dy++) {
            for (int df = 2; df <= 10; df++) {
                for (int dr = -4; dr <= 4; dr++) {
                    boolean edge = (df == 2 || df == 10 || Math.abs(dr) == 4);
                    if (!edge) continue;
                    if (df == 2 && dr == 0 && dy <= 1) {
                        if (dy == 0) s.add(new Step(2, 0, 0, "minecraft:oak_door[facing=front]"));
                        continue;
                    }
                    boolean pillar = (df == 2 || df == 6 || df == 10) && (Math.abs(dr) == 4 || Math.abs(dr) == 2);
                    if (dy == 0 && !pillar) {
                        s.add(new Step(df, dy, dr, "minecraft:stone_bricks"));
                    } else if (pillar) {
                        s.add(new Step(df, dy, dr, "minecraft:oak_log"));
                    } else {
                        s.add(new Step(df, dy, dr, "minecraft:glass"));
                    }
                }
            }
        }
        // Luminous Hollow Stepped Glass Arch Roof (dy = 4..5)
        for (int df = 2; df <= 10; df++) {
            for (int dr : new int[]{-3, 3}) {
                boolean beam = (df == 2 || df == 6 || df == 10);
                s.add(new Step(df, 4, dr, beam ? "minecraft:oak_planks" : "minecraft:glass"));
            }
            if (df == 2 || df == 10) {
                for (int dr = -2; dr <= 2; dr++) {
                    s.add(new Step(df, 4, dr, "minecraft:glass"));
                }
            }
            for (int dr = -2; dr <= 2; dr++) {
                s.add(new Step(df, 5, dr, "minecraft:glass"));
            }
        }
        s.add(new Step(6, 4, 0, "minecraft:lantern[hanging=true]"));
        return new Blueprint("greenhouse", "9x9 玻璃阳光温室花房", s);
    }
}
