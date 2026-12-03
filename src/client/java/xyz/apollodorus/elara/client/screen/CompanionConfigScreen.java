package xyz.apollodorus.elara.client.screen;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.net.ConfigUpdatePayload;

/**
 * In-game config editor supporting custom displayName, custom Form 1 &amp; Form 2 skins,
 * dual-model LLM (main + fast), Breeze TTS, and autonomous play-together toggles.
 */
public class CompanionConfigScreen extends Screen {
    private static final int TITLE = 0xFFE6F2FF;
    private static final int LABEL = 0xFFAEC8EC;

    private TextFieldWidget nameField, skin1Field, skin2Field;
    private TextFieldWidget llmUrl, llmKey, llmModel, llmFastModel;
    private TextFieldWidget ttsUrl, ttsSpeaker, ttsInstruction;

    private boolean ttsEnabled, fastDecisionEnabled;
    private boolean woodEnabled, pickupEnabled, cropsEnabled, storageEnabled, lightEnabled, fishEnabled, farmEnabled;

    public CompanionConfigScreen() {
        super(Text.literal("Elara · 角色、皮肤与接口配置"));
    }

    @Override
    protected void init() {
        ElaraConfig cfg = ConfigManager.get();
        ttsEnabled = cfg.tts.enabled;
        fastDecisionEnabled = cfg.llm.fastDecisionEnabled;
        woodEnabled = cfg.behavior.autoGatherWood;
        pickupEnabled = cfg.behavior.autoPickup;
        cropsEnabled = cfg.behavior.autoGatherCrops;
        storageEnabled = cfg.behavior.autoStorage;
        lightEnabled = cfg.behavior.autoLight;
        fishEnabled = cfg.behavior.autoFish;
        farmEnabled = cfg.behavior.autoFarm;

        int w = Math.min(400, this.width - 28);
        int x = (this.width - w) / 2;
        int half = (w - 10) / 2;
        int rightX = x + w - half;
        int rowH = 24;
        int y = Math.max(24, (this.height - 266) / 2);

        // Row 1-5: Left = Persona & LLM, Right = Skins & Breeze TTS
        nameField      = field(x,      y, half, cfg.persona.displayName);
        skin1Field     = field(rightX, y, half, cfg.persona.skinTexture);      y += rowH;
        llmUrl         = field(x,      y, half, cfg.llm.baseURL);
        skin2Field     = field(rightX, y, half, cfg.persona.skinTextureForm2); y += rowH;
        llmKey         = field(x,      y, half, cfg.llm.apiKey);
        ttsUrl         = field(rightX, y, half, cfg.tts.url);                  y += rowH;
        llmModel       = field(x,      y, half, cfg.llm.model);
        ttsSpeaker     = field(rightX, y, half, cfg.tts.speaker);              y += rowH;
        llmFastModel   = field(x,      y, half, cfg.llm.fastModel);
        ttsInstruction = field(rightX, y, half, cfg.tts.instruction);          y += rowH + 2;

        // Compact 3x3 toggle grid
        int third = (w - 8) / 3;
        int c1 = x, c2 = x + third + 4, c3 = x + (third + 4) * 2;
        toggle(c1, y, third, () -> Text.literal("Breeze语音:" + onOff(ttsEnabled)), () -> ttsEnabled = !ttsEnabled);
        toggle(c2, y, third, () -> Text.literal("自主陪玩:" + onOff(fastDecisionEnabled)), () -> fastDecisionEnabled = !fastDecisionEnabled);
        toggle(c3, y, third, () -> Text.literal("自动撸树:" + onOff(woodEnabled)), () -> woodEnabled = !woodEnabled); y += 20;

        toggle(c1, y, third, () -> Text.literal("自动拾取:" + onOff(pickupEnabled)), () -> pickupEnabled = !pickupEnabled);
        toggle(c2, y, third, () -> Text.literal("自动收菜:" + onOff(cropsEnabled)), () -> cropsEnabled = !cropsEnabled);
        toggle(c3, y, third, () -> Text.literal("自动存储:" + onOff(storageEnabled)), () -> storageEnabled = !storageEnabled); y += 20;

        toggle(c1, y, third, () -> Text.literal("自动照明:" + onOff(lightEnabled)), () -> lightEnabled = !lightEnabled);
        toggle(c2, y, third, () -> Text.literal("自动钓鱼:" + onOff(fishEnabled)), () -> fishEnabled = !fishEnabled);
        toggle(c3, y, third, () -> Text.literal("打理菜地:" + onOff(farmEnabled)), () -> farmEnabled = !farmEnabled);

        int btnY = this.height - 24;
        int thirdBtn = (w - 8) / 3;
        addDrawableChild(ButtonWidget.builder(Text.literal("保存并应用"), b -> save()).dimensions(x, btnY, thirdBtn, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("皮肤选择器..."), b -> {
            if (this.client != null) this.client.setScreen(new SkinSelectorScreen(this, -1));
        }).dimensions(x + thirdBtn + 4, btnY, thirdBtn, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("取消"), b -> closeToGame()).dimensions(x + (thirdBtn + 4) * 2, btnY, thirdBtn, 18).build());
    }

    private static String onOff(boolean v) { return v ? "开" : "关"; }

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
        ElaraConfig cfg = ConfigManager.get();
        cfg.persona.skinTexture = skin1Field.getText().trim();
        cfg.persona.skinTextureForm2 = skin2Field.getText().trim();
        ElaraClient.reloadSkins();

        ClientPlayNetworking.send(new ConfigUpdatePayload(
            nameField.getText().trim(), skin1Field.getText().trim(), skin2Field.getText().trim(),
            llmUrl.getText().trim(), llmKey.getText().trim(), llmModel.getText().trim(), llmFastModel.getText().trim(),
            ttsUrl.getText().trim(), ttsSpeaker.getText().trim(), ttsInstruction.getText().trim(),
            ttsEnabled, fastDecisionEnabled,
            woodEnabled, pickupEnabled, cropsEnabled, storageEnabled, lightEnabled, fishEnabled, farmEnabled));
        closeToGame();
    }

    private void closeToGame() {
        if (this.client != null) this.client.setScreen(null);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 8, TITLE);
        label(ctx, nameField,      "角色名称 displayName");
        label(ctx, skin1Field,     "一形态自定义皮肤 (留空默认)");
        label(ctx, llmUrl,         "LLM 地址 baseURL");
        label(ctx, skin2Field,     "二形态自定义皮肤 (留空默认)");
        label(ctx, llmKey,         "LLM 密钥 apiKey");
        label(ctx, ttsUrl,         "Breeze TTS 地址 url");
        label(ctx, llmModel,       "主回复模型 model");
        label(ctx, ttsSpeaker,     "Breeze 音色 speaker");
        label(ctx, llmFastModel,   "快速决策模型 fastModel");
        label(ctx, ttsInstruction, "TTS 语气指令 (可选)");
    }

    private void label(DrawContext ctx, TextFieldWidget f, String text) {
        ctx.drawText(this.textRenderer, Text.literal(text), f.getX(), f.getY() - 9, LABEL, false);
    }
}
