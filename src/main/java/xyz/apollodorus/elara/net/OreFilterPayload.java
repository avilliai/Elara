package xyz.apollodorus.elara.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

import java.util.ArrayList;
import java.util.List;

/**
 * Client -> server: updates Elara's global Ore Filter ({@code excludedOres} for vanilla opt-out
 * and {@code enabledModdedOres} for modpack ore opt-in).
 */
public record OreFilterPayload(
        List<String> excludedOres,
        List<String> enabledModdedOres
) implements CustomPayload {

    public static final CustomPayload.Id<OreFilterPayload> ID =
        new CustomPayload.Id<>(Identifier.of(ElaraMod.MOD_ID, "ore_filter_update"));

    public static final PacketCodec<RegistryByteBuf, OreFilterPayload> CODEC =
        PacketCodec.of(OreFilterPayload::write, OreFilterPayload::read);

    private void write(RegistryByteBuf buf) {
        writeList(buf, excludedOres);
        writeList(buf, enabledModdedOres);
    }

    private static OreFilterPayload read(RegistryByteBuf buf) {
        return new OreFilterPayload(readList(buf), readList(buf));
    }

    private static void writeList(RegistryByteBuf buf, List<String> list) {
        int n = list == null ? 0 : list.size();
        buf.writeVarInt(n);
        if (list != null) {
            for (String s : list) buf.writeString(s == null ? "" : s);
        }
    }

    private static List<String> readList(RegistryByteBuf buf) {
        int n = Math.max(0, Math.min(2048, buf.readVarInt()));
        List<String> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String s = buf.readString();
            if (!s.isBlank()) out.add(s.trim());
        }
        return out;
    }

    @Override
    public CustomPayload.Id<OreFilterPayload> getId() {
        return ID;
    }
}
