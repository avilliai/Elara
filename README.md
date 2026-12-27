# Elara — Standalone AI Minecraft Companion (1.21.11 / 1.21.1 / 1.20.1 · Fabric & NeoForge)

一个独立、原创主题的 AI Minecraft 联机同伴模组：**Elara**（当前版本：`v0.6.1` · 同步支持 Minecraft `1.21.11 Fabric`、`1.21.1 Fabric / NeoForge`、`1.20.1 Fabric / NeoForge` · 单包自适应单人/多人服务器）。

> **在线文档站**：[https://elara-docs.vercel.app](https://elara-docs.vercel.app) ｜ **下载地址**：[GitHub Releases](https://github.com/avilliai/Elara/releases)

## 核心特性

1. **原创双形态外观、内置皮肤选择器与 6 格专属饰品栏**
   - 游戏内 3D 实时转体预览皮肤选择器（`换装` 按钮），支持拖拽外部 `64×64` `.png` 皮肤文件直接导入，自由定制一/二形态皮肤与角色名。
   - 穿戴护甲与副手装备享受完整护甲值、韧性与附魔加成，同时保持外观清爽不遮挡角色皮肤。
   - **54 格大箱子背包 + 6 格装备槽 + 6 格专属「饰品」槽位**：支持 Shift+左键自动入槽、完整 NBT/DataComponent 持久化与死亡/怀表保留。
   - **跨模组饰品兼容桥接（`AccessoryBridge`）**：原生兼容 **Artifacts 14.x（奇异饰品）**，运行时反射桥接 **Curios API** 与 **Relics API**，完整支持 **圣甲虫护符（Relics / Majrusz's Accessories / 灾变沙漠项链）**、**Relics 0.8–0.12**、**L_Ender's Cataclysm（灾变）Curios**、**Reliquary**、**Enigmatic Legacy**、**Fabric Trinkets / Wispforest Accessories** 及 RPG 属性饰品。

2. **一形态悬浮魔导书 · 二形态三书领域协同 · 3D 体积特效与妈妈模式**
   - **独立物理悬浮魔导书（`ArcaneGrimoireEntity`）**：带阻尼翻页、动态光带拖尾（AraTrail）与 3D 发光书页粒子特效；一形态由 1 本悬浮魔导书施法协同，二形态召唤 **3 本** 独立浮游魔导书自主环绕攻击敌对目标。
   - **平滑动作插值与内置 3D 体积特效引擎**：内置骨骼姿态平滑过渡、二形态飞行过弯自然侧倾、重击微顿帧与距离衰减镜头震动反馈；无需前置即可全端原生渲染 3D 弧形刀光、螺旋体积激光、八角折光星盘、空间裂隙、立体振翅星蝶与发光骨骼残影，并在 NeoForge 1.21.1 下提供可选 **Photon2 + LDLib2** 运行时桥接。
   - **一形态 · 晨星法师（Dawnstar Mage）**：优雅的远程与控场法术体系（`变奏登场`、`1A`–`5A`、`折光星镜` 1.6s 凝滞折射、`星蝶徊光` 3D 星蝶群攻与回复、`满回路·星枢裁决` 体积光柱、`星纱斥力`），20% 概率触发时停残影闪避反击。
   - **二形态 · 星穹觉醒（Astral Sovereign）**：高机动浮空战斗形态，支持凝视瞬移残影、`1A`–`6A 陨晶坠爆` + `裂穹星斩`（三段闪现空间裂隙同步引爆）+ `陨星裂地斩`（垂直螺旋下劈）+ `星穹华尔兹` + `星海终末域`（巨型旋转星盘、立体轨道星枪与超新星），40% 概率侧后方瞬闪残影反击。
   - **「妈妈模式」辅助套件（默认开启，配置页独立开关，独立内置 CD）**：低血量持续再生与抗性提升（150s CD）、负面状态净化与灭火并附带 3 秒免疫（35s CD）、高空坠落缓降保护（10s CD）、疾跑速度与跳跃提升（14s CD 无缝衔接）、怪物致死原地无损复活（180s CD，兼容 `keepInventory` 开关），以及赶路途中主动清剿周边敌对生物。
   - **独立双能量条与持久化**：状态跨死亡/怀表收回完整保留，阵亡召回经验消耗上限 10 级。

3. **第一人称电影级沉浸陪伴演出 & 居家日常互动**
   - **电影感动态镜头（`CameraMixin` + `ClientCinematicController`）**：水下 3D 自由潜水与氧气不足渡气拥吻、睡前晚安吻与并排侧卧入睡、清晨随机早餐、夜深在家牵手回屋、遗迹发现宝箱主动牵手带路（支持自动平滑跟走、上坡与搭路协同）。
   - **丰富主动交互（`Shift + 右键` 随时打开背包）**：
     - **坐下入怀抱**：靠近面对她按住潜行 0.8s 进入坐姿互动视角，右键摸头、左键轻挠互动；
     - **背后互动**：走到她身后可左键轻戳肩膀或右键从背后抱住她；
     - **7 套双向对视互动**：基于双向视野与独立冷却（拉手亲吻、叉腰埋怨、拥抱、求摸头、害羞偷瞄、擦灰、耳边悄悄话）；
     - **居家日常与丰富展示待机**：在自家空床附近可触发床上鸭子坐待机/看书与白天午睡（支持右键摸头/盖被子、左键叫醒），以及炉火烤手、窗边发呆、蹲下闻花、坐台阶晃腿；日常站立待机内置防重复洗牌轮换与翻书冷却控制，自然展现**指尖栖蝶、掌心星轨、星键轻奏、折光戏法、轻踏星辉、拂发听风、轻哼摇曳、伸懒腰**及二形态专属**星穹静浮**。
   - **动态 AI 与本地自然台词库**：接入 LLM 时实时生成鲜活口语对话，离线或无网络时自动无缝切换内置 51 类 7,952 条不重复自然生活台词库。

4. **统一任务队列、高阶建筑蓝图与整合包生存科技树**
   - **临时庇护所与高阶建筑引擎（`BuildStructureGoal` + `BlueprintManager`）**：自动拆解原木为木板，支持相对朝向楼梯/双格木门/半砖/灯笼/泳池注水与边建边合；内置 **现代豪华双层泳池别墅（`modern_villa`）**、**斜顶田园木屋（`cozy_cottage`）**、**和风庭院宅邸（`japanese_house`）**、**玻璃阳光温室（`greenhouse`）** 等蓝图。
   - **可视化任务队列面板（`任务`）**：与 AI 工具调用完全统一，支持 11 类任务严格 FIFO 串行执行、插队、调序与取消。
   - **递归前置规划器与整合包矿物过滤（`矿滤`）**：识别工具挖掘等级与熔炉冶炼链（挖铁 → 熔炉烧铁锭 → 合成铁镐 → 挖掘钻石/远古残骸）；远古残骸/钻石/绿宝石优先采集；原版默认排除铜/金/石英，模组矿支持按模组一键开关。

5. **双模型协同 AI、Mem0 RAG 长期记忆、Breeze TTS 语音与多人联机**
   - **双模型协同架构**：主模型负责对话与角色扮演，轻量模型负责意图决策与长期记忆提炼，支持自定义 OpenAI 兼容端点与响应校验重试。
   - **Mem0 架构 RAG 长期记忆**：支持 **Cloudflare Workers AI**（`@cf/baai/bge-m3`）与 **OpenAI 标准 `/embeddings`** 双向量服务商，余弦相似度 + BM25 + 时间衰减混合检索。
   - **Breeze TTS 语音队列与分级播报**：支持可调语音队列上限（1–6 条，队列满时自动取消陈旧合成）、日常语音触发概率（0%–100%，重要事件与直接对话固定播报）、自定义 `speaker` 及语音/音效独立音量滑块。
   - **单包同时兼容单人与多人服务器**：单人模式直接自然聊天，多人模式自动切换 `@` 唤醒并区分归属标签，保护服主配置权限；内置 Eridanus QQ 机器人桥接详见 [docs/ERIDANUS_BRIDGE.md](docs/ERIDANUS_BRIDGE.md)。

## 常用命令

| 命令 | 说明 |
| --- | --- |
| `/elara summon` | 召唤并绑定 Elara |
| `/elara come` / `/elara follow` / `/elara stop` | 召回跟随 / 原地待命 |
| `/elara status` | 查看生命、双能量条、印记、队列、饰品、好感与音量状态 |
| `/elara accessories` | 查看当前生效的全部饰品与属性/暴击/吸血/反伤加成 |
| `/elara queue [list\|clear]` | 查看或清空统一任务队列 |
| `/elara home` / `/elara garrison` | 设家 / 驻守当前区域 |
| `/elara mine [数量]` / `/elara chop [数量]` / `/elara harvest` | 挖矿 / 砍树 / 收菜 |
| `/elara obtain <物品> [数量]` / `/elara give <物品> [数量]` | 自动规划获取或递交物品 |
| `/elara avoid <物品>` / `/elara allow <物品>` | 快速排除或恢复特定矿物采集 |
| `/elara explore [roam\|scout\|raid] [距离]` | 自由探索 / 分头探路 / 清剿前方据点 |
| `/elara build <蓝图> [尺寸]` / `/elara learnbuild <名称>` | 建造预设建筑或学习玩家结构 |
| `/elara recipe <物品>` | 查询原版或整合包物品的递归合成链 |
| `/elara rag [status\|extract\|search <关键词>]` | 查看、提炼或检索 Mem0 RAG 长期记忆 |
| `/elara ult` | 手动进入二形态 |
| `/elara store` / `/elara release` / `/elara revive` | 收进/放出/唤回同行怀表 |
| `/elara bind <QQ号>` / `/elara unbind` / `/elara bridge` | 绑定 QQ 账号与查看 Eridanus 桥接状态 |
| `/elara reload` | 热重载 `config/elara.json` |
| `/elara bench_boss "<boss_id>" [秒数] [base\|netherite\|relics]` | 实机 Boss 战斗性能压测（支持灾变 `all_cataclysm`） |

## 多版本一键同步与构建

仓库以根目录 `src/`（`1.21.11` Fabric）为唯一主源，使用同步脚本一键生成并构建全部 5 个目标版本：

```bash
python tools/sync_versions.py --build
```

全部 5 个发布包将自动输出至 `dist/`：
- `dist/elara-fabric-1.21.11-0.6.1.jar`（Minecraft 1.21.11 Fabric）
- `dist/elara-fabric-1.21.1-0.6.1.jar`（Minecraft 1.21.1 Fabric）
- `dist/elara-neoforge-1.21.1-0.6.1.jar`（Minecraft 1.21.1 NeoForge）
- `dist/elara-fabric-1.20.1-0.6.1.jar`（Minecraft 1.20.1 Fabric）
- `dist/elara-neoforge-1.20.1-0.6.1.jar`（Minecraft 1.20.1 NeoForge）
