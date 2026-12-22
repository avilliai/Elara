package xyz.apollodorus.elara.screen;

import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.ElaraEntity;

/** Fabric 1.21.1 extended screen registration. */
public final class ModScreens {
    private ModScreens() {}

    public static final ScreenHandlerType<CompanionScreenHandler> COMPANION =
        new ExtendedScreenHandlerType<>(CompanionScreenHandler::new, CompanionScreenData.CODEC);

    public static void register() {
        Registry.register(Registries.SCREEN_HANDLER,
            Identifier.of(ElaraMod.MOD_ID, "companion"), COMPANION);
    }

    public static void open(ServerPlayerEntity player, ElaraEntity elara) {
        String name = elara.getEffectiveDisplayName();
        player.openHandledScreen(new ExtendedScreenHandlerFactory<CompanionScreenData>() {
            @Override
            public CompanionScreenData getScreenOpeningData(ServerPlayerEntity p) {
                return new CompanionScreenData(elara.getId(), elara.getAffection(), name, elara.getActivity(),
                    String.join("\n", elara.taskLabels()),
                    xyz.apollodorus.elara.modpack.AccessoryBridge.activeSummary(elara));
            }

            @Override
            public Text getDisplayName() { return Text.literal(name); }

            @Override
            public ScreenHandler createMenu(int syncId, PlayerInventory inv, PlayerEntity p) {
                return new CompanionScreenHandler(syncId, inv, new CompanionInventory(elara), getScreenOpeningData(player));
            }
        });
    }
}
