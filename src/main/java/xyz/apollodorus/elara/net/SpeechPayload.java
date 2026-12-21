package xyz.apollodorus.elara.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

/** Server -> client: speech bubble + optional Breeze TTS synthesis text (playTts=false shows bubble only in multiplayer). */
public record SpeechPayload(int entityId, String text, boolean playTts) implements CustomPayload {
    public static final CustomPayload.Id<SpeechPayload> ID =
        new CustomPayload.Id<>(Identifier.of(ElaraMod.MOD_ID, "speech"));

    public static final PacketCodec<RegistryByteBuf, SpeechPayload> CODEC = PacketCodec.tuple(
        PacketCodecs.VAR_INT, SpeechPayload::entityId,
        PacketCodecs.STRING, SpeechPayload::text,
        PacketCodecs.BOOLEAN, SpeechPayload::playTts,
        SpeechPayload::new
    );

    @Override
    public CustomPayload.Id<SpeechPayload> getId() {
        return ID;
    }

    public static java.util.List<String> segments(String text) {
        if (text == null || text.isBlank()) return java.util.List.of();
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String p : text.split("\\|\\|")) {
            String clean = p.trim();
            if (!clean.isEmpty()) out.add(clean);
        }
        return out;
    }

    public static String stripBars(String text) {
        if (text == null) return "";
        return text.replace("||", "，").replaceAll("\\s+", " ").trim();
    }
}
