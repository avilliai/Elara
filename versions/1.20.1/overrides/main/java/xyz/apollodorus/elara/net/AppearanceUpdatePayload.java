package xyz.apollodorus.elara.net;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

public record AppearanceUpdatePayload(int entityId, String displayName, String skinTexture, String skinTextureForm2) implements ElaraPacket {
    public static final Identifier ID = new Identifier(ElaraMod.MOD_ID, "appearance_update");
    @Override public Identifier packetId() { return ID; }
    @Override
    public void write(PacketByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeString(displayName == null ? "" : displayName);
        buf.writeString(skinTexture == null ? "" : skinTexture);
        buf.writeString(skinTextureForm2 == null ? "" : skinTextureForm2);
    }
    public static AppearanceUpdatePayload read(PacketByteBuf buf) {
        return new AppearanceUpdatePayload(buf.readVarInt(), buf.readString(), buf.readString(), buf.readString());
    }
}
