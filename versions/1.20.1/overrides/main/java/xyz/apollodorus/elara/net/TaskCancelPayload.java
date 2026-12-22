package xyz.apollodorus.elara.net;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

public record TaskCancelPayload(int entityId, int index) implements ElaraPacket {
    public static final Identifier ID = new Identifier(ElaraMod.MOD_ID, "task_cancel");
    @Override public Identifier packetId() { return ID; }
    @Override
    public void write(PacketByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeVarInt(index);
    }
    public static TaskCancelPayload read(PacketByteBuf buf) {
        return new TaskCancelPayload(buf.readVarInt(), buf.readVarInt());
    }
}
