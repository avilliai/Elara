package xyz.apollodorus.elara.screen;

import net.minecraft.registry.RegistryKeys;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.RegisterEvent;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.ElaraEntity;

/** NeoForge 1.21.1 extended menu registration via IMenuTypeExtension + player.openMenu. */
public final class ModScreens {
    private ModScreens() {}

    public static ScreenHandlerType<CompanionScreenHandler> COMPANION;

    public static void onRegister(RegisterEvent event) {
        event.register(RegistryKeys.SCREEN_HANDLER, helper -> {
            COMPANION = IMenuTypeExtension.create((syncId, inv, buf) ->
                new CompanionScreenHandler(syncId, inv, CompanionScreenData.CODEC.decode(buf)));
            helper.register(Identifier.of(ElaraMod.MOD_ID, "companion"), COMPANION);
        });
    }

    public static void open(ServerPlayerEntity player, ElaraEntity elara) {
        String name = elara.getEffectiveDisplayName();
        CompanionScreenData data = new CompanionScreenData(
            elara.getId(), elara.getAffection(), name, elara.getActivity(),
            String.join("\n", elara.taskLabels()),
            xyz.apollodorus.elara.modpack.AccessoryBridge.activeSummary(elara));
        player.openMenu(
            new SimpleNamedScreenHandlerFactory(
                (syncId, inv, p) -> new CompanionScreenHandler(syncId, inv, new CompanionInventory(elara), data),
                Text.literal(name)),
            buf -> CompanionScreenData.CODEC.encode(buf, data));
    }

    public static void register() {}
}
