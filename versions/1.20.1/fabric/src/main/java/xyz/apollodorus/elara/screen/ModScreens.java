package xyz.apollodorus.elara.screen;

import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.ElaraEntity;

/** Fabric 1.20.1 extended screen registration. */
public final class ModScreens {
    private ModScreens() {}

    public static final ScreenHandlerType<CompanionScreenHandler> COMPANION =
        new ExtendedScreenHandlerType<>((syncId, inv, buf) ->
            new CompanionScreenHandler(syncId, inv, CompanionScreenData.read(buf)));

    public static void register() {
        Registry.register(Registries.SCREEN_HANDLER,
            new Identifier(ElaraMod.MOD_ID, "companion"), COMPANION);
    }

    public static void open(ServerPlayerEntity player, ElaraEntity elara) {
        String name = elara.getEffectiveDisplayName();
        CompanionScreenData data = new CompanionScreenData(
            elara.getId(), elara.getAffection(), name, elara.getActivity(),
            String.join("\n", elara.taskLabels()),
            xyz.apollodorus.elara.modpack.AccessoryBridge.activeSummary(elara));
        player.openHandledScreen(new ExtendedScreenHandlerFactory() {
            @Override
            public void writeScreenOpeningData(ServerPlayerEntity p, PacketByteBuf buf) {
                data.write(buf);
            }

            @Override
            public Text getDisplayName() { return Text.literal(name); }

            @Override
            public ScreenHandler createMenu(int syncId, PlayerInventory inv, PlayerEntity p) {
                return new CompanionScreenHandler(syncId, inv, new CompanionInventory(elara), data);
            }
        });
    }
}
