# Elara — Standalone AI Minecraft Companion (Fabric 1.21.11)

一个独立、原创主题的 AI Minecraft 联机同伴模组：**Elara**（当前版本：`v0.2.0` · Minecraft `1.21.11` Fabric）。

## 核心特性

1. **原创双形态外观、内置皮肤选择器与隐形护甲加成**
   - 支持游戏内 3D 实时转体预览皮肤选择器（`换装` 按钮），支持拖拽外部 `64×64` `.png` 皮肤文件直接导入，自由定制一/二形态皮肤与角色名。
   - 穿戴护甲与副手盾牌/不死图腾可享受完整护甲值、韧性与附魔加成，且护甲渲染隐藏不遮挡皮肤。
   - 54 格大箱子容量背包 + 6 格装备槽。

2. **原创双形态星光战斗模组 & 独立双能量条**
   - **一形态 · 晨星形态（Dawnstar）**：`1A 星屑轻挥` → `2A 双星回旋` → `3A 星环定影` → `4A 落星连奏` + 自动释放技能「星纱庇护」；20% 概率闪避反击。
   - **二形态 · 星穹觉醒（Astral Sovereign）**：原地平滑升空、防卡天花板/防沉水悬浮、`1A 星芒齐射` → `2A 星轨交叉` → `3A 三连星矛` → `4A 苍穹星枪`（高能斜向光枪）+ 自动释放技能「星河审判」；40% 概率瞬移闪避反击，瞬移带抬手凝视与路标光柱前摇。
   - **独立技能能量条 & 跨死亡/收回持久化**：终结技充能与技能能量条独立充能并实时显示在面板顶部，死亡与「同行怀表」收回/放出时完整保留。
   - **专属道具**：**同行怀表（Astral Locket）**（召唤 / 收起休息 / 唤回）、**星铃法杖（Starbell Staff）**、**星标（Star Beacon）**（投掷指路）。

3. **生存科技树规划、稀有矿优先与整合包兼容矿物过滤**
   - **递归前置规划器 & 实体熔炉烧炼**：看见钻石/远古残骸等高阶矿石时，自动规划并执行「挖铁 → 8 圆石造熔炉 → 挖煤作燃料 → 放置实体熔炉烧制铁锭 → 合成铁镐 → 回头挖矿」完整链路；内置通用整合包配方解析器（`ModpackRecipeInspector`）。
   - **稀有矿绝对优先 & 多角度洞穴视野**：优先挖掘可见远古残骸 / 钻石 / 绿宝石（豁免冷却，`5×5×5` 深度连脉不漏矿，联机共享玩家视野与转角多角度探测）。
   - **整合包兼容矿物过滤界面（`矿滤`）**：运行时动态发现全部原版与模组矿物，原版默认排除铜/金/石英，**所有非原版模组矿默认排除**，可在游戏内按名称/模组 ID 搜索并一键开关。
   - **自主远征、建筑蓝图与地形应对**：支持自由漫游（`roam`）、分头探路（`scout`）、清剿据点（`raid`），支持小屋/塔楼/桥梁/阶梯等参数化建筑与学习玩家结构，下界/高空垂直垫方块与自动缓冲防摔。

4. **双模型协同 AI、Mem0 RAG 长期记忆、Breeze TTS 与独立音量控制**
   - **双模型分工 & 降级重试**：主模型 `llm.model` 负责高质量人设对话，轻量决策模型 `llm.fastModel` 负责自主协同决策、工具路由与 Mem0 记忆提炼；自动拦截网关降级模型（如 `ministral-3-3b`）并重试/自动旁路。
   - **Mem0 架构 RAG 长期记忆**：支持 **Cloudflare Workers AI**（如 `@cf/baai/bge-m3`）与 **OpenAI 标准 `/embeddings`** 双向量服务商，结合余弦相似度 + 中英文 BM25 + 时间衰减混合检索，按存档与玩家持久化存储真正共同经历的记忆。
   - **Breeze TTS & 独立双音量滑块**：支持透传任意自定义 `speaker`，游戏内配置界面提供 **语音音量（0%–200%）** 与 **技能音效音量（0%–200%）** 两条独立滑动条。
   - **Eridanus QQ 机器人桥接**：内置 OneBot v11 WebSocket / 本地 HTTP API / Webhook，详见 [docs/ERIDANUS_BRIDGE.md](docs/ERIDANUS_BRIDGE.md)。

## 常用命令

| 命令 | 说明 |
| --- | --- |
| `/elara summon` | 召唤并绑定 Elara |
| `/elara come` / `/elara follow` / `/elara stop` | 召回跟随 / 原地待命 |
| `/elara status` | 查看生命、双能量条、印记、好感与音量状态 |
| `/elara home` / `/elara garrison` | 设家 / 驻守当前区域 |
| `/elara mine [数量]` / `/elara chop [数量]` / `/elara harvest` | 挖矿 / 砍树 / 收菜 |
| `/elara obtain <物品> [数量]` / `/elara give <物品> [数量]` | 自动规划获取或递交物品 |
| `/elara avoid <物品>` / `/elara allow <物品>` | 快速排除或恢复特定矿物采集 |
| `/elara explore [roam\|scout\|raid] [距离]` | 自由逛逛 / 分头探路 / 清剿前方据点 |
| `/elara build <蓝图> [尺寸]` / `/elara learnbuild <名称>` | 建造预设建筑或学习玩家结构 |
| `/elara recipe <物品>` | 查询原版或整合包物品的递归合成链 |
| `/elara rag [status\|extract\|search <关键词>]` | 查看、提炼或调试检索 Mem0 RAG 长期记忆 |
| `/elara ult` | 手动进入认真作战状态（二形态） |
| `/elara store` / `/elara release` / `/elara revive` | 收进/放出/唤回同行怀表 |
| `/elara bind <QQ号>` / `/elara unbind` / `/elara bridge` | 绑定 QQ 账号与查看 Eridanus 桥接状态 |
| `/elara reload` | 热重载 `config/elara.json` |

## 构建

```bash
./gradlew build
```

产物位于 `build/libs/elara-0.2.0.jar`，连同 Fabric Loader 与 Fabric API 放入 Minecraft `1.21.11` 的 `mods/` 目录即可。
