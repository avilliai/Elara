package xyz.apollodorus.elara.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.block.ModBlocks;
import xyz.apollodorus.elara.command.ElaraCommands;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.net.AppearanceUpdatePayload;
import xyz.apollodorus.elara.net.ConfigUpdatePayload;
import xyz.apollodorus.elara.net.ModNetworking;
import xyz.apollodorus.elara.net.OreFilterPayload;
import xyz.apollodorus.elara.net.TaskCancelPayload;
import xyz.apollodorus.elara.net.TaskQueueActionPayload;
import xyz.apollodorus.elara.platform.ElaraPlatform;
import xyz.apollodorus.elara.screen.ModScreens;

/** Fabric 1.20.1 entrypoint delegating all game logic to loader-agnostic {@link ElaraMod}. */
public final class ElaraFabricMod implements ModInitializer {
    @Override
    public void onInitialize() {
        ElaraEntities.register();
        ModBlocks.register();
        ModItems.register();
        ModScreens.register();
        ModNetworking.registerCommon();
        ElaraPlatform.setS2CSender((player, pkt) -> {
            PacketByteBuf buf = PacketByteBufs.create();
            pkt.write(buf);
            ServerPlayNetworking.send(player, pkt.packetId(), buf);
        });
        ElaraMod.initCommon();

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            ElaraCommands.registerDispatcher(dispatcher));

        ServerPlayNetworking.registerGlobalReceiver(ConfigUpdatePayload.ID, (server, player, handler, buf, sender) -> {
            ConfigUpdatePayload p = ConfigUpdatePayload.read(buf);
            server.execute(() -> ElaraMod.applyConfigUpdate(player, p));
        });
        ServerPlayNetworking.registerGlobalReceiver(AppearanceUpdatePayload.ID, (server, player, handler, buf, sender) -> {
            AppearanceUpdatePayload p = AppearanceUpdatePayload.read(buf);
            server.execute(() -> ElaraMod.applyAppearanceUpdate(player, p));
        });
        ServerPlayNetworking.registerGlobalReceiver(OreFilterPayload.ID, (server, player, handler, buf, sender) -> {
            OreFilterPayload p = OreFilterPayload.read(buf);
            server.execute(() -> ElaraMod.applyOreFilterUpdate(player, p));
        });
        ServerPlayNetworking.registerGlobalReceiver(TaskCancelPayload.ID, (server, player, handler, buf, sender) -> {
            TaskCancelPayload p = TaskCancelPayload.read(buf);
            server.execute(() -> ElaraMod.applyTaskCancel(player, p));
        });
        ServerPlayNetworking.registerGlobalReceiver(TaskQueueActionPayload.ID, (server, player, handler, buf, sender) -> {
            TaskQueueActionPayload p = TaskQueueActionPayload.read(buf);
            server.execute(() -> ElaraMod.applyTaskQueueAction(player, p));
        });

        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            String text = message.getContent().getString();
            if (text == null || text.isBlank() || text.startsWith("!") || text.startsWith("/")) return;
            ElaraMod.handlePlayerChat(sender, text);
        });

        ServerLifecycleEvents.SERVER_STARTED.register(ElaraMod::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(ElaraMod::onServerStopping);
        ServerTickEvents.END_SERVER_TICK.register(ElaraMod::onServerTick);

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
            ElaraMod.onPlayerJoin(handler.player, server));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
            ElaraMod.onPlayerDisconnect(handler.getPlayer()));

        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) ->
            !(entity instanceof ServerPlayerEntity player) || ElaraMod.onPlayerAllowDeath(player, source));
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) ElaraMod.onPlayerAfterDeath(player, source);
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayerEntity player && amount > 0.0f) {
                ElaraMod.onPlayerAfterDamage(player, source, amount);
            }
            return true;
        });

        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) ->
            ElaraMod.onPlayerChangeWorld(player, destination));

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) ->
            ElaraMod.onPlayerAttackEntity(player, world, entity));
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) ->
            ElaraMod.onPlayerUseBlock(player, world, hand, hitResult));
    }
}
