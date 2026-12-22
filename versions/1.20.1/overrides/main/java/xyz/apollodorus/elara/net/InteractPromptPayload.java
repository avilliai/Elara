package xyz.apollodorus.elara.net;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

public record InteractPromptPayload(int entityId, String promptText, int ttlTicks) implements ElaraPacket {
    public static final Identifier ID = new Identifier(ElaraMod.MOD_ID, "interact_prompt");

    public static InteractPromptPayload clear() { return new InteractPromptPayload(-1, "", 0); }

    @Override public Identifier packetId() { return ID; }

    @Override
    public void write(PacketByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeString(promptText == null ? "" : promptText);
        buf.writeVarInt(ttlTicks);
    }

    public static InteractPromptPayload read(PacketByteBuf buf) {
        return new InteractPromptPayload(buf.readVarInt(), buf.readString(), buf.readVarInt());
    }
}
