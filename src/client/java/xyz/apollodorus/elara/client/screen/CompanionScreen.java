package xyz.apollodorus.elara.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreens;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.screen.CompanionScreenData;
import xyz.apollodorus.elara.screen.CompanionScreenHandler;
import xyz.apollodorus.elara.screen.ModScreens;

/**
 * Expanded 54-Slot Companion Panel (`200 x 244`):
 * Left equipment column + {@code 9x6} Double-Chest backpack + player inventory + quick-action buttons.
 */
public class CompanionScreen extends HandledScreen<CompanionScreenHandler> {
    private static final int PANEL    = 0xF0141420;
    private static final int SLOT_BG  = 0xFF252638;
    private static final int SLOT_HL  = 0xFF464A6A;
    private static final int TEXT     = 0xFFEDF2FA;
    private static final int TEXT_DIM = 0xFFAAB4CA;
    private static final int HEART    = 0xFFE86A9A;
    private static final int BAR_BG   = 0xFF34364E;
    private static final int HP_GOOD  = 0xFF7FE07F;
    private static final int HP_WARN  = 0xFFE8C24A;
    private static final int HP_LOW   = 0xFFE05A5A;

    public CompanionScreen(CompanionScreenHandler handler, PlayerInventory inv, Text title) {
        super(handler, inv, title);
        this.backgroundWidth = 200;
        this.backgroundHeight = 244;
    }

    @Override
    protected void init() {
        super.init();
        int bw = 58, bh = 16, gap = 5;
        int bx = this.x + (this.backgroundWidth - (bw * 3 + gap * 2)) / 2;
        int by = this.y + 222;
        int eid = this.handler.data() != null ? this.handler.data().entityId() : -1;
        addDrawableChild(ButtonWidget.builder(Text.literal("换装皮肤"),
                b -> { if (this.client != null) { if (this.client.player != null) this.client.player.closeHandledScreen(); this.client.setScreen(new SkinSelectorScreen(null, eid)); } })
            .dimensions(bx, by, bw, bh).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("接口配置"),
                b -> { if (this.client != null) { if (this.client.player != null) this.client.player.closeHandledScreen(); this.client.setScreen(new CompanionConfigScreen()); } })
            .dimensions(bx + bw + gap, by, bw, bh).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("任务列表"),
                b -> { if (this.client != null) { if (this.client.player != null) this.client.player.closeHandledScreen(); this.client.setScreen(new CompanionTaskScreen(this.handler.data())); } })
            .dimensions(bx + (bw + gap) * 2, by, bw, bh).build());
    }

    @Override
    protected void drawBackground(DrawContext ctx, float delta, int mouseX, int mouseY) {
        int px = this.x, py = this.y;
        ctx.fill(px, py, px + this.backgroundWidth, py + this.backgroundHeight, PANEL);

        for (Slot slot : this.handler.slots) {
            int sx = px + slot.x, sy = py + slot.y;
            ctx.fill(sx - 1, sy - 1, sx + 17, sy + 17, SLOT_HL);
            ctx.fill(sx, sy, sx + 16, sy + 16, SLOT_BG);
        }

        CompanionScreenData d = this.handler.data();
        int aff = d == null ? 0 : d.affection();
        ctx.drawText(this.textRenderer, this.title, px + 8, py + 5, TEXT, false);

        ElaraEntity elara = companionEntity();
        if (elara != null) {
            float max = elara.getMaxHealth();
            int cur = Math.max(0, (int) Math.ceil(elara.getHealth()));
            float frac = max > 0 ? elara.getHealth() / max : 0f;
            int hpColor = frac <= 0.3f ? HP_LOW : (frac < 1.0f ? HP_WARN : HP_GOOD);
            String hp = "HP " + cur + "/" + (int) Math.ceil(max);
            int w = this.textRenderer.getWidth(hp);
            ctx.drawText(this.textRenderer, Text.literal(hp), px + this.backgroundWidth - 8 - w, py + 5, hpColor, false);
        }

        int barX = px + 8, barY = py + 15, barW = 184, barH = 3;
        ctx.fill(barX, barY, barX + barW, barY + barH, BAR_BG);
        int filled = MathHelper.clamp(aff * barW / 100, 0, barW);
        ctx.fill(barX, barY, barX + filled, barY + barH, HEART);

        String info = "♥" + aff + " " + ElaraEntity.tierFor(aff);
        if (d != null && d.activity() != null && !d.activity().isBlank()) info += " · " + d.activity();
        ctx.drawText(this.textRenderer, Text.literal(info), barX, py + 19, TEXT_DIM, false);
    }

    @Override
    protected void drawForeground(DrawContext ctx, int mouseX, int mouseY) {
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        this.drawMouseoverTooltip(ctx, mouseX, mouseY);
    }

    private ElaraEntity companionEntity() {
        CompanionScreenData d = this.handler.data();
        if (d == null || this.client == null || this.client.world == null) return null;
        return this.client.world.getEntityById(d.entityId()) instanceof ElaraEntity elara ? elara : null;
    }

    public static void register() {
        HandledScreens.register(ModScreens.COMPANION, CompanionScreen::new);
    }
}
