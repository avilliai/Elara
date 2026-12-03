package xyz.apollodorus.elara;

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
import xyz.apollodorus.elara.net.ConfigUpdatePayload;
import xyz.apollodorus.elara.net.ModNetworking;
import xyz.apollodorus.elara.net.TaskCancelPayload;
import xyz.apollodorus.elara.screen.ModScreens;
import xyz.apollodorus.elara.util.CompanionFinder;

/** Common entrypoint for the standalone Elara AI Companion mod. */
public class ElaraMod implements ModInitializer {
    public static final String MOD_ID = "elara";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static ChatBrain BRAIN;

    @Override
    public void onInitialize() {
        ConfigManager.load();
        ElaraEntities.register();
        ModBlocks.register();
        ModItems.register();
        ModScreens.register();
        DownedManager.load();
        ModNetworking.registerCommon();
        BRAIN = new ChatBrain();
        LearnedKnowledgeStore.ensureLoaded();
        ModpackIntrospector.registerObservationHooks();
        ElaraCommands.register();

        // In-game config screen sync (C2S)
        ServerPlayNetworking.registerGlobalReceiver(ConfigUpdatePayload.ID, (payload, context) -> {
            ElaraConfig cfg = ConfigManager.get();
            if (!payload.displayName().isBlank()) cfg.persona.displayName = payload.displayName().trim();
            cfg.persona.skinTexture = payload.skinTexture().trim();
            cfg.persona.skinTextureForm2 = payload.skinTextureForm2().trim();
            cfg.llm.baseURL = payload.llmBaseURL().trim();
            cfg.llm.apiKey = payload.llmApiKey().trim();
            cfg.llm.model = payload.llmModel().trim();
            cfg.llm.fastModel = payload.llmFastModel().trim();
            cfg.llm.fastDecisionEnabled = payload.fastDecisionEnabled();
            cfg.tts.enabled = payload.ttsEnabled();
            cfg.tts.url = payload.ttsUrl().trim();
            cfg.tts.speaker = payload.ttsSpeaker().trim();
            cfg.tts.instruction = payload.ttsInstruction().trim();
            cfg.behavior.autoGatherWood = payload.autoGatherWood();
            cfg.behavior.autoPickup = payload.autoPickup();
            cfg.behavior.autoGatherCrops = payload.autoGatherCrops();
            cfg.behavior.autoStorage = payload.autoStorage();
            cfg.behavior.autoLight = payload.autoLight();
            cfg.behavior.autoFish = payload.autoFish();
            cfg.behavior.autoFarm = payload.autoFarm();
            ConfigManager.save(cfg);
            context.player().sendMessage(Text.literal("「" + cfg.persona.displayName + "」的配置已保存并生效~"), false);
        });

        ServerPlayNetworking.registerGlobalReceiver(TaskCancelPayload.ID, (payload, context) -> {
            if (context.player().getEntityWorld().getEntityById(payload.entityId()) instanceof ElaraEntity comp
                && comp.isOwner(context.player())) {
                comp.cancelTask(payload.index());
            }
        });

        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            String text = message.getContent().getString();
            if (text == null || text.isBlank() || text.startsWith("!") || text.startsWith("/")) return;
            handlePlayerChat(sender, text);
        });

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            MemoryStore.init(server);
            EridanusBridge.start(server);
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

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient() || !ConfigManager.get().behavior.assistOwnerAttacks) return ActionResult.PASS;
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
            BlockPos pos = hitResult.getBlockPos();
            BlockState st = world.getBlockState(pos);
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
            MemoryStore.flush();
            ElaraEntity.ACTIVE.clear();
        });

        LOGGER.info("[elara] Elara AI Companion initialized.");
    }

    private static void handlePlayerChat(ServerPlayerEntity sender, String text) {
        double radius = ConfigManager.get().behavior.chatRadius;
        ElaraEntity comp = CompanionFinder.nearest(sender, radius);
        if (comp == null) return;
        if (comp.getOwnerUuid() == null) comp.setOwnerUuid(sender.getUuid());
        if (BRAIN != null) BRAIN.handleChat(sender, comp, text);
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
