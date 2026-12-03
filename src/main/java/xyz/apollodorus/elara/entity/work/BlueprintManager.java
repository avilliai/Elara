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
            "cabin(小木屋/可调尺寸)", "tower(瞭望哨塔)", "warehouse(工棚仓库)", "pen(牧场围栏)",
            "bridge(向前搭桥)", "platform(平整平台)", "stairs_up(向上阶梯)", "stairs_down(向下矿道)", "wall(防御矮墙)"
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

        // 2. Built-in parametric survival blueprints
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
            if ("minecraft:oak_planks".equals(st.blockId()) || "minecraft:cobblestone".equals(st.blockId())) {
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
}
