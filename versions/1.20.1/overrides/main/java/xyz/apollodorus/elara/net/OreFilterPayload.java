package xyz.apollodorus.elara.net;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

import java.util.ArrayList;
import java.util.List;

public record OreFilterPayload(List<String> excludedOres, List<String> enabledModdedOres) implements ElaraPacket {
    public static final Identifier ID = new Identifier(ElaraMod.MOD_ID, "ore_filter_update");
    @Override public Identifier packetId() { return ID; }
    @Override
    public void write(PacketByteBuf buf) {
        writeList(buf, excludedOres);
        writeList(buf, enabledModdedOres);
    }
    public static OreFilterPayload read(PacketByteBuf buf) {
        return new OreFilterPayload(readList(buf), readList(buf));
    }
    private static void writeList(PacketByteBuf buf, List<String> list) {
        int n = list == null ? 0 : list.size();
        buf.writeVarInt(n);
        if (list != null) for (String s : list) buf.writeString(s == null ? "" : s);
    }
    private static List<String> readList(PacketByteBuf buf) {
        int n = Math.max(0, Math.min(2048, buf.readVarInt()));
        List<String> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) { String s = buf.readString(); if (!s.isBlank()) out.add(s.trim()); }
        return out;
    }
}
