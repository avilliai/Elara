package xyz.apollodorus.elara.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

/**
 * C2S payload for managing Elara's unified Task Queue directly from the in-game Panel UI.
 * Supported actions: {@code ADD}, {@code ADD_FRONT}, {@code CANCEL}, {@code MOVE_UP}, {@code MOVE_DOWN}, {@code CLEAR}, {@code REFRESH}.
 */
public record TaskQueueActionPayload(
    int entityId,
    String action,
    int index,
    String kind,
    String param,
    int count
) implements CustomPayload {
    public static final Id<TaskQueueActionPayload> ID = new Id<>(Identifier.of(ElaraMod.MOD_ID, "task_queue_action"));
    public static final PacketCodec<RegistryByteBuf, TaskQueueActionPayload> CODEC = PacketCodec.tuple(
        PacketCodecs.VAR_INT, TaskQueueActionPayload::entityId,
        PacketCodecs.STRING,  TaskQueueActionPayload::action,
        PacketCodecs.VAR_INT, TaskQueueActionPayload::index,
        PacketCodecs.STRING,  TaskQueueActionPayload::kind,
        PacketCodecs.STRING,  TaskQueueActionPayload::param,
        PacketCodecs.VAR_INT, TaskQueueActionPayload::count,
        TaskQueueActionPayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() { return ID; }
}
