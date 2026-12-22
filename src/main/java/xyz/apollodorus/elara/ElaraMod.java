package xyz.apollodorus.elara;

import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.ai.ChatBrain;
import xyz.apollodorus.elara.ai.MemoryStore;
import xyz.apollodorus.elara.ai.MoodManager;
import xyz.apollodorus.elara.ai.RagMemoryEngine;
import xyz.apollodorus.elara.block.ModBlocks;
import xyz.apollodorus.elara.bridge.EridanusBridge;
import xyz.apollodorus.elara.combat.AbilityManager;
import xyz.apollodorus.elara.command.ElaraCommands;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.DownedManager;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.modpack.LearnedKnowledgeStore;
import xyz.apollodorus.elara.modpack.ModpackIntrospector;
import xyz.apollodorus.elara.net.AppearanceUpdatePayload;
import xyz.apollodorus.elara.net.ConfigUpdatePayload;
import xyz.apollodorus.elara.net.ModNetworking;
import xyz.apollodorus.elara.net.OreFilterPayload;
import xyz.apollodorus.elara.net.TaskCancelPayload;
import xyz.apollodorus.elara.net.TaskQueueActionPayload;
import xyz.apollodorus.elara.net.TaskQueueSyncPayload;
import xyz.apollodorus.elara.screen.ModScreens;
import xyz.apollodorus.elara.util.CompanionFinder;

/** Common entrypoint for the standalone Elara AI Companion mod. */
public class ElaraMod implements ModInitializer {
    public static final String MOD_ID = "elara";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static ChatBrain BRAIN;
    private static final java.util.Map<java.util.UUID, Long> LAST_MP_CHAT_MS = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public void onInitialize() {
        ConfigManager.load();
        ElaraEntities.register();
        ModBlocks.register();
        ModItems.register();
        ModScreens.register();
        DownedManager.load();
        ModNetworking.registerCommon();
        xyz.apollodorus.elara.platform.ElaraPlatform.setS2CSender(ServerPlayNetworking::send);
        BRAIN = new ChatBrain();
        LearnedKnowledgeStore.ensureLoaded();
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register(
            (dispatcher, registryAccess, environment) -> ElaraCommands.registerDispatcher(dispatcher));

        // In-game config, personal appearance & ore filter screen sync (C2S)
        ServerPlayNetworking.registerGlobalReceiver(ConfigUpdatePayload.ID, (payload, context) ->
            applyConfigUpdate(context.player(), payload));

        ServerPlayNetworking.registerGlobalReceiver(AppearanceUpdatePayload.ID, (payload, context) ->
            applyAppearanceUpdate(context.player(), payload));

        ServerPlayNetworking.registerGlobalReceiver(OreFilterPayload.ID, (payload, context) ->
            applyOreFilterUpdate(context.player(), payload));

        ServerPlayNetworking.registerGlobalReceiver(TaskCancelPayload.ID, (payload, context) ->
            applyTaskCancel(context.player(), payload));

        ServerPlayNetworking.registerGlobalReceiver(TaskQueueActionPayload.ID, (payload, context) ->
            applyTaskQueueAction(context.player(), payload));

        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            String text = message.getContent().getString();
            if (text == null || text.isBlank() || text.startsWith("!") || text.startsWith("/")) return;
            handlePlayerChat(sender, text);
        });

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            MemoryStore.init(server);
            RagMemoryEngine.init(server);
            EridanusBridge.start(server);
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
            xyz.apollodorus.elara.entity.CompanionImmersionManager.removeHandHoldStepBoost(handler.getPlayer()));

        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayerEntity player) {
                if (xyz.apollodorus.elara.combat.MomModeSupport.tryRescueFromMonsterDeath(player, source)) {
                    return false; // Cancelled in-place: zero item loss, zero conflict with keepInventory!
                }
            }
            return true;
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) {
                recordEpisodeForOwner(player, "他不小心挂掉了一次，你又好气又心疼，念叨着让他下次小心点。");
                EridanusBridge.notifyEvent("player_death", player, player.getName().getString() + " 阵亡了");
            }
        });

        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) -> {
            var key = destination.getRegistryKey();
            String where = key == net.minecraft.world.World.NETHER ? "下界"
                : key == net.minecraft.world.World.END ? "末地"
                : key == net.minecraft.world.World.OVERWORLD ? "主世界" : null;
            if (where != null) recordEpisodeForOwner(player, "一起去了" + where + "。");
        });

        ServerTickEvents.END_SERVER_TICK.register(MoodManager::onServerTick);
        ServerTickEvents.END_SERVER_TICK.register(AbilityManager::onServerTick);
        ServerTickEvents.END_SERVER_TICK.register(xyz.apollodorus.elara.combat.BossBenchmarkRunner::onServerTick);

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient()) return ActionResult.PASS;
            // Zero-damage playful left-click interactions on Elara (Lap Tickle & Behind-the-Back Shoulder Poke!)
            if (entity instanceof ElaraEntity comp && comp.isOwner(player) && player instanceof ServerPlayerEntity sp) {
                if (xyz.apollodorus.elara.entity.CompanionImmersionManager.tryHandleOwnerLeftClickTease(sp, comp)) {
                    return ActionResult.FAIL; // Cancels attack damage cleanly!
                }
            }
            if (!ConfigManager.get().behavior.assistOwnerAttacks) return ActionResult.PASS;
            if (!(entity instanceof LivingEntity living) || entity instanceof PlayerEntity) return ActionResult.PASS;
            double reach = ConfigManager.get().behavior.guardRadius + 8.0;
            for (ElaraEntity comp : ElaraEntity.ACTIVE) {
                if (comp.isRemoved() || !comp.isAlive() || !comp.isCombatEnabled()) continue;
                if (!comp.isOwner(player) || comp.getEntityWorld() != world || comp == entity) continue;
                if (comp.squaredDistanceTo(player) <= reach * reach) comp.markAssistTarget(living);
            }
            return ActionResult.PASS;
        });

        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClient() || hand != Hand.MAIN_HAND || hitResult == null) return ActionResult.PASS;
            ModpackIntrospector.onPlayerUseBlock(player, world, hand, hitResult);
            BlockPos pos = hitResult.getBlockPos();
            BlockState st = world.getBlockState(pos);
            boolean interestingWork = isContainerBlock(st)
                || st.isOf(Blocks.CRAFTING_TABLE) || st.isOf(Blocks.FURNACE)
                || st.isOf(Blocks.BLAST_FURNACE) || st.isOf(Blocks.SMOKER)
                || st.isOf(Blocks.ENCHANTING_TABLE) || st.isOf(Blocks.ANVIL);
            if (interestingWork && player instanceof ServerPlayerEntity sp) {
                for (ElaraEntity comp : ElaraEntity.ACTIVE) {
                    if (comp.isRemoved() || !comp.isOwner(player) || comp.getEntityWorld() != world) continue;
                    xyz.apollodorus.elara.entity.CompanionImmersionManager.onOwnerUseWorkBlock(sp, comp, pos);
                }
            }
            if (!isContainerBlock(st)) return ActionResult.PASS;
            for (ElaraEntity comp : ElaraEntity.ACTIVE) {
                if (comp.isRemoved() || !comp.isOwner(player) || comp.getEntityWorld() != world) continue;
                comp.ignoreChest(pos);
                for (Direction d : Direction.Type.HORIZONTAL) {
                    BlockPos n = pos.offset(d);
                    if (world.getBlockState(n).isOf(st.getBlock())) comp.ignoreChest(n);
                }
            }
            return ActionResult.PASS;
        });

        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, takenDamage, blocked) -> {
            if (takenDamage <= 0.0f || !(entity instanceof ServerPlayerEntity player)) return;
            LivingEntity attacker = source.getAttacker() instanceof LivingEntity le ? le : null;
            for (ElaraEntity comp : ElaraEntity.ACTIVE) {
                if (comp.isRemoved() || !comp.isAlive()) continue;
                if (!comp.isOwner(player) || comp.getEntityWorld() != player.getEntityWorld()) continue;
                if (comp.squaredDistanceTo(player) <= 32.0 * 32.0) comp.markOwnerAttacked(attacker);
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayerEntity sp = handler.player;
            EridanusBridge.notifyEvent("player_join", sp, sp.getName().getString() + " 进入了服务器");
            if (!ConfigManager.get().behavior.giveLocketOnFirstJoin) return;
            server.execute(() -> {
                if (!sp.isAlive() || sp.isRemoved()) return;
                if (!playerHasItem(sp, ModItems.ASTRAL_LOCKET)) {
                    sp.giveItemStack(new ItemStack(ModItems.ASTRAL_LOCKET));
                }
                if (!playerHasItem(sp, ModItems.STAR_BEACON)) {
                    sp.giveItemStack(new ItemStack(ModItems.STAR_BEACON));
                }
            });
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            EridanusBridge.stop();
            if (BRAIN != null) BRAIN.shutdown();
            AbilityManager.flushAll();
            RagMemoryEngine.flush();
            MemoryStore.flush();
            ElaraEntity.ACTIVE.clear();
        });

        LOGGER.info("[elara] Elara AI Companion initialized.");
    }

    /**
     * Unified Singleplayer + Multiplayer authority check:
     * <ul>
     *   <li>Singleplayer / LAN host ({@code !server.isDedicated() && server.isHost(...)}): ALWAYS allowed (even with cheats off).</li>
     *   <li>Dedicated server / LAN guest: requires Server Operator (OP) status.</li>
     * </ul>
     */
    public static boolean canEditServerConfig(ServerPlayerEntity player) {
        if (player == null) return true; // server console
        var server = player.getEntityWorld().getServer();
        if (server == null) return false;
        var entry = player.getPlayerConfigEntry();
        if (!server.isDedicated() && server.isHost(entry)) return true;
        return server.getPlayerManager().isOperator(entry);
    }

    /** Updates ONLY the sender's own Elara's name/skins (safe for all multiplayer players; never touches server API keys). */
    public static void applyAppearanceUpdate(ServerPlayerEntity player, AppearanceUpdatePayload payload) {
        if (player == null || payload == null) return;
        ElaraEntity comp = (payload.entityId() >= 0
                && player.getEntityWorld().getEntityById(payload.entityId()) instanceof ElaraEntity e && e.isOwner(player))
            ? e : CompanionFinder.forOwnerOrNearest(player, 128.0);

        String name = payload.displayName() == null ? "" : payload.displayName().trim();
        String skin1 = payload.skinTexture() == null ? "" : payload.skinTexture().trim();
        String skin2 = payload.skinTextureForm2() == null ? "" : payload.skinTextureForm2().trim();

        if (comp != null && comp.isOwner(player)) {
            if (!name.isBlank()) comp.setCustomDisplayName(name);
            comp.setSyncedSkinF1(skin1);
            comp.setSyncedSkinF2(skin2);
        }

        // In singleplayer (non-dedicated host), also persist global persona defaults for convenience!
        var server = player.getEntityWorld().getServer();
        if (server != null && !server.isDedicated() && canEditServerConfig(player)) {
            ElaraConfig cfg = ConfigManager.get();
            if (!name.isBlank()) cfg.persona.displayName = name;
            cfg.persona.skinTexture = skin1;
            cfg.persona.skinTextureForm2 = skin2;
            ConfigManager.save(cfg);
        }
        String label = (comp != null) ? comp.getEffectiveDisplayName() : (name.isBlank() ? ConfigManager.get().persona.displayName : name);
        player.sendMessage(Text.literal("「" + label + "」的外观已更新并同步~"), false);
    }

    public static void applyConfigUpdate(ServerPlayerEntity player, ConfigUpdatePayload payload) {
        // Always sync the player's own Elara personal name & skin cleanly
        if (player != null) {
            ElaraEntity own = CompanionFinder.forOwnerOrNearest(player, 128.0);
            if (own != null && own.isOwner(player)) {
                if (!payload.displayName().isBlank()) own.setCustomDisplayName(payload.displayName().trim());
                own.setSyncedSkinF1(payload.skinTexture().trim());
                own.setSyncedSkinF2(payload.skinTextureForm2().trim());
            }
        }

        // Non-OP players on multiplayer servers cannot overwrite server-wide LLM/RAG/API keys or behavior toggles!
        if (player != null && !canEditServerConfig(player)) {
            player.sendMessage(Text.literal("你的本地语音、音量与个人外观已保存~（服务端全局 LLM/RAG/行为配置仅服主/OP 可修改）"), false);
            return;
        }

        ElaraConfig cfg = ConfigManager.get();
        boolean dedicated = player != null && player.getEntityWorld().getServer() != null
            && player.getEntityWorld().getServer().isDedicated();

        if (!payload.displayName().isBlank()) cfg.persona.displayName = payload.displayName().trim();
        cfg.persona.skinTexture = payload.skinTexture().trim();
        cfg.persona.skinTextureForm2 = payload.skinTextureForm2().trim();

        // On dedicated servers, never silently wipe existing server secrets/URLs if an OP hits Save from an unconfigured client!
        String llmUrl = payload.llmBaseURL().trim();
        String llmKey = payload.llmApiKey().trim();
        String llmModel = payload.llmModel().trim();
        String llmFast = payload.llmFastModel().trim();
        if (!dedicated || !llmUrl.isBlank()) cfg.llm.baseURL = llmUrl;
        if (!dedicated || !llmKey.isBlank()) cfg.llm.apiKey = llmKey;
        if (!dedicated || !llmModel.isBlank()) cfg.llm.model = llmModel;
        if (!dedicated || !llmFast.isBlank()) cfg.llm.fastModel = llmFast;
        cfg.llm.fastDecisionEnabled = payload.fastDecisionEnabled();

        cfg.tts.enabled = payload.ttsEnabled();
        if (!dedicated || !payload.ttsUrl().trim().isBlank()) cfg.tts.url = payload.ttsUrl().trim();
        if (!dedicated || !payload.ttsSpeaker().trim().isBlank()) cfg.tts.speaker = payload.ttsSpeaker().trim();
        if (!dedicated || !payload.ttsSpeakerForm2().trim().isBlank()) cfg.tts.speakerForm2 = payload.ttsSpeakerForm2().trim();
        if (!dedicated || !payload.ttsInstruction().trim().isBlank()) cfg.tts.instruction = payload.ttsInstruction().trim();
        cfg.tts.volume = Math.max(0.0, Math.min(2.0, payload.ttsVolume()));
        cfg.tts.maxQueueSize = Math.max(1, Math.min(6, payload.ttsMaxQueueSize()));
        cfg.tts.casualVoiceChance = Math.max(0.0, Math.min(1.0, payload.ttsCasualVoiceChance()));
        cfg.behavior.sfxVolume = Math.max(0.0, Math.min(2.0, payload.sfxVolume()));

        cfg.rag.enabled = payload.ragEnabled();
        String prov = payload.ragProvider() == null ? "cloudflare" : payload.ragProvider().trim().toLowerCase(java.util.Locale.ROOT);
        cfg.rag.provider = "openai".equals(prov) ? "openai" : "cloudflare";
        if (!dedicated || !payload.ragOpenaiBaseUrl().trim().isBlank()) cfg.rag.openaiBaseUrl = payload.ragOpenaiBaseUrl().trim();
        if (!dedicated || !payload.ragOpenaiApiKey().trim().isBlank()) cfg.rag.openaiApiKey = payload.ragOpenaiApiKey().trim();
        if (!payload.ragOpenaiModel().isBlank()) cfg.rag.openaiModel = payload.ragOpenaiModel().trim();
        if (!dedicated || !payload.ragCfAccountId().trim().isBlank()) cfg.rag.cloudflareAccountId = payload.ragCfAccountId().trim();
        if (!dedicated || !payload.ragCfApiToken().trim().isBlank()) cfg.rag.cloudflareApiToken = payload.ragCfApiToken().trim();
        if (!payload.ragCfModel().isBlank()) cfg.rag.cloudflareModel = payload.ragCfModel().trim();

        cfg.behavior.autoGatherWood = payload.autoGatherWood();
        cfg.behavior.autoPickup = payload.autoPickup();
        cfg.behavior.autoGatherCrops = payload.autoGatherCrops();
        cfg.behavior.autoStorage = payload.autoStorage();
        cfg.behavior.autoLight = payload.autoLight();
        cfg.behavior.autoFish = payload.autoFish();
        cfg.behavior.autoFarm = payload.autoFarm();
        cfg.behavior.momMode = payload.momMode();
        ConfigManager.save(cfg);
        if (player != null) {
            player.sendMessage(Text.literal("「" + cfg.persona.displayName + "」的服务端配置已保存并生效~"), false);
        }
    }

    public static void applyOreFilterUpdate(ServerPlayerEntity player, OreFilterPayload payload) {
        if (player != null && !canEditServerConfig(player)) {
            player.sendMessage(Text.literal("全服矿物采集过滤规则仅服主/OP 可修改（你可以用 /elara avoid <物品> 或 /elara allow <物品> 单独调整自己同伴的黑名单~）"), false);
            return;
        }
        ElaraConfig cfg = ConfigManager.get();
        cfg.behavior.excludedOres = new java.util.ArrayList<>(payload.excludedOres());
        cfg.behavior.enabledModdedOres = new java.util.ArrayList<>(payload.enabledModdedOres());
        ConfigManager.save(cfg);

        // Clear any stale per-entity blacklist entries for ores the user explicitly enabled in Ore Filter UI
        for (ElaraEntity comp : ElaraEntity.ACTIVE) {
            if (comp.isRemoved()) continue;
            for (var fam : xyz.apollodorus.elara.entity.work.OreFilterRegistry.allFamilies()) {
                if (xyz.apollodorus.elara.entity.work.OreFilterRegistry.isFamilyEnabledInConfig(fam)) {
                    for (var blk : fam.blocks()) {
                        var it = blk.asItem();
                        if (it != net.minecraft.item.Items.AIR) comp.getGatherBlacklist().remove(it);
                    }
                }
            }
        }
        if (player != null) {
            player.sendMessage(Text.literal("「" + cfg.persona.displayName + "」的矿物采集过滤规则已保存并生效~"), false);
        }
    }

    public static void applyTaskCancel(ServerPlayerEntity player, TaskCancelPayload payload) {
        if (player != null && player.getEntityWorld().getEntityById(payload.entityId()) instanceof ElaraEntity comp
                && comp.isOwner(player)) {
            comp.cancelTask(payload.index());
            syncTaskQueueTo(player, comp);
        }
    }

    public static void applyTaskQueueAction(ServerPlayerEntity player, TaskQueueActionPayload payload) {
        if (player == null) return;
        ElaraEntity comp = player.getEntityWorld().getEntityById(payload.entityId()) instanceof ElaraEntity e && e.isOwner(player)
            ? e : CompanionFinder.forOwnerOrNearest(player, 128.0);
        if (comp == null || !comp.isOwner(player)) return;

        String act = payload.action() == null ? "REFRESH" : payload.action().trim().toUpperCase(java.util.Locale.ROOT);
        switch (act) {
            case "ADD" -> {
                ElaraEntity.Task t = xyz.apollodorus.elara.ai.Tools.buildTaskFromSpec(payload.kind(), payload.param(), payload.count());
                if (t != null) comp.enqueueTask(t);
                else player.sendMessage(Text.literal("无法识别该任务或物品名：" + payload.param()), false);
            }
            case "ADD_FRONT" -> {
                ElaraEntity.Task t = xyz.apollodorus.elara.ai.Tools.buildTaskFromSpec(payload.kind(), payload.param(), payload.count());
                if (t != null) comp.enqueueTaskFront(t);
                else player.sendMessage(Text.literal("无法识别该任务或物品名：" + payload.param()), false);
            }
            case "CANCEL" -> comp.cancelTask(payload.index());
            case "MOVE_UP" -> comp.moveTask(payload.index(), payload.index() - 1);
            case "MOVE_DOWN" -> comp.moveTask(payload.index(), payload.index() + 1);
            case "CLEAR" -> comp.clearTask();
            case "REFRESH" -> {}
            default -> {}
        }
        syncTaskQueueTo(player, comp);
    }

    private static void syncTaskQueueTo(ServerPlayerEntity player, ElaraEntity comp) {
        xyz.apollodorus.elara.platform.ElaraPlatform.sendToPlayer(player,
            new TaskQueueSyncPayload(comp.getId(), comp.getActivity(), String.join("\n", comp.taskLabels())));
    }

    public static void handlePlayerChat(ServerPlayerEntity sender, String text) {
        if (sender == null || text == null || text.isBlank()) return;
        ElaraConfig cfg = ConfigManager.get();
        double radius = cfg.behavior.chatRadius;
        ElaraEntity comp = CompanionFinder.forOwnerOrNearest(sender, radius);
        if (comp == null) return;
        if (comp.getOwnerUuid() == null) comp.setOwnerUuid(sender.getUuid());
        if (!comp.isOwner(sender)) return;

        var server = sender.getEntityWorld().getServer();
        int onlineCount = server != null ? server.getPlayerManager().getPlayerList().size() : 1;
        String mode = cfg.multiplayer.chatTriggerMode == null ? "auto" : cfg.multiplayer.chatTriggerMode.trim().toLowerCase(java.util.Locale.ROOT);
        boolean requireMention = "mention".equals(mode) || ("auto".equals(mode) && onlineCount > 1);

        String effectiveText = text.trim();
        if (requireMention) {
            String stripped = stripMentionIfAddressed(effectiveText, comp.getEffectiveDisplayName(), cfg.multiplayer.mentionPrefix);
            if (stripped == null) return; // Normal player-to-player chat in multiplayer — ignore!
            effectiveText = stripped;
            if (effectiveText.isBlank()) effectiveText = "在吗";
        }

        dispatchChatToCompanion(sender, comp, effectiveText, onlineCount > 1);
    }

    /** Direct private chat via {@code /elara chat <msg>} (bypasses public chat &amp; mention filter). */
    public static boolean handleDirectChat(ServerPlayerEntity sender, String text) {
        if (sender == null || text == null || text.isBlank()) return false;
        ElaraEntity comp = CompanionFinder.forOwnerOrNearest(sender, ConfigManager.get().behavior.chatRadius);
        if (comp == null) return false;
        if (comp.getOwnerUuid() == null) comp.setOwnerUuid(sender.getUuid());
        if (!comp.isOwner(sender)) return false;

        var server = sender.getEntityWorld().getServer();
        int onlineCount = server != null ? server.getPlayerManager().getPlayerList().size() : 1;
        dispatchChatToCompanion(sender, comp, text.trim(), onlineCount > 1);
        return true;
    }

    private static void dispatchChatToCompanion(ServerPlayerEntity sender, ElaraEntity comp, String text, boolean multiplayer) {
        if (multiplayer) {
            int cdSec = Math.max(0, ConfigManager.get().multiplayer.chatCooldownSeconds);
            if (cdSec > 0) {
                long nowMs = System.currentTimeMillis();
                Long prev = LAST_MP_CHAT_MS.get(sender.getUuid());
                if (prev != null && nowMs - prev < cdSec * 1000L) {
                    return;
                }
                LAST_MP_CHAT_MS.put(sender.getUuid(), nowMs);
            }
        }

        // Instant deterministic response for unambiguous recall / free-roam instructions even at long range!
        String trimmed = text.trim();
        if (isRecallIntent(trimmed)) {
            xyz.apollodorus.elara.ai.Tools.recallToOwner(comp, sender);
        } else if (isFreeRoamIntent(trimmed)) {
            JsonObject args = new JsonObject();
            args.addProperty("mode", "roam");
            args.addProperty("distance", 56);
            args.addProperty("duration_seconds", 90);
            xyz.apollodorus.elara.ai.Tools.startExpedition(comp, sender, args);
        }

        if (BRAIN != null) BRAIN.handleChat(sender, comp, text);
    }

    /**
     * Checks if {@code raw} addresses Elara via prefix (e.g. {@code @}) or name ({@code Elara} / custom displayName / {@code 艾拉拉}).
     * Returns the cleaned message without the leading prefix, or {@code null} if not addressed to her.
     */
    private static String stripMentionIfAddressed(String raw, String displayName, String prefix) {
        String pfx = (prefix == null || prefix.isBlank()) ? "@" : prefix.trim();
        if (raw.startsWith(pfx)) {
            String rest = raw.substring(pfx.length()).trim();
            if (!displayName.isBlank() && rest.toLowerCase(java.util.Locale.ROOT).startsWith(displayName.toLowerCase(java.util.Locale.ROOT))) {
                rest = rest.substring(displayName.length()).replaceFirst("^[,，:：\\s]+", "").trim();
            }
            return rest;
        }
        String lower = raw.toLowerCase(java.util.Locale.ROOT);
        if ((!displayName.isBlank() && lower.contains(displayName.toLowerCase(java.util.Locale.ROOT)))
                || lower.contains("elara") || raw.contains("艾拉拉")) {
            return raw;
        }
        return null;
    }

    private static boolean isRecallIntent(String s) {
        if (s.contains("别") || s.contains("不要") || s.contains("不用") || s.contains("先不")) return false;
        return s.equals("过来") || s.equals("快过来") || s.equals("回来") || s.equals("快回来")
            || s.contains("过来找我") || s.contains("来找我") || s.contains("到我这") || s.contains("跟我走")
            || s.contains("跟上我") || s.equals("跟上") || s.equals("集合") || s.contains("回来汇合");
    }

    private static boolean isFreeRoamIntent(String s) {
        if (s.contains("别") || s.contains("不要") || s.contains("不用")) return false;
        return s.contains("自己逛逛") || s.contains("到处逛逛") || s.contains("四处逛逛")
            || s.contains("到处转转") || s.contains("四处转转") || s.contains("自由活动")
            || s.contains("自己去玩") || s.contains("随便逛逛");
    }

    private static void recordEpisodeForOwner(ServerPlayerEntity player, String text) {
        for (ElaraEntity comp : ElaraEntity.ACTIVE) {
            if (comp.isRemoved() || !comp.isOwner(player)) continue;
            MemoryStore.record(comp, text);
        }
    }

    private static boolean isContainerBlock(BlockState st) {
        return st.isOf(Blocks.CHEST) || st.isOf(Blocks.TRAPPED_CHEST) || st.isOf(Blocks.BARREL);
    }

    private static boolean playerHasItem(ServerPlayerEntity sp, Item item) {
        var inv = sp.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            if (inv.getStack(i).isOf(item)) return true;
        }
        return false;
    }
}
