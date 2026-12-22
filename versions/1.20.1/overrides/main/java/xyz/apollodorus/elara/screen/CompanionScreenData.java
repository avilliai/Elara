package xyz.apollodorus.elara.screen;

import net.minecraft.network.PacketByteBuf;

public record CompanionScreenData(
    int entityId,
    int affection,
    String name,
    String activity,
    String tasksData,
    String accessorySummary
) {
    public void write(PacketByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeVarInt(affection);
        buf.writeString(name == null ? "" : name);
        buf.writeString(activity == null ? "" : activity);
        buf.writeString(tasksData == null ? "" : tasksData);
        buf.writeString(accessorySummary == null ? "" : accessorySummary);
    }

    public static CompanionScreenData read(PacketByteBuf buf) {
        return new CompanionScreenData(
            buf.readVarInt(),
            buf.readVarInt(),
            buf.readString(),
            buf.readString(),
            buf.readString(),
            buf.readString()
        );
    }
}
