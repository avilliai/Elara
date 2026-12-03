package xyz.apollodorus.elara.client.screen;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Util;
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.client.SkinManager;
import xyz.apollodorus.elara.client.SkinManager.SkinPreset;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.net.ConfigUpdatePayload;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * In-game Skin Selector &amp; External PNG Importer:
 * <ul>
 *   <li>Live 3D interactive Elara model preview (rotates with cursor, toggles Form 1 / Form 2)</li>
 *   <li>Built-in presets (Wonderland Veil + Classic Blue) + auto-listed {@code config/elara-skins/*.png}</li>
 *   <li>Drag-and-drop {@code .png} files directly onto the game window ({@link #onFilesDropped})</li>
 *   <li>One-click native file picker ("选择外部 PNG..."), path import, and "打开皮肤目录"</li>
 * </ul>
 */
public class SkinSelectorScreen extends Screen {
    private static final int PANEL_BG = 0xEE141622;
    private static final int CARD_BG  = 0xFF1F2336;
    private static final int CARD_SEL = 0xFF2E3B5E;
    private static final int BORDER   = 0xFF566A94;
    private static final int TITLE_C  = 0xFFF0F4FF;
    private static final int SUB_C    = 0xFFAAB8D6;

    private final Screen parent;
    private final int entityId;

    private List<SkinPreset> presets = new ArrayList<>();
    private int scrollOffset = 0;
    private static final int MAX_VISIBLE = 5;

    private String pendingSkin1;
    private String pendingSkin2;
    private boolean previewFormTwo = false;
    private String statusMsg = "支持直接把电脑上的 .png 皮肤文件拖进游戏窗口导入~";
    private TextFieldWidget importPathField;

    public SkinSelectorScreen(Screen parent, int entityId) {
        super(Text.literal("Elara · 皮肤选择与外部导入"));
        this.parent = parent;
        this.entityId = entityId;
        ElaraConfig.Persona p = ConfigManager.get().persona;
        this.pendingSkin1 = (p.skinTexture == null || p.skinTexture.isBlank()) ? SkinManager.DEFAULT_F1 : p.skinTexture;
        this.pendingSkin2 = (p.skinTextureForm2 == null || p.skinTextureForm2.isBlank()) ? SkinManager.DEFAULT_F2 : p.skinTextureForm2;
    }

    @Override
    protected void init() {
        this.presets = SkinManager.listPresets();
        applyPreviewTextures();

        int w = Math.min(420, this.width - 24);
        int h = Math.min(254, this.height - 20);
        int left = (this.width - w) / 2;
        int top  = (this.height - h) / 2;

        int previewW = 128;
        int listX = left + previewW + 14;
        int listW = w - previewW - 22;

        // Toggle Form 1 / Form 2 preview under 3D paperdoll
        addDrawableChild(ButtonWidget.builder(
                Text.literal(previewFormTwo ? "预览中: 认真形态" : "预览中: 日常形态"),
                b -> {
                    previewFormTwo = !previewFormTwo;
                    b.setMessage(Text.literal(previewFormTwo ? "预览中: 认真形态" : "预览中: 日常形态"));
                })
            .dimensions(left + 10, top + h - 54, previewW - 8, 18).build());

        // Scroll buttons if > MAX_VISIBLE
        addDrawableChild(ButtonWidget.builder(Text.literal("▲"), b -> {
            if (scrollOffset > 0) { scrollOffset--; clearAndInit(); }
        }).dimensions(left + w - 44, top + 24, 18, 14).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("▼"), b -> {
            if (scrollOffset + MAX_VISIBLE < presets.size()) { scrollOffset++; clearAndInit(); }
        }).dimensions(left + w - 24, top + 24, 18, 14).build());

        // Preset rows (each row has: [整套/日常] + [设日常] + [设认真])
        int rowY = top + 42;
        int end = Math.min(presets.size(), scrollOffset + MAX_VISIBLE);
        for (int i = scrollOffset; i < end; i++) {
            SkinPreset preset = presets.get(i);
            int mainW = listW - 86;
            addDrawableChild(ButtonWidget.builder(Text.literal(preset.label()), b -> {
                pendingSkin1 = preset.skin1Spec();
                pendingSkin2 = preset.skin2Spec();
                statusMsg = "已选中整套皮肤：" + preset.label();
                applyPreviewTextures();
            }).dimensions(listX, rowY, mainW, 18).build());

            addDrawableChild(ButtonWidget.builder(Text.literal("日常"), b -> {
                pendingSkin1 = preset.skin1Spec();
                previewFormTwo = false;
                statusMsg = "已设为日常皮肤：" + preset.label();
                applyPreviewTextures();
                clearAndInit();
            }).dimensions(listX + mainW + 3, rowY, 40, 18).build());

            addDrawableChild(ButtonWidget.builder(Text.literal("认真"), b -> {
                pendingSkin2 = preset.skin2Spec();
                previewFormTwo = true;
                statusMsg = "已设为认真形态皮肤：" + preset.label();
                applyPreviewTextures();
                clearAndInit();
            }).dimensions(listX + mainW + 45, rowY, 40, 18).build());

            rowY += 22;
        }

        // External import row: path box + [路径导入] + [选择文件...] + [皮肤目录]
        int impY = top + h - 76;
        importPathField = new TextFieldWidget(this.textRenderer, listX, impY, listW - 52, 16, Text.literal("外部 PNG 路径"));
        importPathField.setMaxLength(512);
        importPathField.setPlaceholder(Text.literal("粘贴外部 .png 路径或直接拖入窗口...").formatted(Formatting.DARK_GRAY));
        addDrawableChild(importPathField);

        addDrawableChild(ButtonWidget.builder(Text.literal("导入"), b -> importFromField())
            .dimensions(listX + listW - 48, impY - 1, 48, 18).build());

        int actionY = top + h - 54;
        int third = (listW - 8) / 3;
        addDrawableChild(ButtonWidget.builder(Text.literal("选择文件..."), b -> openNativeFileChooser())
            .dimensions(listX, actionY, third, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("皮肤文件夹"), b -> Util.getOperatingSystem().open(SkinManager.skinsDir().toFile()))
            .dimensions(listX + third + 4, actionY, third, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("刷新列表"), b -> {
            statusMsg = "已重新扫描 config/elara-skins/";
            clearAndInit();
        }).dimensions(listX + (third + 4) * 2, actionY, third, 18).build());

        // Bottom Save / Cancel bar
        int botY = top + h - 26;
        int half = (w - 24) / 2;
        addDrawableChild(ButtonWidget.builder(Text.literal("保存并应用皮肤"), b -> saveAndClose())
            .dimensions(left + 10, botY, half, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("返回"), b -> cancelAndClose())
            .dimensions(left + 14 + half, botY, half, 20).build());
    }

    private void applyPreviewTextures() {
        ElaraClient.previewSkins(pendingSkin1, pendingSkin2);
    }

    private void importFromField() {
        String raw = importPathField.getText().trim().replace("\"", "");
        if (raw.isBlank()) {
            statusMsg = "请先输入 .png 路径，或点击「选择文件...」/ 直接拖入窗口";
            return;
        }
        importPath(Path.of(raw));
    }

    private void importPath(Path p) {
        try {
            Path saved = SkinManager.importExternalPng(p);
            String spec = saved.toAbsolutePath().toString();
            if (previewFormTwo) pendingSkin2 = spec;
            else pendingSkin1 = spec;
            statusMsg = "导入成功: " + saved.getFileName() + "（已应用到" + (previewFormTwo ? "认真形态" : "日常形态") + "）";
            clearAndInit();
        } catch (Exception e) {
            statusMsg = "导入失败: " + e.getMessage();
        }
    }

    @Override
    public void onFilesDropped(List<Path> paths) {
        if (paths == null || paths.isEmpty()) return;
        for (Path p : paths) {
            if (p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")) {
                importPath(p);
                return;
            }
        }
        statusMsg = "拖入的文件不是 .png 皮肤贴图哦";
    }

    private void openNativeFileChooser() {
        statusMsg = "正在打开系统文件选择框...";
        Thread picker = new Thread(() -> {
            try {
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                ProcessBuilder pb;
                if (os.contains("win")) {
                    String ps = "Add-Type -AssemblyName System.Windows.Forms; "
                        + "$d = New-Object System.Windows.Forms.OpenFileDialog; "
                        + "$d.Filter = 'Minecraft Skin PNG (*.png)|*.png'; "
                        + "$d.Title = '选择 Elara 64x64 皮肤贴图 (.png)'; "
                        + "if ($d.ShowDialog() -eq 'OK') { Write-Output $d.FileName }";
                    pb = new ProcessBuilder("powershell", "-NoProfile", "-STA", "-Command", ps);
                } else if (os.contains("mac")) {
                    pb = new ProcessBuilder("osascript", "-e", "POSIX path of (choose file of type {\"png\"})");
                } else {
                    pb = new ProcessBuilder("zenity", "--file-selection", "--file-filter=*.png");
                }
                Process proc = pb.start();
                String chosen;
                try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    chosen = br.readLine();
                }
                proc.waitFor();
                if (chosen != null && !chosen.isBlank() && this.client != null) {
                    Path path = Path.of(chosen.trim());
                    this.client.execute(() -> importPath(path));
                } else if (this.client != null) {
                    this.client.execute(() -> statusMsg = "已取消文件选择");
                }
            } catch (Exception e) {
                if (this.client != null) {
                    this.client.execute(() -> statusMsg = "系统选择框不可用，可直接拖拽 .png 进窗口或放进皮肤文件夹");
                }
            }
        }, "elara-skin-picker");
        picker.setDaemon(true);
        picker.start();
    }

    private void saveAndClose() {
        ElaraConfig cfg = ConfigManager.get();
        cfg.persona.skinTexture = pendingSkin1;
        cfg.persona.skinTextureForm2 = pendingSkin2;
        ConfigManager.save(cfg);
        ElaraClient.reloadSkins();

        if (ClientPlayNetworking.canSend(ConfigUpdatePayload.ID)) {
            ClientPlayNetworking.send(new ConfigUpdatePayload(
                cfg.persona.displayName, cfg.persona.skinTexture, cfg.persona.skinTextureForm2,
                cfg.llm.baseURL, cfg.llm.apiKey, cfg.llm.model, cfg.llm.fastModel,
                cfg.tts.url, cfg.tts.speaker, cfg.tts.instruction,
                cfg.tts.enabled, cfg.llm.fastDecisionEnabled,
                cfg.behavior.autoGatherWood, cfg.behavior.autoPickup, cfg.behavior.autoGatherCrops,
                cfg.behavior.autoStorage, cfg.behavior.autoLight, cfg.behavior.autoFish, cfg.behavior.autoFarm
            ));
        }
        if (this.client != null) this.client.setScreen(parent);
    }

    private void cancelAndClose() {
        ElaraClient.reloadSkins(); // revert preview to saved config
        if (this.client != null) this.client.setScreen(parent);
    }

    @Override
    public void close() {
        cancelAndClose();
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        int w = Math.min(420, this.width - 24);
        int h = Math.min(254, this.height - 20);
        int left = (this.width - w) / 2;
        int top  = (this.height - h) / 2;
        int previewW = 128;
        int listX = left + previewW + 14;

        ctx.fill(left, top, left + w, top + h, PANEL_BG);
        ctx.fill(left, top, left + w, top + 1, BORDER);
        ctx.fill(left, top + h - 1, left + w, top + h, BORDER);

        ctx.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, top + 8, TITLE_C);
        ctx.drawText(this.textRenderer, Text.literal("可用皮肤套装 / 外部贴图 (" + presets.size() + ")"), listX, top + 27, SUB_C, false);

        // 3D Paperdoll preview box on left
        int boxX1 = left + 10, boxY1 = top + 26, boxX2 = left + previewW + 2, boxY2 = top + h - 58;
        ctx.fill(boxX1, boxY1, boxX2, boxY2, CARD_BG);
        ctx.fill(boxX1, boxY1, boxX2, boxY1 + 1, CARD_SEL);

        ElaraEntity entity = findPreviewEntity();
        if (entity != null) {
            boolean oldF2 = entity.isFormTwo();
            ElaraClient.FORCE_PREVIEW_FORM2 = previewFormTwo ? Boolean.TRUE : Boolean.FALSE;
            try {
                InventoryScreen.drawEntity(ctx, boxX1 + 4, boxY1 + 6, boxX2 - 4, boxY2 - 6, 48, 0.0625f, mouseX, mouseY, entity);
            } finally {
                ElaraClient.FORCE_PREVIEW_FORM2 = null;
                if (oldF2 != entity.isFormTwo()) { /* client render state unchanged */ }
            }
        } else {
            ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal("召唤 Elara 后"), (boxX1 + boxX2) / 2, (boxY1 + boxY2) / 2 - 6, SUB_C);
            ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal("可在此实时转体预览"), (boxX1 + boxX2) / 2, (boxY1 + boxY2) / 2 + 6, SUB_C);
        }

        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawText(this.textRenderer, Text.literal(statusMsg), left + 12, top + h - 92, 0xFF9ED0FF, false);
    }

    private ElaraEntity findPreviewEntity() {
        if (this.client == null || this.client.world == null) return null;
        if (entityId >= 0 && this.client.world.getEntityById(entityId) instanceof ElaraEntity e) return e;
        for (var ent : this.client.world.getEntities()) {
            if (ent instanceof ElaraEntity e) return e;
        }
        return null;
    }
}
