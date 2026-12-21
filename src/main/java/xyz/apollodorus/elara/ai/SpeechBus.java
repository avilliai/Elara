package xyz.apollodorus.elara.ai;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.net.SpeechPayload;
import xyz.apollodorus.elara.platform.ElaraPlatform;

/**
 * Delivers Elara's spoken lines to players' chat boxes and triggers client bubbles + Breeze TTS.
 * Automatically adapts between singleplayer and multiplayer servers:
 * <ul>
 *   <li>Solo / 1 player online: behaves identically to singleplayer (&lt;Name&gt; + full TTS).</li>
 *   <li>Multiplayer (2+ players online): labels non-owner chat as &lt;Owner的Name&gt; (or owner-only if configured)
 *       and mutes TTS for bystanders when {@code multiplayer.ownerOnlyTts=true} while keeping speech bubbles visible!</li>
 * </ul>
 */
public final class SpeechBus {
    private SpeechBus() {}

    public static void speak(ElaraEntity elara, String text) {
        if (elara == null || text == null || text.isBlank()) return;
        MinecraftServer server = elara.getEntityWorld().getServer();
        if (server == null) return;

        ElaraConfig cfg = ConfigManager.get();
        String name = elara.getEffectiveDisplayName();
        String[] parts = text.split("\\|\\|");
        double r = Math.max(24.0, cfg.behavior.chatRadius + 8.0);
        double r2 = r * r;

        var players = server.getPlayerManager().getPlayerList();
        boolean multi = players.size() > 1;
        PlayerEntity owner = elara.getOwner();
        String ownerTag = (owner != null) ? (owner.getName().getString() + "的" + name) : name;

        for (ServerPlayerEntity p : players) {
            if (p.getEntityWorld() != elara.getEntityWorld()) continue;
            boolean isOwner = elara.isOwner(p);
            if (!isOwner && p.squaredDistanceTo(elara) > r2) continue;

            boolean sendChat = isOwner || !multi || !cfg.multiplayer.ownerOnlyChat;
            if (sendChat) {
                String label = (multi && !isOwner) ? ownerTag : name;
                Formatting nameColor = isOwner ? Formatting.AQUA : Formatting.GRAY;
                for (String part : parts) {
                    String clean = part.trim();
                    if (clean.isEmpty()) continue;
                    p.sendMessage(Text.literal("<" + label + "> ").formatted(nameColor)
                        .append(Text.literal(clean).formatted(Formatting.WHITE)), false);
                }
            }

            boolean playTts = isOwner || !multi || !cfg.multiplayer.ownerOnlyTts;
            if (isOwner || p.squaredDistanceTo(elara) <= r2) {
                ElaraPlatform.sendToPlayer(p, new SpeechPayload(elara.getId(), text, playTts));
            }
        }
    }
}
