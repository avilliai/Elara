package xyz.apollodorus.elara.neoforge;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.RegisterEvent;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.block.ModBlocks;
import xyz.apollodorus.elara.command.ElaraCommands;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.net.ModNetworking;
import xyz.apollodorus.elara.platform.ElaraPlatform;
import xyz.apollodorus.elara.screen.ModScreens;

/** NeoForge 1.20.1 entrypoint delegating all game logic to loader-agnostic {@link ElaraMod}. */
@Mod(ElaraMod.MOD_ID)
public final class ElaraNeoForgeMod {
    public ElaraNeoForgeMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModNetworking.registerCommon();
        ElaraPlatform.setS2CSender(ModNetworking::sendToPlayer);
        ElaraMod.initCommon();

        modBus.addListener(this::onRegister);
        modBus.addListener(this::onEntityAttributes);
        modBus.addListener(this::onBuildTabs);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            ElaraNeoForgeClient.init(modBus);
        }

        IEventBus bus = MinecraftForge.EVENT_BUS;
        bus.addListener((RegisterCommandsEvent e) -> ElaraCommands.registerDispatcher(e.getDispatcher()));
        bus.addListener((ServerChatEvent e) -> {
            String text = e.getRawText();
            if (text == null || text.isBlank() || text.startsWith("!") || text.startsWith("/")) return;
            ElaraMod.handlePlayerChat(e.getPlayer(), text);
        });
        bus.addListener((ServerStartedEvent e) -> ElaraMod.onServerStarted(e.getServer()));
        bus.addListener((ServerStoppingEvent e) -> ElaraMod.onServerStopping(e.getServer()));
        bus.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && e.getServer() != null) {
                ElaraMod.onServerTick(e.getServer());
            }
        });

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
        bus.addListener((LivingDamageEvent e) -> {
            if (e.getEntity() instanceof ServerPlayerEntity sp && !e.isCanceled()) {
                ElaraMod.onPlayerAfterDamage(sp, e.getSource(), e.getAmount());
            }
        });
        bus.addListener((AttackEntityEvent e) -> {
            ActionResult res = ElaraMod.onPlayerAttackEntity(e.getEntity(), e.getEntity().getWorld(), e.getTarget());
            if (res == ActionResult.FAIL) e.setCanceled(true);
        });
        bus.addListener((PlayerInteractEvent.RightClickBlock e) -> {
            if (e.getHand() == Hand.MAIN_HAND && e.getHitVec() != null) {
                ElaraMod.onPlayerUseBlock(e.getEntity(), e.getLevel(), e.getHand(), e.getHitVec());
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
}
