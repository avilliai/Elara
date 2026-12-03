# Elara — Standalone AI Minecraft Companion (Fabric 1.21.11)

一个独立、原创主题的 AI Minecraft 伴随少女模组：**Elara**。

## 核心特性

1. **原创双形态外观与星辉主题（保留完全自定义皮肤 & 人设）**
   - **一形态 · 晨星形态（Dawnstar）**：银冰蓝长卷发、金色星形发夹与雏菊侧发带、纯白冰蓝露肩礼服、单侧蓝丝带腿环，手持专属武器 **星铃法杖（Starbell Scepter）**。
   - **二形态 · 星穹觉醒（Astral Sovereign）**：展开 **星穹圣域（Astral Sanctuary）** 后优雅浮空，切换深邃星空蓝与香槟金星轨礼服、星辉蓝金双色瞳。
   - **完全可自定义**：在游戏内配置面板或 `config/elara.json` 中随时修改角色名 `persona.displayName`、一/二形态自定义皮肤 `persona.skinTexture` / `persona.skinTextureForm2`（支持本地 `.png` 路径与资源 ID）以及完整提示词 `llm.systemPrompt`。

2. **原创双形态星辉战斗模组 & 12 套同步骨骼动作**
   - **一形态 4A 连招 + E 技能**：`1A 星屑轻挥` → `2A 双星回旋` → `3A 星环定影` → `4A 落星连奏`（积攒 **星辉印记**）+ `Skill E 星纱庇护`（击退周身怪物并为玩家与 Elara 施加短暂加速与回复）。
   - **二形态 4A 连招 + E 技能**：`1A 星芒齐射`（追踪光矢）→ `2A 星轨交叉`（X 形星光斩）→ `3A 星阵聚光`（空中五芒星阵锁定连击）→ `4A 天穹星陨`（不破坏地形的星陨光柱）+ `Skill E 星河审判`（消耗 0~3 层星辉印记释放轨道星束齐射）+ `星闪折跃` 闪避反击。
   - **专属道具**：**星契棱晶（Astral Locket）**（右键召唤 / 收束暂歇 / 经验唤回）、**星铃法杖（Starbell Scepter）**、**星标（Star Beacon）**（投掷指路）、**星辉晶块（Starlight Crystal）**。

3. **真正“陪玩家玩”的双模型 AI 架构 & Breeze TTS**
   - **双模型分工**：主模型 `llm.model` 负责高质量人设对话与多轮工具调用（单轮最多连续 3 轮工具链）；轻量快速模型 `llm.fastModel` 负责自主协同决策器（`CompanionPlanner`）与后台长期记忆压缩。
   - **自主协同陪玩**：玩家下矿时自动照明与搭手挖矿、饥饿/受伤时主动递食物、上船时自动同行、附近有熔炉时顺手烧矿烤肉、打猎/收菜/钓鱼/回家睡床。
   - **Breeze TTS 语音**：原生对接 Breeze TTS `POST /tts`（JSON 请求返回 WAV 直播，按一/二形态自动适配语气指令）。

4. **Eridanus QQ 机器人联动桥接（服务器就绪）**
   - 内置 OneBot v11 WebSocket 客户端（对齐 `Eridanus/web/multi_platform_hub.py`）、可选本地 HTTP JSON API（`/api/v1/status|chat|command|memory|bindings`）、Outbound Webhook 及 `/elara bind <qq_id>` 跨端记忆绑定。详见 [docs/ERIDANUS_BRIDGE.md](docs/ERIDANUS_BRIDGE.md)。

## 常用命令

| 命令 | 说明 |
| --- | --- |
| `/elara summon` | 召唤并绑定 Elara |
| `/elara follow` / `/elara stop` | 跟随 / 原地待命 |
| `/elara home` / `/elara garrison` | 设家 / 驻守当前区域 |
| `/elara mine [数量]` / `/elara chop [数量]` / `/elara harvest` | 挖矿 / 砍树 / 收菜 |
| `/elara obtain <物品> [数量]` / `/elara give <物品> [数量]` | 获取或递交物品 |
| `/elara ult` | 手动展开星穹圣域（二形态） |
| `/elara store` / `/elara release` / `/elara revive` | 收进/放出/唤回星契棱晶 |
| `/elara bind <QQ号>` / `/elara unbind` / `/elara bridge` | 绑定 QQ 账号（Eridanus 跨端记忆）与查看桥接状态 |
| `/elara reload` | 热重载 `config/elara.json` 与桥接服务 |

## 构建

```bash
./gradlew build
```

产物位于 `lib/elara-0.1.0.jar`，连同 Fabric Loader 0.19+ 与 Fabric API 放入 `.minecraft/mods/` 即可。
