package xyz.apollodorus.elara.net;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

public record TaskQueueSyncPayload(int entityId, String activity, String tasksData) implements ElaraPacket {
    public static final Identifier ID = new Identifier(ElaraMod.MOD_ID, "task_queue_sync");
    @Override public Identifier packetId() { return ID; }
    @Override
    public void write(PacketByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeString(activity == null ? "" : activity);
        buf.writeString(tasksData == null ? "" : tasksData);
    }
    public static TaskQueueSyncPayload read(PacketByteBuf buf) {
        return new TaskQueueSyncPayload(buf.readVarInt(), buf.readString(), buf.readString());
    }
}
