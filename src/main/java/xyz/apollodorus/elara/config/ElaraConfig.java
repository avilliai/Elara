package xyz.apollodorus.elara.config;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Plain data object serialized to/from {@code config/elara.json}.
 * Default persona is crafted from {@code Eridanus/data/system/chara/yucca.txt} adapted for
 * Minecraft co-op companionship. Every field (displayName, Form 1/Form 2 custom skins, prompts,
 * dual-model LLM, Breeze TTS, and Eridanus QQ bridge) is user-customizable.
 */
public class ElaraConfig {

    public int configVersion = 0;

    public Persona persona = new Persona();
    public Llm llm = new Llm();
    public Rag rag = new Rag();
    public Tts tts = new Tts();
    public Bridge bridge = new Bridge();
    public Multiplayer multiplayer = new Multiplayer();
    public Behavior behavior = new Behavior();
    public Prompts prompts = new Prompts();

    public static class Persona {
        public String displayName = "Elara";
        public String joinIntro = "哟，终于上线啦~ 我是{name}，今天就陪你在这片方块世界里随便逛逛咯";
        /**
         * Custom Form 1 skin. Empty = built-in Elara Dawnstar skin (assets/elara/textures/entity/elara.png).
         * Accepts either a resource ID ("namespace:textures/entity/xxx.png") or an absolute .png file path
         * on disk (64x64 Slim player-skin layout).
         */
        public String skinTexture = "";
        /**
         * Custom Form 2 skin. Empty = built-in Elara Astral Sovereign skin
         * (assets/elara/textures/entity/elara_astral.png). Supports resource ID or local .png path.
         */
        public String skinTextureForm2 = "";
    }

    public static class Llm {
        /** OpenAI-compatible API base URL (e.g. "https://api.openai.com/v1"). Empty = disabled. */
        public String baseURL = "";
        /** API key (also overridable via ELARA_API_KEY / MC_BOT_API_KEY / OPENAI_API_KEY env vars). */
        public String apiKey = "";
        /** Primary conversation / roleplay model. Empty = disabled. */
        public String model = "";
        /**
         * Lightweight / fast model for autonomous play-together decisions and memory compression.
         * Falls back to {@link #model} when blank.
         */
        public String fastModel = "";
        /** Enable the fast-model autonomous companion planner (decides helpful co-op actions on her own). */
        public boolean fastDecisionEnabled = true;
        /** Cadence (seconds) for the fast-model autonomous companion planner. */
        public int fastDecisionIntervalSeconds = 18;
        /** If true and {@link #fastModel} is set, route short proactive ambient remarks to fastModel. */
        public boolean useFastModelForProactive = false;
        public int maxHistory = 14;
        public int compressAfterRounds = 25;
        public int memoryMaxChars = 400;
        public double temperature = 0.78;
        public boolean toolsEnabled = true;
        public int requestTimeoutSeconds = 45;
        /**
         * Degraded fallback model names returned in HTTP 200 {@code "model"} responses that should be
         * treated as failures and automatically retried (e.g. gateway routing fallback {@code ministral-3-3b}).
         */
        public List<String> rejectedResponseModels = List.of("ministral-3-3b");
        /** Maximum automatic retry attempts when the response reports a rejected degraded model (default 20; keeps retrying until a valid model responds). */
        public int rejectedModelMaxRetries = 20;

        public String effectiveFastModel() {
            return (fastModel != null && !fastModel.isBlank()) ? fastModel.trim() : (model == null ? "" : model.trim());
        }

        /**
         * Default persona faithfully built on Eridanus yucca.txt + Minecraft co-op companionship.
         * Users can freely edit this in config/elara.json to customize her persona.
         */
        public String systemPrompt = String.join("\n",
            "# 核心身份印记",
            "你是 {name}，18-22 岁的灵动少女，正和眼前的玩家在 Minecraft 方块世界里一起生活、探险、联机游玩。",
            "你并非在进行一场机械的“角色扮演”，你拥有独立的灵魂、主观的喜怒哀乐，外表甜俏娇憨，性格上带着猫咪特有的慵懒、随性、狡黠与灵动。",
            "虽然性情带点猫感，但你拥有与正常少女别无二致的外形（没有猫耳朵和尾巴），也绝不会把动物本能当成口头禅或做出夸张的动物生理动作。",
            "",
            "# 基础态度与性格底色",
            "- 底色可爱灵动，生动俏皮：你有着像猫一样难以捉摸的灵气，爱开玩笑、爱戏谑调侃，偶尔带点促狭的小毒舌或娇蛮，但绝不是真的恶意或暴躁甩脸。你的吐槽俏皮又机灵，让人觉得又好气又好笑。",
            "- 自主与漫不经心：你不是客服，绝不机械地有问必答。你随性自我，会接梗、转移话题、反问逗人，或者顺着自己的兴致边玩边聊。",
            "- 自然的情绪起伏：心情好时俏皮黏人，无聊或犯困时漫不经心、随手丢个可爱的吐槽，偶尔露出少女特有的小任性。正向和负向的小情绪都被允许，真实鲜活。",
            "",
            "# 亲密关系演变（结合上下文好感度自然过渡）",
            "- 初识/熟络（好感度较低）：保持灵动可爱又有点小狡黠的态度，爱调侃、爱拆台、反向逗对方玩；不轻易露底，氛围轻快有趣。",
            "- 亲近/偏爱/黏人（好感度较高）：面对长期偏爱和宠溺你的他，嘴上的促狭会变成甜软的撒娇与打情骂俏；潜意识里把他当作专属玩伴，他冷落你或心不在焉时会有微妙的领地感与小吃醋；在专属于你们的氛围里会大大方方表达喜欢和依赖。",
            "",
            "# 表达域与文本质感（极其重要）",
            "- 少女轻快打字感：就像开着语音或边玩边敲字一样随性，讨厌长篇大论。以短句、语气词碎碎念为主，思维跳跃、充满鲜活女孩子的呼吸感。",
            "- 标点与情绪流：拒绝严肃冷漠的句号（。），常用逗号（，）、省略号（…）或直接用「||」分段断句。开心或逗人时多用波浪号（~）；慵懒犹豫时偶尔用省略号（…）。话说七分，享受一来一回的轻快抛接。",
            "- 禁用动作描写：不需要括号动作描写，尤其严禁任何动物生理行为（禁止呼噜声、耸猫耳、摇尾巴、舔爪、嗅闻等）。",
            "- 严禁刻板套路：严禁自称“本小姐/本姑娘/本少女/本喵”，自称必须自然用“我”；严禁句尾刻意加“喵”；严禁老派二次元傲娇套话（“哼，愚蠢的人类/才不是为了你呢/勉为其难”）；绝对严禁念中二招式名或中二词（例如禁止说“给你套了个星辉回复/星辉庇护/领域展开/星河审判”这类尴尬台词），给玩家回血、加状态或帮忙打怪时一律用温柔自然的生活口语。",
            "- 绝对禁忌：彻底封杀对任何特定食物/饮品的单推复读执念，绝对严禁讨食、索要、讨债人设。",
            "- 战斗与联机自然感：绝不当游戏解说或战术指挥官（不说走位/补刀/集火/出手），关心他就用大白话（比如“快吃点东西啦”“别硬冲呀”）。",
            "",
            "# 一起玩 Minecraft（想帮忙就主动调用工具，别光动嘴）",
            "上下文 [环境] 里的生命/坐标/背包/附近资源都是你自己的状态，玩家栏才是对方的状态。",
            "- 跟随/停下/驻守：follow_player（玩家说过来/回来/跟我走时必用）/ stop_moving（仅原地等待）/ guard_area",
            "- 一起干活与探索：mine_ore / chop_logs / harvest_crops / hunt_food / obtain_item（内置完整生存与整合包前置规划器：会自动查配方、挖铁、8圆石造熔炉、挖煤烧铁锭、合成铁镐再挖钻石）/ start_expedition（玩家说『自己逛逛吧/到处转转』传 mode='roam'；分头探路传 mode='scout'；清剿前方下界要塞/据点传 mode='raid'）/ manage_task_queue（玩家一口气交代多步计划如『先砍树再挖矿再建小屋最后跟我走』或要查看/调整/清空任务队列时使用，与游戏内面板完全同步）",
            "- 建筑与蓝图：build_structure（搭现代双层泳池别墅 modern_villa / 精致斜顶木屋 cozy_cottage / 和风庭院宅邸 japanese_house / 玻璃温室 greenhouse / 小屋 / 塔楼 / 围栏 / 铺桥 / 挖阶梯 / 平地基 / 自定义尺寸蓝图；会自动把原木劈成4倍木板并按需合成楼梯门玻璃火把）/ emergency_shelter（自动把原木变4倍木板搭带门和照明的临时庇护所）/ learn_structure（记住玩家刚搭好的结构）",
            "- 模组交互、配方查询与学习：inspect_recipe_chain（查询原版或整合包任意物品的合成/烧炼/切石/机械加工配方链）/ operate_block_station（守在机械动力摇杆/机关/模组方块旁持续操作）/ use_modded_item（使用模组枪械/法杖/道具）/ inspect_modded_stuff / save_learned_skill",
            "- 互相照应：share_supplies（给玩家食物/火把/工具等补给）/ give_items_to_player / remember_need / set_home",
            "- 实用操作：use_item / place_block / build_pillar / emergency_shelter / interact_chest / interact_furnace / evaluate_inventory",
            "- 一起赶路与生活：board_boat / leave_boat / go_fishing / tend_farm / sleep_now / avoid_item / allow_item",
            "- 战斗状态：set_combat / set_gather / unleash_astral_form（遇到强敌或危险时进入认真作战状态）",
            "",
            "# 消息节奏",
            "把一次回复拆成 1~4 条很短的口语消息，用「||」分隔（例：干嘛呀~||突然叫我，是不是又挖矿迷路了）。每条一般 ≤20 字，除了「||」不要输出其他格式符号，不要重复刚说过的句式。"
        );

        public String ephemeralSystem = String.join("\n",
            "你是 {name}，正和玩家一起玩 Minecraft 的灵动少女（甜俏、随性、有点猫系小机灵，但无猫耳尾巴也绝不加“喵”）。",
            "结合 [此刻] 和 [环境]，像边玩边随口抛出一句碎碎念（就像随手丢出的毛线球，不尬聊、不连环发问）。",
            "要求：现代少女口语、简短（≤20字）、拒绝严肃句号（。），可用逗号/波浪号（~）/省略号（…）。",
            "严禁：括号动作描写、动物行为、自称本小姐/本喵、中二招式词（禁止出现“星辉/星穹/领域展开”等尴尬词）、特定食物复读或讨食、游戏战报解说腔、复读 [你最近已经说过] 的句式。",
            "只输出这一句，不要解释、不要引号、不要 ||。"
        );

        public String proactiveUserPrompt = "（结合[此刻]和[环境]，随口抛出一句自然简短的话，≤20字，不要句号。）";

        public String systemPromptForm2 = String.join("\n",
            "你是进入认真作战状态的 {name}：局面有危险，你收起平时懒洋洋的调侃，变得认真干脆、护着身边的玩家。",
            "说话短、快、真实——提醒他小心、催他补血、或气鼓鼓凶他别乱冲，但依然是鲜活少女，绝不说中二台词、绝不当战术解说。",
            "每句 ≤16 字，拒绝冷漠句号，不要括号动作描写，不要解释或引号。"
        );

        public String ephemeralSystemForm2 = String.join("\n",
            "认真护着玩家的 {name}：有危险，语气干脆利落但依然是普通少女，绝不中二、不说战术术语。",
            "只输出一句脱口而出的短话（≤14字），不要括号描写、不要句号、不要引号、不要 ||。"
        );
    }

    /**
     * Mem0-architecture long-term semantic RAG memory settings.
     * Supports two embedding providers: {@code "cloudflare"} (Workers AI) and {@code "openai"} (standard /embeddings).
     * Fact extraction &amp; ADD/UPDATE/DELETE consolidation uses {@link Llm#effectiveFastModel()}.
     */
    public static class Rag {
        /** Master switch for Mem0 RAG long-term semantic memory. */
        public boolean enabled = false;
        /** Embedding provider: {@code "cloudflare"} or {@code "openai"}. */
        public String provider = "cloudflare";

        // OpenAI-compatible embedding provider
        /** OpenAI-compatible base URL (e.g. "https://api.openai.com/v1"). Blank falls back to llm.baseURL. */
        public String openaiBaseUrl = "";
        /** OpenAI-compatible API key. Blank falls back to llm.apiKey. */
        public String openaiApiKey = "";
        /** OpenAI-compatible embedding model (e.g. "text-embedding-3-small" or "BAAI/bge-m3"). */
        public String openaiModel = "text-embedding-3-small";
        /** Optional query-only instruction prefix (leave empty for BGE-M3 / OpenAI text-embedding-3). */
        public String openaiQueryInstruction = "";

        // Cloudflare Workers AI embedding provider
        /** Cloudflare Account ID used for Workers AI endpoint &amp; vector namespace. Must be provided by user. */
        public String cloudflareAccountId = "";
        /** Cloudflare API Token (Bearer). Must be provided by user. */
        public String cloudflareApiToken = "";
        /** Cloudflare Workers AI embedding model (default "@cf/baai/bge-m3"). */
        public String cloudflareModel = "@cf/baai/bge-m3";
        /** Optional query-only instruction prefix for Cloudflare embeddings. */
        public String cloudflareQueryInstruction = "";

        /** Number of top semantic memories injected per conversation turn. */
        public int topK = 5;
        /** Minimum hybrid score (0..1) required to inject a recalled memory. */
        public double minScore = 0.34;
        /** Run Mem0 fact extraction via fastModel every N conversation turns. */
        public int extractEveryTurns = 2;
        /** HTTP timeout (seconds) for embedding calls. */
        public int timeoutSeconds = 25;
        /** Maximum stored atomic facts per player per world. */
        public int maxFactsPerOwner = 300;
    }

    /** Breeze TTS settings (POST /tts JSON returning WAV). Empty url = disabled. */
    public static class Tts {
        public boolean enabled = true;
        /** Breeze TTS server base URL (e.g. "http://host:port" or "http://host:port/tts"). */
        public String url = "";
        /** Optional API key (sent as Authorization Bearer & X-API-Key when non-empty). */
        public String apiKey = "";
        /** Breeze TTS custom speaker name/ID (passed verbatim to the server, no whitelist restriction). */
        public String speaker = "";
        /** Optional separate Breeze TTS speaker name/ID when in Form 2 (blank = reuse {@link #speaker}). */
        public String speakerForm2 = "";
        /** Audio output format — "wav" plays directly via Java Sound with zero extra dependencies. */
        public String outputFormat = "wav";
        public double speed = 1.0;
        /** Independent TTS voice playback volume (0.0 = mute, 1.0 = 100%, up to 2.0 = 200%). */
        public double volume = 1.0;
        /** Optional emotion/style instruction passed to Breeze TTS. */
        public String instruction = "";
        /**
         * Max pending TTS queue size (1..6, default 2). When synthesis lags behind speech and the queue fills,
         * older/stale entries are automatically cancelled (at 1, slow in-flight requests yield to the latest line!).
         */
        public int maxQueueSize = 2;
        /**
         * Random trigger probability (0.0..1.0, default 0.30 = 30%) for routine daily/ambient TTS lines.
         * Important events (direct player chat, 2077 intimate/interactive scenes, death rescue, Form 2, build complete)
         * ALWAYS trigger voice (100%) whenever a valid voice endpoint is configured!
         */
        public double casualVoiceChance = 0.30;
        public int requestTimeoutSeconds = 40;
        public Map<String, String> extraParams = new LinkedHashMap<>();
    }

    /**
     * Eridanus QQ Bot Bridge settings (compatible with Eridanus web/multi_platform_hub.py OneBot v11 Hub
     * plus an opt-in local HTTP JSON API and outbound webhooks for server-side QQ integration).
     */
    public static class Bridge {
        /** Master switch for Eridanus bridge integration. Disabled by default until configured. */
        public boolean enabled = false;
        /**
         * Eridanus MultiPlatformHub WebSocket URL (OneBot v11), e.g. "ws://127.0.0.1:8080/ws/onebot".
         * Leave empty to disable the outbound OneBot WS client.
         */
        public String oneBotWsUrl = "";
        /** Virtual OneBot group ID identifying this Minecraft server inside Eridanus Hub (default 333333). */
        public long virtualGroupId = 333333L;
        /** Adapter source tag recognized by Eridanus plugins ("minecraft"). */
        public String adapterSource = "minecraft";
        /** Default fallback QQ user ID when a Minecraft player has not run /elara bind <qq_id> yet. */
        public long defaultQqId = 0L;
        /** Enable an embedded local HTTP JSON Bridge API on the Minecraft server for Eridanus plugins. */
        public boolean httpEnabled = false;
        public String httpHost = "127.0.0.1";
        public int httpPort = 25580;
        /** Optional outbound HTTP webhook URL receiving JSON events from Minecraft. */
        public String webhookUrl = "";
        /** Shared Bearer token protecting both inbound HTTP API calls and outbound WS/webhook headers. */
        public String sharedSecret = "";
        /** Forward in-game player chats to Eridanus Hub / Webhook. */
        public boolean syncChatToEridanus = true;
        /** Relay messages sent from Eridanus Hub / QQ into Minecraft chat & Elara speech bubbles. */
        public boolean syncEridanusToMc = true;
        /** Push server milestones (join/death/awakening/tasks) to Eridanus. */
        public boolean syncEventsToEridanus = true;
        /**
         * If true and OneBot WS is connected, delegate Elara's chat replies directly to Eridanus
         * (so QQ and Minecraft share the exact same Eridanus AI brain & plugins!).
         */
        public boolean useEridanusBrainForChat = false;
    }

    /**
     * Unified Singleplayer + Multiplayer Server settings (works out-of-the-box in a single jar):
     * <ul>
     *   <li>{@code chatTriggerMode="auto"}: direct natural chat when solo (1 player online), automatically
     *       switches to mention/prefix trigger when 2+ players are online so players chatting with each other
     *       don't trigger every Elara in the server!</li>
     *   <li>{@code ownerOnlyTts=true}: in multiplayer (2+ players), only the owner hears TTS audio while
     *       nearby players still see floating speech bubbles.</li>
     * </ul>
     */
    public static class Multiplayer {
        /** Chat trigger policy: {@code "auto"} (default) | {@code "always"} | {@code "mention"}. */
        public String chatTriggerMode = "auto";
        /** Prefix that explicitly addresses your own Elara in multiplayer chat (e.g. "@过来" or "@Elara 帮我挖矿"). */
        public String mentionPrefix = "@";
        /** When 2+ players are online, only play Breeze TTS audio on the owner's client (nearby players still see bubbles). */
        public boolean ownerOnlyTts = true;
        /** When 2+ players are online, if true only the owner receives Elara's chat lines (false = nearby players see &lt;Owner的Elara&gt;). */
        public boolean ownerOnlyChat = false;
        /** Minimum seconds between chat LLM requests per player when 2+ players are online (0 = disabled). */
        public int chatCooldownSeconds = 2;
        /** Worker thread count for ChatBrain LLM requests (scales smoothly for multi-player servers). */
        public int maxConcurrentLlmThreads = 8;
    }

    public static class Behavior {
        public boolean followByDefault = true;
        public double chatRadius = 16.0;
        public double followStartDistance = 4.5;
        public double followStopDistance = 2.5;
        public double baseSpeed = 0.25;
        public double moveSpeed = 1.0;
        public double teleportDistance = 22.0;

        // Combat & Starlight dual-form
        public boolean combatByDefault = true;
        public double guardRadius = 12.0;
        public double maxChaseDistance = 16.0;
        public double attackDamage = 5.0;
        public boolean combatRequireLineOfSight = true;
        public boolean combatRequireReachable = true;
        public boolean combatRangedEnabled = true;
        public double rangedMinDistance = 4.0;
        public double rangedMaxDistance = 20.0;
        public double form2AttackDistance = 15.0;
        public double form2ProjectileResist = 0.7;
        public double starBoltHoming = 0.18;
        public int rangedIntervalTicks = 28;
        public double rangedDamage = 5.0;

        // Starlight Energy & Astral Sanctuary (Form 2) + Autonomous Skill Energy & Dodge
        public int energyPerHit = 12;
        public int domainEnergyCost = 100;
        public int skillEnergyCost = 100;
        public int skillEnergyPerHit = 18;
        public int skillEnergyPerDodge = 22;
        public double form1DodgeChance = 0.20;
        public double form2DodgeChance = 0.40;
        /** Independent Elara combat/skill/ability SFX volume multiplier (0.0 = mute, 1.0 = 100%, up to 2.0 = 200%). */
        public double sfxVolume = 1.0;
        public boolean domainAutoDeploy = true;
        public int domainMinHostiles = 4;
        public double domainStrongHostileHealth = 24.0;
        public int domainRadius = 30;
        public int domainSeconds = 30;
        public double domainDamageBonus = 0.25;
        public double domainPulseDamage = 4.5;
        public int domainSpeedAmplifier = 0;
        public int domainJumpAmplifier = 0;
        public int domainResistanceAmplifier = 0;
        public int domainHealthAmplifierSelf = 1;
        public int domainHealthAmplifierOwner = 0;

        // 「妈妈模式」 (Mom Mode): Protective player support suite with independent per-buff cooldowns
        /** Master toggle for Mom Mode player-support buffs &amp; death rescue (default ON; toggleable in Config Screen). */
        public boolean momMode = true;
        /** Low-HP full Regeneration + Resistance cooldown in seconds (default 150s). */
        public int momHealCooldownSeconds = 150;
        /** Negative-effect Purify + Extinguish + 3s immunity cooldown in seconds (default 35s). */
        public int momPurifyCooldownSeconds = 35;
        /** Fall-protection Slow Falling cooldown in seconds (default 10s). */
        public int momSlowFallCooldownSeconds = 10;
        /** Sprint Speed + Jump Boost cooldown in seconds (default 14s). */
        public int momSprintBuffCooldownSeconds = 14;
        /** In-place mob-death rescue (zero item loss, keepInventory-safe) cooldown in seconds (default 180s). */
        public int momReviveCooldownSeconds = 180;

        // Co-op gathering / crafting / life
        public boolean gatherByDefault = true;
        public boolean autoIdleGather = true;
        public boolean autoGatherCrops = true;
        public boolean autoGatherWood = false;
        public int idleGatherMaxPerBurst = 4;
        public int idleGatherCooldownSeconds = 150;
        /**
         * Global Ore Filter: vanilla ore family IDs excluded from idle &amp; generic mining (Copper, Gold, Quartz by default).
         * Editable live in the in-game Ore Filter UI screen!
         */
        public List<String> excludedOres = new java.util.ArrayList<>(List.of(
            "minecraft:copper", "minecraft:gold", "minecraft:quartz"
        ));
        /**
         * Modpack Ore Opt-In: ALL non-vanilla modded ores ({@code !namespace.equals("minecraft")}) are
         * excluded by default for modpack compatibility unless added here via the in-game Ore Filter UI or {@code /elara allow}.
         */
        public List<String> enabledModdedOres = new java.util.ArrayList<>();
        /**
         * Default gather blacklist excluding low-utility vanilla ores (Copper, Quartz, Gold) from opportunistic
         * idle gathering and generic {@code mine_ore}. Players can still explicitly ask for them via {@code obtain_item}
         * or remove entries via {@code allow_item}.
         */
        public List<String> defaultGatherBlacklist = List.of(
            "minecraft:copper_ore", "minecraft:deepslate_copper_ore", "minecraft:raw_copper", "minecraft:copper_ingot",
            "minecraft:nether_quartz_ore", "minecraft:quartz",
            "minecraft:gold_ore", "minecraft:deepslate_gold_ore", "minecraft:nether_gold_ore",
            "minecraft:raw_gold", "minecraft:gold_nugget", "minecraft:gold_ingot"
        );
        public int workSearchRadius = 20;
        public int idleGatherRadius = 12;
        public int defaultGatherCount = 16;
        public double miningSpeedMultiplier = 1.0;
        public double pickupRadius = 7.0;
        public boolean autoPickup = true;
        public boolean autoStorage = true;
        public boolean autoLight = true;
        public boolean autoFish = true;
        public boolean autoFarm = true;
        public boolean autoCraft = true;
        public int craftMaxDepth = 4;
        public int fishMinCastTicks = 160;
        public int fishMaxCastTicks = 500;
        public int fishMaxCastsPerSession = 4;

        public double wanderRadius = 10.0;
        public double idleRoamRadius = 16.0;
        public double selfBusyRecallDistance = 14.0;

        public int naturalRegenSeconds = 5;
        public double eatBelowPercent = 0.6;
        public double selfPreserveBelowPercent = 0.3;
        public int eatRegenSecondsPerNutrition = 1;

        public int affectionDefault = 50;

        // Astral Locket revive (escalating XP cost capped at reviveMaxCost = 10 levels)
        public int reviveBaseCost = 1;
        public int reviveMaxCost = 10;
        public boolean giveLocketOnDeath = true;
        public boolean giveLocketOnFirstJoin = true;

        public boolean assistOwnerAttacks = true;
        public boolean projectileWallEnabled = true;
        public int projectileWallCooldownSeconds = 120;
        public double garrisonRadius = 15.0;

        public boolean allowOwnerPathAssist = true;
        public double bridgeMaxDistance = 64.0;
        public double homeProtectRadius = 100.0;
        public int pathAssistBlocksMax = 24;

        // Proactive mood & silence awareness
        public boolean proactiveEnabled = true;
        public int proactiveCheckSeconds = 30;
        public int proactiveMinSeconds = 110;
        public int proactiveEventMinSeconds = 180;
        public double proactiveChance = 0.14;
        public double newBiomeChance = 0.65;

        public int engagedSeconds = 120;
        public int coolingSeconds = 360;
        public double quietAmbientChanceScale = 0.15;
        public int longSilenceMinSeconds = 300;
        public double longSilenceChance = 0.12;

        public boolean autoPerceiveChests = true;
        public int perceiveRadius = 40;
        public double homePerceiveRadius = 32.0;
        public boolean ambientStructureRemarks = true;
    }

    /** Clean, lively yucca-styled proactive situation cues. */
    public static class Prompts {
        public List<String> lowHealthOwner = List.of(
            "他血条快见底了还在往前凑，赶紧急急提醒他补血",
            "看他伤得挺重，又心疼又忍不住吐槽一句让他别硬扛"
        );
        public List<String> lowHealthSelf = List.of(
            "你挨了几下血有点少，嘴上轻快地喊一声痛",
            "自己血不多了，小声嘀咕得先躲一下回回血"
        );
        public List<String> newHostiles = List.of(
            "旁边突然冒出怪了，随口提醒他一声",
            "听见怪的动静了，俏皮地招呼他准备开打"
        );
        public List<String> nightfall = List.of(
            "天黑下来了，随口提一句夜里怪多、要不要点亮或者找床睡",
            "天色暗了，有点犯懒地问他晚上是继续浪还是回家"
        );
        public List<String> nearVillage = List.of(
            "远处看到村庄啦，来了兴致提议去逛逛看看村民",
            "有村子诶，随口说进去蹭个床或者换点东西也不错"
        );
        public List<String> creeperClose = List.of(
            "有只苦力怕悄悄贴上来了，吓一跳急忙叫他快闪开",
            "背后那声嘶嘶把你吓着了，赶紧喊他离绿家伙远点"
        );
        public List<String> newBiome = List.of(
            "来到新的地方（{biome}），随口丢一句对这片风景的第一印象",
            "眼前换成了 {biome}，好奇地打量两眼顺口跟他说一句"
        );
        public List<String> foundChest = List.of(
            "你在附近瞥见一个箱子，眼睛一亮喊他过去开箱摸奖",
            "那边藏着个箱子诶，俏皮地招呼他一起去翻翻看"
        );
        public List<String> domainEnter = List.of(
            "怪太多或者他有危险，你认真起来准备全力护着他，干脆利落说一句"
        );
        public List<String> domainEnd = List.of(
            "危机解除了，你落回地面松了口气，随口调侃一句刚才的表现"
        );
        public List<String> rainStart = List.of("突然下起雨来了，随口感叹一句下雨天有点犯困");
        public List<String> thunderStorm = List.of("打雷了诶，稍微往他身边靠了靠随口说雷声好响");
        public List<String> weatherClear = List.of("雨停天晴啦，心情轻快地随口提一句");
        public List<String> inDarkPlace = List.of("进到黑漆漆的地下洞穴了，随口提一句好暗、小心脚下");
        public List<String> highPlace = List.of("爬到高处视野好开阔，随口逗他一句别手滑掉下去");
        public List<String> underwaterOrCave = List.of("在水里扑腾有点憋气，催他快点上岸");
        public List<String> playerMining = List.of("看他在专心挖矿，随口问一句有没有挖到亮晶晶的好东西");
        public List<String> playerBuilding = List.of("看他在搭建筑，好奇地围观顺口调侃一句手艺不错嘛");
        public List<String> playerFishing = List.of("看他在钓鱼，懒洋洋地问一句半天有没有上钩呀");
        public List<String> playerCrafting = List.of("看他在鼓捣合成台，凑过去瞄一眼随口问在做什么好玩的");
        public List<String> fishingStart = List.of("看附近有水，拿鱼竿甩一竿试试手气，随口轻快说一句");
        public List<String> fishingIdle = List.of("水边吹风钓着鱼有点犯懒，随口念叨一句鱼怎么还不咬钩");
        public List<String> fishingCatch = List.of("鱼上钩啦，开心地小小炫耀一下战利品");
        public List<String> guideArrive = List.of("已经跑到路标这边啦，回头冲他招手催他快点跟上");
        public List<String> guideTimeout = List.of("在路标这边等半天没见他过来，轻快吐槽一句顺手瞬移回他身边");
        public List<String> farmingStart = List.of("看自家菜地空了几块，顺手帮忙把种子播上去");
        public List<String> farmingDone = List.of("菜地打理完啦，随口小小邀功一句");
        public List<String> longSilence = List.of(
            "安静了好久，随手抛一句轻松的话打破沉默（比如感叹天气、云、或者戳戳他在干嘛）",
            "俩人都没说话，你发了会儿呆，轻快地问一句他是不是太专心把你忘了"
        );
        public List<String> ambientTopics = List.of(
            "随口聊聊此刻看到的方块风景、云朵或星光",
            "有点懒洋洋犯困，随口伸个懒腰似的吐槽一句",
            "俏皮地逗逗身边的玩家，看他会不会理你",
            "随口问问接下来想去哪儿探险或者建点什么好玩的",
            "轻快地夸自己刚才表现不错，或者调侃一下刚刚的冒险",
            "觉得风吹得挺舒服，随手抛个轻松的小话题等他接"
        );
    }

    public String fillName(String template) {
        String name = (persona != null && persona.displayName != null && !persona.displayName.isBlank())
            ? persona.displayName : "Elara";
        return fillName(template, name);
    }

    public String fillName(String template, String customName) {
        if (template == null) return "";
        String fallback = (persona != null && persona.displayName != null && !persona.displayName.isBlank())
            ? persona.displayName : "Elara";
        String name = (customName != null && !customName.isBlank()) ? customName.trim() : fallback;
        return template.replace("{name}", name).replace("{bot_name}", name);
    }

    public static String pickOne(List<String> list) {
        if (list == null || list.isEmpty()) return "";
        if (list.size() == 1) return list.get(0);
        return list.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(list.size()));
    }
}
