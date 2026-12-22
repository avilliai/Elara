package xyz.apollodorus.elara.neoforge;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.block.ModBlocks;
import xyz.apollodorus.elara.command.ElaraCommands;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.net.ModNetworking;
import xyz.apollodorus.elara.platform.ElaraPlatform;
import xyz.apollodorus.elara.screen.ModScreens;

/** NeoForge 1.21.1 entrypoint delegating all game logic to loader-agnostic {@link ElaraMod}. */
@Mod(ElaraMod.MOD_ID)
public final class ElaraNeoForgeMod {
    public ElaraNeoForgeMod(IEventBus modBus, ModContainer container) {
        ElaraPlatform.setS2CSender(PacketDistributor::sendToPlayer);
        ElaraMod.initCommon();

        modBus.addListener(this::onRegister);
        modBus.addListener(this::onEntityAttributes);
        modBus.addListener(this::onBuildTabs);
        modBus.addListener(this::onRegisterPayloads);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            ElaraNeoForgeClient.init(modBus);
        }

        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener((RegisterCommandsEvent e) -> ElaraCommands.registerDispatcher(e.getDispatcher()));
        bus.addListener((ServerChatEvent e) -> {
            String text = e.getRawText();
            if (text == null || text.isBlank() || text.startsWith("!") || text.startsWith("/")) return;
            ElaraMod.handlePlayerChat(e.getPlayer(), text);
        });
        bus.addListener((ServerStartedEvent e) -> ElaraMod.onServerStarted(e.getServer()));
        bus.addListener((ServerStoppingEvent e) -> ElaraMod.onServerStopping(e.getServer()));
        bus.addListener((ServerTickEvent.Post e) -> ElaraMod.onServerTick(e.getServer()));

        bus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayerEntity sp && sp.getServer() != null) {
                ElaraMod.onPlayerJoin(sp, sp.getServer());
            }
        });
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayerEntity sp) {
                ElaraMod.onPlayerDisconnect(sp);
            }
        });
        bus.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayerEntity sp && sp.getWorld() instanceof ServerWorld sw) {
                ElaraMod.onPlayerChangeWorld(sp, sw);
            }
        });

        bus.addListener((LivingDeathEvent e) -> {
            if (e.getEntity() instanceof ServerPlayerEntity sp) {
                if (!ElaraMod.onPlayerAllowDeath(sp, e.getSource())) {
                    e.setCanceled(true);
                } else {
                    ElaraMod.onPlayerAfterDeath(sp, e.getSource());
                }
            }
        });
        bus.addListener((LivingDamageEvent.Post e) -> {
            if (e.getEntity() instanceof ServerPlayerEntity sp) {
                ElaraMod.onPlayerAfterDamage(sp, e.getSource(), e.getNewDamage());
            }
        });
        bus.addListener((AttackEntityEvent e) -> {
            ActionResult res = ElaraMod.onPlayerAttackEntity(e.getEntity(), e.getEntity().getWorld(), e.getTarget());
            if (res == ActionResult.FAIL) {
                e.setCanceled(true);
            }
        });
        bus.addListener((PlayerInteractEvent.RightClickBlock e) -> {
            if (e.getHand() == Hand.MAIN_HAND && e.getHitVec() instanceof BlockHitResult bhr) {
                ElaraMod.onPlayerUseBlock(e.getEntity(), e.getLevel(), e.getHand(), bhr);
            }
        });
    }

    private void onRegister(RegisterEvent event) {
        ElaraEntities.onRegister(event);
        ModBlocks.onRegister(event);
        ModItems.onRegister(event);
        ModScreens.onRegister(event);
    }

    private void onEntityAttributes(EntityAttributeCreationEvent event) {
        ElaraEntities.onAttributes(event);
    }

    private void onBuildTabs(BuildCreativeModeTabContentsEvent event) {
        ModItems.onBuildCreativeTab(event);
    }

    private void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        ModNetworking.onRegisterPayloads(event);
    }
}
