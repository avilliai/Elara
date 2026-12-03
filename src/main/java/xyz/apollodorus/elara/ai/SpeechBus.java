package xyz.apollodorus.elara.ai;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.net.SpeechPayload;

/** Delivers Elara's spoken lines to nearby players' chat boxes and triggers client bubbles + Breeze TTS. */
public final class SpeechBus {
    private SpeechBus() {}

    public static void speak(ElaraEntity elara, String text) {
        if (elara == null || text == null || text.isBlank()) return;
        MinecraftServer server = elara.getEntityWorld().getServer();
        if (server == null) return;

        String name = ConfigManager.get().persona.displayName;
        String[] parts = text.split("\\|\\|");
        double r = Math.max(24.0, ConfigManager.get().behavior.chatRadius + 8.0);
        double r2 = r * r;

        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (p.getEntityWorld() != elara.getEntityWorld()) continue;
            if (p.squaredDistanceTo(elara) > r2) continue;
            for (String part : parts) {
                String clean = part.trim();
                if (clean.isEmpty()) continue;
                p.sendMessage(Text.literal("<" + name + "> ").formatted(Formatting.AQUA)
                    .append(Text.literal(clean).formatted(Formatting.WHITE)), false);
            }
            ServerPlayNetworking.send(p, new SpeechPayload(elara.getId(), text));
        }
    }
}
