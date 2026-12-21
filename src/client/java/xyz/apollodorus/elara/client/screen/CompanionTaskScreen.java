package xyz.apollodorus.elara.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import xyz.apollodorus.elara.net.TaskQueueActionPayload;
import xyz.apollodorus.elara.platform.ElaraPlatform;
import xyz.apollodorus.elara.screen.CompanionScreenData;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive Unified Task Queue Scheduler Screen:
 * <ul>
 *   <li>Live server-synced Task Queue with priority reordering (↑/↓), deletion (✕), and clear;</li>
 *   <li>One-click preset jobs (挖矿/砍树/收庄稼/烧炼/钓鱼/农田/逛逛/探路/清剿/建小屋/建哨塔/驻守/跟随);</li>
 *   <li>Custom Task Composer supporting any item, blueprint, or expedition mode with append or jump-to-front priority;</li>
 *   <li>100% unified with Elara's LLM {@code manage_task_queue} function calling tool!</li>
 * </ul>
 */
public class CompanionTaskScreen extends Screen {
    private static final int BG_CARD  = 0xEB151624;
    private static final int ROW_BG   = 0xCC22243A;
    private static final int ROW_ACT  = 0xDD322848;
    private static final int BORDER   = 0xFF5A4E7A;
    private static final int TITLE    = 0xFFFFCFE2;
    private static final int TEXT     = 0xFFF2F4FC;
    private static final int DIM      = 0xFFB0B6CC;
    private static final int GOLD     = 0xFFFFE082;
    private static final int ROW_H    = 22;

    private static final String[] CUSTOM_KINDS  = { "obtain", "mine", "chop", "build", "explore" };
    private static final String[] CUSTOM_LABELS = { "收集物品", "挖矿", "砍树", "建造蓝图", "探索远征" };
    private static final String[] CUSTOM_HINTS  = { "如: 钻石 / 铁锭", "留空即可", "留空即可", "cabin/tower/bridge", "roam/scout/raid" };

    private int entityId;
    private String activity;
    private List<String> rows;
    private int scrollOffset = 0;
    private int customKindIdx = 0;
    private String savedParamText = "";
    private String savedCountText = "16";

    private TextFieldWidget paramField;
    private TextFieldWidget countField;

    private int cardX, cardY, cardW, cardH;
    private int listX, listY, listW, maxVisibleRows;
    private int presetTopY, composerTopY;

    public CompanionTaskScreen(CompanionScreenData data) {
        this(data == null ? -1 : data.entityId(),
             data == null ? "闲着" : data.activity(),
             parse(data == null ? null : data.tasksData()));
    }

    private CompanionTaskScreen(int entityId, String activity, List<String> rows) {
        super(Text.literal("Elara · 任务队列调度"));
        this.entityId = entityId;
        this.activity = (activity == null || activity.isBlank()) ? "闲着" : activity;
        this.rows = new ArrayList<>(rows);
    }

    /** Called live when server sends {@link xyz.apollodorus.elara.net.TaskQueueSyncPayload}. */
    public void applySync(int syncEntityId, String newActivity, String tasksData) {
        if (this.entityId >= 0 && syncEntityId != this.entityId) return;
        this.entityId = syncEntityId;
        this.activity = (newActivity == null || newActivity.isBlank()) ? "闲着" : newActivity;
        this.rows = parse(tasksData);
        if (paramField != null) savedParamText = paramField.getText();
        if (countField != null) savedCountText = countField.getText();
        int maxScroll = Math.max(0, rows.size() - Math.max(1, maxVisibleRows));
        if (scrollOffset > maxScroll) scrollOffset = maxScroll;
        this.clearAndInit();
    }

    private static List<String> parse(String tasksData) {
        List<String> out = new ArrayList<>();
        if (tasksData != null && !tasksData.isBlank()) {
            for (String s : tasksData.split("\n")) if (!s.isBlank()) out.add(s);
        }
        return out;
    }

    @Override
    protected void init() {
        cardW = Math.min(410, this.width - 24);
        cardH = Math.min(278, this.height - 16);
        cardX = (this.width - cardW) / 2;
        cardY = (this.height - cardH) / 2;

        listX = cardX + 10;
        listW = cardW - 20;
        listY = cardY + 34;

        // Top right controls: 刷新 + 清空队列
        addDrawableChild(ButtonWidget.builder(Text.literal("刷新"), b -> sendAction("REFRESH", -1, "", "", 0))
            .dimensions(cardX + cardW - 102, cardY + 8, 38, 16).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("清空"), b -> sendAction("CLEAR", -1, "", "", 0))
            .dimensions(cardX + cardW - 60, cardY + 8, 48, 16).build());

        // Reserve bottom space for Presets (52px) + Custom Composer (44px) + Back button (24px)
        int reservedBottom = 132;
        int availListH = Math.max(ROW_H * 2, cardH - 34 - reservedBottom);
        maxVisibleRows = Math.max(2, Math.min(5, availListH / ROW_H));
        int maxScroll = Math.max(0, rows.size() - maxVisibleRows);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        int visible = Math.min(maxVisibleRows, Math.max(0, rows.size() - scrollOffset));
        for (int i = 0; i < visible; i++) {
            final int idx = scrollOffset + i;
            int ry = listY + i * ROW_H + 1;
            int bx = listX + listW - 76;
            addDrawableChild(ButtonWidget.builder(Text.literal("↑"), b -> sendAction("MOVE_UP", idx, "", "", 0))
                .dimensions(bx, ry, 22, 18).build());
            addDrawableChild(ButtonWidget.builder(Text.literal("↓"), b -> sendAction("MOVE_DOWN", idx, "", "", 0))
                .dimensions(bx + 24, ry, 22, 18).build());
            addDrawableChild(ButtonWidget.builder(Text.literal("✕"), b -> sendAction("CANCEL", idx, "", "", 0))
                .dimensions(bx + 48, ry, 26, 18).build());
        }

        if (rows.size() > maxVisibleRows) {
            int sy = listY + maxVisibleRows * ROW_H + 2;
            addDrawableChild(ButtonWidget.builder(Text.literal("▲ 上翻"), b -> {
                if (scrollOffset > 0) { scrollOffset--; preserveInputsAndRebuild(); }
            }).dimensions(listX, sy, 52, 15).build());
            addDrawableChild(ButtonWidget.builder(Text.literal("▼ 下翻"), b -> {
                if (scrollOffset < maxScroll) { scrollOffset++; preserveInputsAndRebuild(); }
            }).dimensions(listX + 56, sy, 52, 15).build());
        }

        // ---- Quick One-Click Presets (2 crisp rows) ----
        presetTopY = cardY + cardH - 122;
        int gap = 3;
        String[][] row1 = {
            {"挖矿×16", "mine", "", "16"},
            {"砍树×16", "chop", "", "16"},
            {"收庄稼",  "harvest", "", "1"},
            {"烧炼",    "smelt", "", "1"},
            {"钓鱼",    "fish", "", "60"},
            {"打理农田","farm", "", "1"}
        };
        addPresetRow(row1, presetTopY + 12, gap);

        String[][] row2 = {
            {"自由逛逛", "explore", "roam", "56"},
            {"前方探路", "explore", "scout", "72"},
            {"自主清剿", "explore", "raid", "80"},
            {"现代别墅", "build", "modern_villa", "0"},
            {"精致木屋", "build", "cozy_cottage", "0"},
            {"驻守",     "guard", "", "1"},
            {"跟随",     "follow", "", "1"}
        };
        addPresetRow(row2, presetTopY + 32, gap);

        // ---- Custom Task Composer ----
        composerTopY = cardY + cardH - 64;
        int cy = composerTopY + 12;
        int kindW = 64;
        int countW = 36;
        int addW = 58;
        int prioW = 54;
        int paramW = Math.max(60, listW - kindW - countW - addW - prioW - gap * 4);

        addDrawableChild(ButtonWidget.builder(Text.literal(CUSTOM_LABELS[customKindIdx]), b -> {
            customKindIdx = (customKindIdx + 1) % CUSTOM_KINDS.length;
            preserveInputsAndRebuild();
        }).dimensions(listX, cy, kindW, 18).build());

        paramField = new TextFieldWidget(this.textRenderer, listX + kindW + gap, cy, paramW, 18, Text.literal("参数"));
        paramField.setMaxLength(64);
        paramField.setText(savedParamText);
        paramField.setPlaceholder(Text.literal(CUSTOM_HINTS[customKindIdx]));
        addDrawableChild(paramField);

        countField = new TextFieldWidget(this.textRenderer, listX + kindW + gap + paramW + gap, cy, countW, 18, Text.literal("数量"));
        countField.setMaxLength(4);
        countField.setText(savedCountText);
        addDrawableChild(countField);

        int btnX = listX + kindW + gap + paramW + gap + countW + gap;
        addDrawableChild(ButtonWidget.builder(Text.literal("+ 加队列"), b -> submitCustom("ADD"))
            .dimensions(btnX, cy, addW, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("⚡插队"), b -> submitCustom("ADD_FRONT"))
            .dimensions(btnX + addW + gap, cy, prioW, 18).build());

        // Bottom Close Button
        addDrawableChild(ButtonWidget.builder(Text.literal("返回游戏"), b -> closeToGame())
            .dimensions(listX, cardY + cardH - 26, listW, 18).build());
    }

    private void addPresetRow(String[][] specs, int y, int gap) {
        int n = specs.length;
        int bw = (listW - gap * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            String label = specs[i][0];
            String kind  = specs[i][1];
            String param = specs[i][2];
            int count    = Integer.parseInt(specs[i][3]);
            int bx = listX + i * (bw + gap);
            int w = (i == n - 1) ? (listX + listW - bx) : bw;
            addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> sendAction("ADD", -1, kind, param, count))
                .dimensions(bx, y, w, 17).build());
        }
    }

    private void submitCustom(String action) {
        String kind = CUSTOM_KINDS[customKindIdx];
        String param = paramField != null ? paramField.getText().trim() : "";
        int cnt = 16;
        if (countField != null && !countField.getText().isBlank()) {
            try { cnt = Integer.parseInt(countField.getText().trim()); } catch (NumberFormatException ignored) {}
        }
        if ("obtain".equals(kind) && param.isBlank()) return;
        savedParamText = "";
        savedCountText = String.valueOf(cnt);
        sendAction(action, -1, kind, param, cnt);
    }

    private void sendAction(String action, int idx, String kind, String param, int count) {
        if (entityId >= 0) {
            ElaraPlatform.sendToServer(new TaskQueueActionPayload(entityId, action, idx, kind, param, count));
        }
    }

    private void preserveInputsAndRebuild() {
        if (paramField != null) savedParamText = paramField.getText();
        if (countField != null) savedCountText = countField.getText();
        this.clearAndInit();
    }

    private void closeToGame() {
        if (this.client != null) this.client.setScreen(null);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(cardX - 1, cardY - 1, cardX + cardW + 1, cardY + cardH + 1, BORDER);
        ctx.fill(cardX, cardY, cardX + cardW, cardY + cardH, BG_CARD);

        // Header
        ctx.drawTextWithShadow(this.textRenderer, this.title, cardX + 10, cardY + 8, TITLE);
        String statusStr = "状态: " + activity + "  |  排队: " + rows.size() + " 项";
        ctx.drawText(this.textRenderer, Text.literal(statusStr), cardX + 10, cardY + 21, DIM, false);

        // Queue rows background & labels
        int visible = Math.min(maxVisibleRows, Math.max(0, rows.size() - scrollOffset));
        if (rows.isEmpty()) {
            ctx.fill(listX, listY, listX + listW, listY + ROW_H * 2, ROW_BG);
            ctx.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("任务队列空空的~ 点下方快捷按钮或直接聊天交代多件事吧"),
                this.width / 2, listY + 16, DIM);
        } else {
            for (int i = 0; i < visible; i++) {
                int idx = scrollOffset + i;
                String row = rows.get(idx);
                boolean active = row.contains("进行中") || idx == 0;
                int ry = listY + i * ROW_H;
                ctx.fill(listX, ry, listX + listW, ry + ROW_H - 2, active ? ROW_ACT : ROW_BG);
                String prefix = active ? "▶ #" + (idx + 1) + " " : "  #" + (idx + 1) + " ";
                ctx.drawText(this.textRenderer, Text.literal(prefix + row),
                    listX + 6, ry + 6, active ? GOLD : TEXT, false);
            }
        }

        ctx.drawText(this.textRenderer, Text.literal("快捷排程（一键追加到队列，也可直接对话让她排多步任务）"),
            listX, presetTopY + 1, DIM, false);
        ctx.drawText(this.textRenderer, Text.literal("自定义任务（类型 · 物品/蓝图/模式 · 数量）"),
            listX, composerTopY + 1, DIM, false);

        super.render(ctx, mouseX, mouseY, delta);
    }
}
