package xyz.apollodorus.elara.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.work.OreFilterRegistry;
import xyz.apollodorus.elara.entity.work.OreFilterRegistry.OreFamily;
import xyz.apollodorus.elara.net.OreFilterPayload;
import xyz.apollodorus.elara.platform.ElaraPlatform;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Dedicated In-Game Ore Filter Screen (Vanilla + Modpack Dynamic Discovery):
 * <ul>
 *   <li>Dynamically lists every discovered vanilla AND modpack ore category with real 3D block icons.</li>
 *   <li>All non-vanilla modpack ores are excluded by default for clean modpack compatibility, and can be
 *       individually toggled ON/OFF with instant search &amp; category filter ({@code 全部 / 原版 / 模组}).</li>
 *   <li>Highlights rare high-priority ores (远古残骸 / 钻石矿 / 绿宝石矿) that Elara prioritizes even at longer range.</li>
 * </ul>
 */
public class OreFilterScreen extends Screen {
    private static final int PANEL_BG = 0xEE141622;
    private static final int ROW_ON   = 0xFF1E2D38;
    private static final int ROW_OFF  = 0xFF281E24;
    private static final int BORDER   = 0xFF566A94;
    private static final int TITLE_C  = 0xFFF0F4FF;
    private static final int SUB_C    = 0xFFAAB8D6;

    private static final int ROWS_PER_PAGE = 7;

    private final Screen parent;
    private final Set<String> excludedVanilla = new LinkedHashSet<>();
    private final Set<String> enabledModded = new LinkedHashSet<>();
    private boolean loaded;

    private int categoryMode = 0; // 0 = All, 1 = Vanilla, 2 = Modded
    private String searchQuery = "";
    private int scrollOffset = 0;

    private TextFieldWidget searchField;
    private List<OreFamily> filtered = List.of();

    public OreFilterScreen(Screen parent) {
        super(Text.literal("Elara · 矿物采集过滤（兼容整合包）"));
        this.parent = parent;
    }

    private void loadOnce() {
        if (loaded) return;
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        excludedVanilla.clear();
        enabledModded.clear();
        if (b.excludedOres != null) excludedVanilla.addAll(b.excludedOres);
        if (b.enabledModdedOres != null) enabledModded.addAll(b.enabledModdedOres);
        loaded = true;
    }

    private boolean isEnabled(OreFamily fam) {
        if (fam.vanilla()) return !excludedVanilla.contains(fam.id());
        return enabledModded.contains(fam.id()) && !excludedVanilla.contains(fam.id());
    }

    private void toggleFamily(OreFamily fam) {
        boolean nowEnabled = !isEnabled(fam);
        if (fam.vanilla()) {
            if (nowEnabled) excludedVanilla.remove(fam.id());
            else excludedVanilla.add(fam.id());
        } else {
            if (nowEnabled) {
                excludedVanilla.remove(fam.id());
                enabledModded.add(fam.id());
            } else {
                enabledModded.remove(fam.id());
            }
        }
    }

    private void rebuildFiltered() {
        List<OreFamily> all = OreFilterRegistry.allFamilies();
        String q = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        List<OreFamily> out = new ArrayList<>();
        for (OreFamily fam : all) {
            if (categoryMode == 1 && !fam.vanilla()) continue;
            if (categoryMode == 2 && fam.vanilla()) continue;
            if (!q.isEmpty()) {
                boolean match = fam.displayName().toLowerCase(Locale.ROOT).contains(q)
                    || fam.id().toLowerCase(Locale.ROOT).contains(q)
                    || fam.namespace().toLowerCase(Locale.ROOT).contains(q);
                if (!match) continue;
            }
            out.add(fam);
        }
        this.filtered = out;
        int maxScroll = Math.max(0, filtered.size() - ROWS_PER_PAGE);
        if (scrollOffset > maxScroll) scrollOffset = maxScroll;
    }

    @Override
    protected void init() {
        loadOnce();
        rebuildFiltered();

        int w = Math.min(416, this.width - 20);
        int h = Math.min(256, this.height - 16);
        int left = (this.width - w) / 2;
        int top  = (this.height - h) / 2;

        // Top toolbar: Search box + Category filter + Quick presets
        int toolY = top + 24;
        int searchW = w - 216;
        searchField = new TextFieldWidget(this.textRenderer, left + 10, toolY, Math.max(90, searchW), 16, Text.literal("搜索矿物"));
        searchField.setMaxLength(128);
        searchField.setText(searchQuery);
        searchField.setPlaceholder(Text.literal("搜索矿物名 / 模组ID...").formatted(Formatting.DARK_GRAY));
        searchField.setChangedListener(txt -> {
            if (!txt.equals(searchQuery)) {
                searchQuery = txt;
                scrollOffset = 0;
                clearAndInit();
            }
        });
        addDrawableChild(searchField);

        int bx = left + 10 + Math.max(90, searchW) + 4;
        String catLabel = switch (categoryMode) {
            case 1 -> "分类:原版";
            case 2 -> "分类:模组";
            default -> "分类:全部";
        };
        addDrawableChild(ButtonWidget.builder(Text.literal(catLabel), b -> {
            categoryMode = (categoryMode + 1) % 3;
            scrollOffset = 0;
            clearAndInit();
        }).dimensions(bx, toolY - 1, 58, 18).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("仅挖稀有"), b -> {
            applyRareOnlyPreset();
            clearAndInit();
        }).dimensions(bx + 61, toolY - 1, 54, 18).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("重置默认"), b -> {
            excludedVanilla.clear();
            excludedVanilla.addAll(OreFilterRegistry.DEFAULT_EXCLUDED_VANILLA_ORES);
            enabledModded.clear();
            clearAndInit();
        }).dimensions(bx + 118, toolY - 1, 54, 18).build());

        // Scroll up / down buttons on right side
        addDrawableChild(ButtonWidget.builder(Text.literal("▲"), b -> {
            if (scrollOffset > 0) { scrollOffset--; clearAndInit(); }
        }).dimensions(left + w - 24, toolY + 22, 16, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("▼"), b -> {
            if (scrollOffset + ROWS_PER_PAGE < filtered.size()) { scrollOffset++; clearAndInit(); }
        }).dimensions(left + w - 24, top + h - 54, 16, 18).build());

        // Visible ore rows
        int rowStartY = toolY + 22;
        int rowH = 22;
        int rowW = w - 38;
        int end = Math.min(filtered.size(), scrollOffset + ROWS_PER_PAGE);
        for (int i = scrollOffset; i < end; i++) {
            OreFamily fam = filtered.get(i);
            int ry = rowStartY + (i - scrollOffset) * rowH;
            boolean on = isEnabled(fam);
            addDrawableChild(ButtonWidget.builder(
                    Text.literal(on ? "✓ 采集" : "✕ 排除").formatted(on ? Formatting.GREEN : Formatting.RED),
                    b -> {
                        toggleFamily(fam);
                        clearAndInit();
                    })
                .dimensions(left + 10 + rowW - 56, ry + 1, 54, 17).build());
        }

        // Bottom action bar
        int botY = top + h - 24;
        int half = (w - 24) / 2;
        addDrawableChild(ButtonWidget.builder(Text.literal("保存并应用过滤"), b -> saveAndClose())
            .dimensions(left + 10, botY, half, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("返回"), b -> close())
            .dimensions(left + 14 + half, botY, half, 18).build());
    }

    private void applyRareOnlyPreset() {
        excludedVanilla.clear();
        enabledModded.clear();
        for (OreFamily fam : OreFilterRegistry.allFamilies()) {
            if (fam.vanilla() && fam.priority() < OreFilterRegistry.RARE_PRIORITY_THRESHOLD) {
                excludedVanilla.add(fam.id());
            }
        }
    }

    private void saveAndClose() {
        List<String> excl = new ArrayList<>(excludedVanilla);
        List<String> modOn = new ArrayList<>(enabledModded);
        ElaraConfig cfg = ConfigManager.get();
        cfg.behavior.excludedOres = new ArrayList<>(excl);
        cfg.behavior.enabledModdedOres = new ArrayList<>(modOn);
        ElaraPlatform.sendToServer(new OreFilterPayload(excl, modOn));
        close();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (verticalAmount > 0 && scrollOffset > 0) {
            scrollOffset--;
            clearAndInit();
            return true;
        }
        if (verticalAmount < 0 && scrollOffset + ROWS_PER_PAGE < filtered.size()) {
            scrollOffset++;
            clearAndInit();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void close() {
        if (this.client != null) this.client.setScreen(parent);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        int w = Math.min(416, this.width - 20);
        int h = Math.min(256, this.height - 16);
        int left = (this.width - w) / 2;
        int top  = (this.height - h) / 2;

        ctx.fill(left, top, left + w, top + h, PANEL_BG);
        ctx.fill(left, top, left + w, top + 1, BORDER);
        ctx.fill(left, top + h - 1, left + w, top + h, BORDER);

        ctx.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, top + 8, TITLE_C);

        int rowStartY = top + 46;
        int rowH = 22;
        int rowW = w - 38;
        int end = Math.min(filtered.size(), scrollOffset + ROWS_PER_PAGE);

        if (filtered.isEmpty()) {
            ctx.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("当前筛选条件下没有匹配的矿物（非原版模组矿默认排除）"),
                this.width / 2, top + h / 2 - 4, SUB_C);
        } else {
            for (int i = scrollOffset; i < end; i++) {
                OreFamily fam = filtered.get(i);
                int ry = rowStartY + (i - scrollOffset) * rowH;
                boolean on = isEnabled(fam);
                ctx.fill(left + 10, ry, left + 10 + rowW, ry + 19, on ? ROW_ON : ROW_OFF);
                ctx.drawItem(new ItemStack(fam.iconBlock()), left + 13, ry + 1);

                String nameText = fam.displayName();
                int nameColor = on ? 0xFFF2F7FF : 0xFFA6989E;
                ctx.drawText(this.textRenderer, Text.literal(nameText), left + 34, ry + 5, nameColor, false);

                int tagX = left + 34 + this.textRenderer.getWidth(nameText) + 6;
                if (fam.priority() >= OreFilterRegistry.RARE_PRIORITY_THRESHOLD) {
                    ctx.drawText(this.textRenderer, Text.literal("★稀有优先"), tagX, ry + 5, 0xFFFFD86B, false);
                } else if (!fam.vanilla()) {
                    ctx.drawText(this.textRenderer, Text.literal("[" + fam.namespace() + " · 模组]"), tagX, ry + 5, 0xFF8FB8E8, false);
                } else {
                    ctx.drawText(this.textRenderer, Text.literal("[原版]"), tagX, ry + 5, 0xFF7D93B0, false);
                }
            }
        }

        int totalModded = 0;
        for (OreFamily f : OreFilterRegistry.allFamilies()) if (!f.vanilla()) totalModded++;
        String footer = String.format("共发现 %d 类矿物（含模组 %d 类，非原版默认排除） · 显示 %d-%d/%d",
            OreFilterRegistry.allFamilies().size(), totalModded,
            filtered.isEmpty() ? 0 : (scrollOffset + 1), end, filtered.size());
        ctx.drawText(this.textRenderer, Text.literal(footer), left + 10, top + h - 35, SUB_C, false);

        super.render(ctx, mouseX, mouseY, delta);
    }
}
