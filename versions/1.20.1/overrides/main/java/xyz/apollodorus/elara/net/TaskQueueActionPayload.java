package xyz.apollodorus.elara.net;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

public record TaskQueueActionPayload(int entityId, String action, int index, String kind, String param, int count) implements ElaraPacket {
    public static final Identifier ID = new Identifier(ElaraMod.MOD_ID, "task_queue_action");
    @Override public Identifier packetId() { return ID; }
    @Override
    public void write(PacketByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeString(action == null ? "" : action);
        buf.writeVarInt(index);
        buf.writeString(kind == null ? "" : kind);
        buf.writeString(param == null ? "" : param);
        buf.writeVarInt(count);
    }
    public static TaskQueueActionPayload read(PacketByteBuf buf) {
        return new TaskQueueActionPayload(buf.readVarInt(), buf.readString(), buf.readVarInt(), buf.readString(), buf.readString(), buf.readVarInt());
    }
}
