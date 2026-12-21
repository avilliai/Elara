package xyz.apollodorus.elara.screen;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;

/**
 * Opening payload for the companion panel: enough for the client to render the
 * affection bar, current activity, active accessory summary, and task queue snapshot.
 */
public record CompanionScreenData(
    int entityId,
    int affection,
    String name,
    String activity,
    String tasksData,
    String accessorySummary
) {
    public static final PacketCodec<RegistryByteBuf, CompanionScreenData> CODEC = PacketCodec.tuple(
        PacketCodecs.VAR_INT, CompanionScreenData::entityId,
        PacketCodecs.VAR_INT, CompanionScreenData::affection,
        PacketCodecs.STRING,  CompanionScreenData::name,
        PacketCodecs.STRING,  CompanionScreenData::activity,
        PacketCodecs.STRING,  CompanionScreenData::tasksData,
        PacketCodecs.STRING,  CompanionScreenData::accessorySummary,
        CompanionScreenData::new);
}
