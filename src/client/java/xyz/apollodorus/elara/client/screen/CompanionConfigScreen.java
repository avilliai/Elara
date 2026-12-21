package xyz.apollodorus.elara.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.net.ConfigUpdatePayload;
import xyz.apollodorus.elara.platform.ElaraPlatform;

import java.util.Locale;

/**
 * Two-tab in-game config editor:
 * <ul>
 *   <li><b>Tab 0 — 基础 · LLM · 语音 · 音量</b>: displayName, Form 1/2 skins, dual-model LLM,
 *       Breeze TTS (custom speaker), independent Voice (TTS) &amp; SFX volume sliders, and co-op toggles.</li>
 *   <li><b>Tab 1 — RAG 记忆向量 (Mem0)</b>: enable toggle, provider switch ({@code cloudflare} / {@code openai}),
 *       Cloudflare Workers AI (Account ID / API Token / {@code @cf/baai/bge-m3}), and OpenAI standard embeddings.</li>
 * </ul>
 */
public class CompanionConfigScreen extends Screen {
    private static final int TITLE = 0xFFE6F2FF;
    private static final int LABEL = 0xFFAEC8EC;
    private static final int HINT  = 0xFF8FA8CE;

    private int activeTab = 0; // 0 = Main/LLM/TTS/Volume, 1 = RAG Memory

    // Buffered editable values preserved across tab switches
    private boolean initialized;
    private String vName, vSkin1, vSkin2;
    private String vLlmUrl, vLlmKey, vLlmModel, vLlmFastModel;
    private String vTtsUrl, vTtsSpeaker, vTtsSpeakerF2, vTtsInstruction;
    private double vTtsVolume, vSfxVolume;
    private boolean vTtsEnabled, vFastDecisionEnabled, vMomMode;
    private boolean vWoodEnabled, vPickupEnabled, vCropsEnabled, vStorageEnabled, vLightEnabled, vFishEnabled, vFarmEnabled;

    private boolean vRagEnabled;
    private String vRagProvider;
    private String vRagOpenaiUrl, vRagOpenaiKey, vRagOpenaiModel;
    private String vRagCfAccountId, vRagCfApiToken, vRagCfModel;

    // Active tab widgets
    private TextFieldWidget nameField, skin1Field, skin2Field;
    private TextFieldWidget llmUrlField, llmKeyField, llmModelField, llmFastModelField;
    private TextFieldWidget ttsUrlField, ttsSpeakerField, ttsInstructionField;

    private TextFieldWidget ragCfAccountField, ragCfTokenField, ragCfModelField;
    private TextFieldWidget ragOaiUrlField, ragOaiKeyField, ragOaiModelField;

    public CompanionConfigScreen() {
        super(Text.literal("Elara · 角色、语音、音量与 RAG 记忆配置"));
    }

    private void loadFromConfigOnce() {
        if (initialized) return;
        ElaraConfig cfg = ConfigManager.get();
        vName = safe(cfg.persona.displayName);
        vSkin1 = safe(cfg.persona.skinTexture);
        vSkin2 = safe(cfg.persona.skinTextureForm2);
        vLlmUrl = safe(cfg.llm.baseURL);
        vLlmKey = safe(cfg.llm.apiKey);
        vLlmModel = safe(cfg.llm.model);
        vLlmFastModel = safe(cfg.llm.fastModel);
        vTtsUrl = safe(cfg.tts.url);
        vTtsSpeaker = safe(cfg.tts.speaker);
        vTtsSpeakerF2 = safe(cfg.tts.speakerForm2);
        vTtsInstruction = safe(cfg.tts.instruction);
        vTtsVolume = clampVol(cfg.tts.volume);
        vSfxVolume = clampVol(cfg.behavior.sfxVolume);

        vTtsEnabled = cfg.tts.enabled;
        vFastDecisionEnabled = cfg.llm.fastDecisionEnabled;
        vMomMode = cfg.behavior.momMode;
        vWoodEnabled = cfg.behavior.autoGatherWood;
        vPickupEnabled = cfg.behavior.autoPickup;
        vCropsEnabled = cfg.behavior.autoGatherCrops;
        vStorageEnabled = cfg.behavior.autoStorage;
        vLightEnabled = cfg.behavior.autoLight;
        vFishEnabled = cfg.behavior.autoFish;
        vFarmEnabled = cfg.behavior.autoFarm;

        vRagEnabled = cfg.rag.enabled;
        String prov = safe(cfg.rag.provider).toLowerCase(Locale.ROOT);
        vRagProvider = "openai".equals(prov) ? "openai" : "cloudflare";
        vRagOpenaiUrl = safe(cfg.rag.openaiBaseUrl);
        vRagOpenaiKey = safe(cfg.rag.openaiApiKey);
        vRagOpenaiModel = cfg.rag.openaiModel == null || cfg.rag.openaiModel.isBlank()
            ? "text-embedding-3-small" : cfg.rag.openaiModel.trim();
        vRagCfAccountId = safe(cfg.rag.cloudflareAccountId);
        vRagCfApiToken = safe(cfg.rag.cloudflareApiToken);
        vRagCfModel = cfg.rag.cloudflareModel == null || cfg.rag.cloudflareModel.isBlank()
            ? "@cf/baai/bge-m3" : cfg.rag.cloudflareModel.trim();
        initialized = true;
    }

    private void stashCurrentFields() {
        if (activeTab == 0) {
            if (nameField != null) vName = nameField.getText().trim();
            if (skin1Field != null) vSkin1 = skin1Field.getText().trim();
            if (skin2Field != null) vSkin2 = skin2Field.getText().trim();
            if (llmUrlField != null) vLlmUrl = llmUrlField.getText().trim();
            if (llmKeyField != null) vLlmKey = llmKeyField.getText().trim();
            if (llmModelField != null) vLlmModel = llmModelField.getText().trim();
            if (llmFastModelField != null) vLlmFastModel = llmFastModelField.getText().trim();
            if (ttsUrlField != null) vTtsUrl = ttsUrlField.getText().trim();
            if (ttsSpeakerField != null) vTtsSpeaker = ttsSpeakerField.getText().trim();
            if (ttsInstructionField != null) vTtsInstruction = ttsInstructionField.getText().trim();
        } else {
            if (ragCfAccountField != null) vRagCfAccountId = ragCfAccountField.getText().trim();
            if (ragCfTokenField != null) vRagCfApiToken = ragCfTokenField.getText().trim();
            if (ragCfModelField != null) vRagCfModel = ragCfModelField.getText().trim();
            if (ragOaiUrlField != null) vRagOpenaiUrl = ragOaiUrlField.getText().trim();
            if (ragOaiKeyField != null) vRagOpenaiKey = ragOaiKeyField.getText().trim();
            if (ragOaiModelField != null) vRagOpenaiModel = ragOaiModelField.getText().trim();
        }
    }

    @Override
    protected void init() {
        loadFromConfigOnce();
        nameField = skin1Field = skin2Field = null;
        llmUrlField = llmKeyField = llmModelField = llmFastModelField = null;
        ttsUrlField = ttsSpeakerField = ttsInstructionField = null;
        ragCfAccountField = ragCfTokenField = ragCfModelField = null;
        ragOaiUrlField = ragOaiKeyField = ragOaiModelField = null;

        int w = Math.min(410, this.width - 24);
        int x = (this.width - w) / 2;
        int half = (w - 10) / 2;
        int rightX = x + w - half;

        // Top tab bar
        int tabY = 20;
        addDrawableChild(ButtonWidget.builder(
                Text.literal((activeTab == 0 ? "▶ " : "") + "基础 · LLM · 语音 · 音量"),
                b -> switchTab(0))
            .dimensions(x, tabY, half, 17).build());
        addDrawableChild(ButtonWidget.builder(
                Text.literal((activeTab == 1 ? "▶ " : "") + "RAG 长期记忆 (Mem0)"),
                b -> switchTab(1))
            .dimensions(rightX, tabY, half, 17).build());

        if (activeTab == 0) {
            initMainTab(x, rightX, w, half);
        } else {
            initRagTab(x, rightX, w, half);
        }

        int btnY = this.height - 22;
        int qBtn = (w - 12) / 4;
        addDrawableChild(ButtonWidget.builder(Text.literal("保存并应用"), b -> save())
            .dimensions(x, btnY, qBtn, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("皮肤选择..."), b -> {
            stashCurrentFields();
            if (this.client != null) this.client.setScreen(new SkinSelectorScreen(this, -1));
        }).dimensions(x + (qBtn + 4), btnY, qBtn, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("矿物过滤..."), b -> {
            stashCurrentFields();
            if (this.client != null) this.client.setScreen(new OreFilterScreen(this));
        }).dimensions(x + (qBtn + 4) * 2, btnY, qBtn, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("取消"), b -> closeToGame())
            .dimensions(x + (qBtn + 4) * 3, btnY, qBtn, 18).build());
    }

    private void initMainTab(int x, int rightX, int w, int half) {
        int rowH = 21;
        int y = 46;

        // Rows 1-5: Left = Persona & LLM, Right = Skins & Breeze TTS (custom speaker)
        nameField           = field(x,      y, half, vName);
        skin1Field          = field(rightX, y, half, vSkin1);          y += rowH;
        llmUrlField         = field(x,      y, half, vLlmUrl);
        skin2Field          = field(rightX, y, half, vSkin2);          y += rowH;
        llmKeyField         = field(x,      y, half, vLlmKey);
        ttsUrlField         = field(rightX, y, half, vTtsUrl);         y += rowH;
        llmModelField       = field(x,      y, half, vLlmModel);
        ttsSpeakerField     = field(rightX, y, half, vTtsSpeaker);     y += rowH;
        llmFastModelField   = field(x,      y, half, vLlmFastModel);
        ttsInstructionField = field(rightX, y, half, vTtsInstruction); y += rowH - 2;

        // Independent Voice (TTS) & SFX Volume Sliders (0% .. 200%)
        addDrawableChild(new VolumeSlider(x, y, half, 16, "语音音量", vTtsVolume, val -> vTtsVolume = val));
        addDrawableChild(new VolumeSlider(rightX, y, half, 16, "技能音效", vSfxVolume, val -> vSfxVolume = val));
        y += 19;

        // Row 1: Prominent Mom Mode + Breeze Voice + Autonomous Co-op
        int third = (w - 8) / 3;
        int c1 = x, c2 = x + third + 4, c3 = x + (third + 4) * 2;
        toggle(c1, y, third, () -> Text.literal("妈妈模式:" + onOff(vMomMode)), () -> vMomMode = !vMomMode);
        toggle(c2, y, third, () -> Text.literal("Breeze语音:" + onOff(vTtsEnabled)), () -> vTtsEnabled = !vTtsEnabled);
        toggle(c3, y, third, () -> Text.literal("自主陪玩:" + onOff(vFastDecisionEnabled)), () -> vFastDecisionEnabled = !vFastDecisionEnabled); y += 18;

        // Row 2: 4 compact utility toggles
        int q = (w - 12) / 4;
        toggle(x,               y, q, () -> Text.literal("自动撸树:" + onOff(vWoodEnabled)), () -> vWoodEnabled = !vWoodEnabled);
        toggle(x + (q + 4),     y, q, () -> Text.literal("自动拾取:" + onOff(vPickupEnabled)), () -> vPickupEnabled = !vPickupEnabled);
        toggle(x + (q + 4) * 2, y, q, () -> Text.literal("自动收菜:" + onOff(vCropsEnabled)), () -> vCropsEnabled = !vCropsEnabled);
        toggle(x + (q + 4) * 3, y, q, () -> Text.literal("自动存储:" + onOff(vStorageEnabled)), () -> vStorageEnabled = !vStorageEnabled); y += 18;

        // Row 3: 3 life toggles
        toggle(c1, y, third, () -> Text.literal("自动照明:" + onOff(vLightEnabled)), () -> vLightEnabled = !vLightEnabled);
        toggle(c2, y, third, () -> Text.literal("自动钓鱼:" + onOff(vFishEnabled)), () -> vFishEnabled = !vFishEnabled);
        toggle(c3, y, third, () -> Text.literal("打理菜地:" + onOff(vFarmEnabled)), () -> vFarmEnabled = !vFarmEnabled);
    }

    private void initRagTab(int x, int rightX, int w, int half) {
        int y = 44;
        toggle(x, y, half,
            () -> Text.literal("RAG 长期记忆 (Mem0): " + onOff(vRagEnabled)),
            () -> vRagEnabled = !vRagEnabled);
        toggle(rightX, y, half,
            () -> Text.literal("向量服务商: " + ("openai".equals(vRagProvider) ? "OpenAI 标准" : "Cloudflare AI")),
            () -> vRagProvider = "openai".equals(vRagProvider) ? "cloudflare" : "openai");

        y += 30;
        int rowH = 26;
        // Left column: Cloudflare Workers AI settings; Right column: OpenAI Standard Embedding settings
        ragCfAccountField = field(x,      y, half, vRagCfAccountId);
        ragOaiUrlField    = field(rightX, y, half, vRagOpenaiUrl);   y += rowH;

        ragCfTokenField   = field(x,      y, half, vRagCfApiToken);
        ragOaiKeyField    = field(rightX, y, half, vRagOpenaiKey);   y += rowH;

        ragCfModelField   = field(x,      y, half, vRagCfModel);
        ragOaiModelField  = field(rightX, y, half, vRagOpenaiModel);
    }

    private void switchTab(int target) {
        if (this.activeTab == target) return;
        stashCurrentFields();
        this.activeTab = target;
        clearAndInit();
    }

    private static String onOff(boolean v) { return v ? "开" : "关"; }
    private static String safe(String s) { return s == null ? "" : s; }
    private static double clampVol(double v) { return Double.isNaN(v) ? 1.0 : Math.max(0.0, Math.min(2.0, v)); }

    private ButtonWidget toggle(int x, int y, int w, java.util.function.Supplier<Text> label, Runnable onToggle) {
        ButtonWidget[] ref = new ButtonWidget[1];
        ref[0] = ButtonWidget.builder(label.get(), b -> { onToggle.run(); ref[0].setMessage(label.get()); })
            .dimensions(x, y, w, 17).build();
        addDrawableChild(ref[0]);
        return ref[0];
    }

    private TextFieldWidget field(int x, int y, int w, String value) {
        TextFieldWidget f = new TextFieldWidget(this.textRenderer, x, y, w, 14, Text.empty());
        f.setMaxLength(512);
        f.setText(value == null ? "" : value);
        addDrawableChild(f);
        return f;
    }

    private void save() {
        stashCurrentFields();

        // Immediately update client-side config too (important for multiplayer TTS volume/speaker & skins!)
        ElaraConfig cfg = ConfigManager.get();
        if (!vName.isBlank()) cfg.persona.displayName = vName;
        cfg.persona.skinTexture = vSkin1;
        cfg.persona.skinTextureForm2 = vSkin2;
        cfg.tts.enabled = vTtsEnabled;
        cfg.tts.url = vTtsUrl;
        cfg.tts.speaker = vTtsSpeaker;
        cfg.tts.speakerForm2 = vTtsSpeakerF2;
        cfg.tts.instruction = vTtsInstruction;
        cfg.tts.volume = clampVol(vTtsVolume);
        cfg.behavior.sfxVolume = clampVol(vSfxVolume);
        cfg.behavior.momMode = vMomMode;
        ElaraClient.reloadSkins();
        // When connected to a dedicated multiplayer server, persist client-local TTS/volume/skin preferences locally too!
        if (this.client != null && !this.client.isIntegratedServerRunning()) {
            ConfigManager.save(cfg);
        }

        ElaraPlatform.sendToServer(new ConfigUpdatePayload(
            vName,
            xyz.apollodorus.elara.client.SkinManager.normalizeSpecForSync(vSkin1),
            xyz.apollodorus.elara.client.SkinManager.normalizeSpecForSync(vSkin2),
            vLlmUrl, vLlmKey, vLlmModel, vLlmFastModel,
            vTtsUrl, vTtsSpeaker, vTtsSpeakerF2, vTtsInstruction,
            (float) clampVol(vTtsVolume), (float) clampVol(vSfxVolume),
            vRagEnabled, vRagProvider,
            vRagOpenaiUrl, vRagOpenaiKey, vRagOpenaiModel,
            vRagCfAccountId, vRagCfApiToken, vRagCfModel,
            vTtsEnabled, vFastDecisionEnabled,
            vWoodEnabled, vPickupEnabled, vCropsEnabled, vStorageEnabled, vLightEnabled, vFishEnabled, vFarmEnabled,
            vMomMode
        ));
        closeToGame();
    }

    private void closeToGame() {
        if (this.client != null) this.client.setScreen(null);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 7, TITLE);

        if (activeTab == 0) {
            label(ctx, nameField,           "角色名称 displayName");
            label(ctx, skin1Field,          "一形态自定义皮肤 (留空默认)");
            label(ctx, llmUrlField,         "LLM 地址 baseURL");
            label(ctx, skin2Field,          "二形态自定义皮肤 (留空默认)");
            label(ctx, llmKeyField,         "LLM 密钥 apiKey");
            label(ctx, ttsUrlField,         "Breeze TTS 地址 url");
            label(ctx, llmModelField,       "主回复模型 model");
            label(ctx, ttsSpeakerField,     "Breeze 自定义音色 speaker");
            label(ctx, llmFastModelField,   "决策/Mem0提炼模型 fastModel");
            label(ctx, ttsInstructionField, "TTS 语气指令 (可选)");
        } else {
            label(ctx, ragCfAccountField, "Cloudflare 账户 ID (account_id)");
            label(ctx, ragOaiUrlField,    "OpenAI 向量地址 baseURL (留空复用LLM)");
            label(ctx, ragCfTokenField,   "Cloudflare API Token");
            label(ctx, ragOaiKeyField,    "OpenAI 向量密钥 apiKey (留空复用LLM)");
            label(ctx, ragCfModelField,   "Cloudflare 向量模型 (如 @cf/baai/bge-m3)");
            label(ctx, ragOaiModelField,  "OpenAI 向量模型 (如 text-embedding-3-small)");

            int w = Math.min(410, this.width - 24);
            int x = (this.width - w) / 2;
            int infoY = 160;
            ctx.drawText(this.textRenderer,
                Text.literal("当前生效模式：" + (vRagEnabled ? "已开启" : "未开启") + " · " + ("openai".equals(vRagProvider) ? "OpenAI 标准向量" : "Cloudflare Workers AI")),
                x, infoY, 0xFF9ED0FF, false);
            ctx.drawText(this.textRenderer,
                Text.literal("Mem0 记忆总结与去重提炼自动使用上方配置的「决策模型 fastModel」。"),
                x, infoY + 13, HINT, false);
            ctx.drawText(this.textRenderer,
                Text.literal("支持游戏内指令 /elara rag status 与 /elara rag search <关键词> 调试检索。"),
                x, infoY + 26, HINT, false);
        }
    }

    private void label(DrawContext ctx, TextFieldWidget f, String text) {
        if (f != null) {
            ctx.drawText(this.textRenderer, Text.literal(text), f.getX(), f.getY() - 9, LABEL, false);
        }
    }

    /** Smooth 0% .. 200% volume slider (value 0.0 -> 0%, 0.5 -> 100%, 1.0 -> 200%). */
    private static final class VolumeSlider extends SliderWidget {
        private final String prefix;
        private final java.util.function.DoubleConsumer onChanged;

        VolumeSlider(int x, int y, int width, int height, String prefix, double initialVolume,
                     java.util.function.DoubleConsumer onChanged) {
            super(x, y, width, height, Text.empty(), Math.max(0.0, Math.min(1.0, initialVolume / 2.0)));
            this.prefix = prefix;
            this.onChanged = onChanged;
            updateMessage();
        }

        private double volume() {
            return Math.round(this.value * 200.0) / 100.0; // clean 1% increments (0.00 .. 2.00)
        }

        @Override
        protected void updateMessage() {
            int pct = (int) Math.round(volume() * 100.0);
            setMessage(Text.literal(prefix + ": " + (pct == 0 ? "静音 (0%)" : pct + "%")));
        }

        @Override
        protected void applyValue() {
            onChanged.accept(volume());
        }
    }
}
