package xyz.apollodorus.elara.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

/** S2C payload pushing Elara's live Task Queue snapshot back to the client's open Task Queue screen. */
public record TaskQueueSyncPayload(int entityId, String activity, String tasksData) implements CustomPayload {
    public static final Id<TaskQueueSyncPayload> ID = new Id<>(Identifier.of(ElaraMod.MOD_ID, "task_queue_sync"));
    public static final PacketCodec<RegistryByteBuf, TaskQueueSyncPayload> CODEC = PacketCodec.tuple(
        PacketCodecs.VAR_INT, TaskQueueSyncPayload::entityId,
        PacketCodecs.STRING,  TaskQueueSyncPayload::activity,
        PacketCodecs.STRING,  TaskQueueSyncPayload::tasksData,
        TaskQueueSyncPayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() { return ID; }
}
