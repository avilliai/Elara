package xyz.apollodorus.elara.screen;

import net.minecraft.registry.RegistryKeys;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.RegisterEvent;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.ElaraEntity;

/** NeoForge 1.20.1 extended menu registration via IForgeMenuType + NetworkHooks.openScreen. */
public final class ModScreens {
    private ModScreens() {}

    public static ScreenHandlerType<CompanionScreenHandler> COMPANION;

    public static void onRegister(RegisterEvent event) {
        event.register(RegistryKeys.SCREEN_HANDLER, helper -> {
            COMPANION = IForgeMenuType.create((syncId, inv, buf) ->
                new CompanionScreenHandler(syncId, inv, CompanionScreenData.read(buf)));
            helper.register(new Identifier(ElaraMod.MOD_ID, "companion"), COMPANION);
        });
    }

    public static void open(ServerPlayerEntity player, ElaraEntity elara) {
        String name = elara.getEffectiveDisplayName();
        CompanionScreenData data = new CompanionScreenData(
            elara.getId(), elara.getAffection(), name, elara.getActivity(),
            String.join("\n", elara.taskLabels()),
            xyz.apollodorus.elara.modpack.AccessoryBridge.activeSummary(elara));
        NetworkHooks.openScreen(player,
            new SimpleNamedScreenHandlerFactory(
                (syncId, inv, p) -> new CompanionScreenHandler(syncId, inv, new CompanionInventory(elara), data),
                Text.literal(name)),
            data::write);
    }

    public static void register() {}
}
