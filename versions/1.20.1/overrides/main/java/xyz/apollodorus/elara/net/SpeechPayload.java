package xyz.apollodorus.elara.net;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

public record SpeechPayload(int entityId, String text, boolean playTts, boolean important) implements ElaraPacket {
    public static final Identifier ID = new Identifier(ElaraMod.MOD_ID, "speech");

    @Override public Identifier packetId() { return ID; }

    @Override
    public void write(PacketByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeString(text == null ? "" : text);
        buf.writeBoolean(playTts);
        buf.writeBoolean(important);
    }

    public static SpeechPayload read(PacketByteBuf buf) {
        return new SpeechPayload(buf.readVarInt(), buf.readString(), buf.readBoolean(), buf.readBoolean());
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
