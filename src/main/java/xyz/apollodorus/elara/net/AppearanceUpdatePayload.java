package xyz.apollodorus.elara.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

/**
 * Client -> server: lightweight per-owner companion appearance update (custom displayName &amp; Form 1/2 skin specs).
 * Completely decoupled from {@link ConfigUpdatePayload} so non-OP players on multiplayer servers can customize their
 * own Elara's skin/name without ever touching or overwriting server LLM/RAG API keys!
 */
public record AppearanceUpdatePayload(
    int entityId,
    String displayName,
    String skinTexture,
    String skinTextureForm2
) implements CustomPayload {
    public static final CustomPayload.Id<AppearanceUpdatePayload> ID =
        new CustomPayload.Id<>(Identifier.of(ElaraMod.MOD_ID, "appearance_update"));

    public static final PacketCodec<RegistryByteBuf, AppearanceUpdatePayload> CODEC = PacketCodec.tuple(
        PacketCodecs.VAR_INT, AppearanceUpdatePayload::entityId,
        PacketCodecs.STRING, AppearanceUpdatePayload::displayName,
        PacketCodecs.STRING, AppearanceUpdatePayload::skinTexture,
        PacketCodecs.STRING, AppearanceUpdatePayload::skinTextureForm2,
        AppearanceUpdatePayload::new
    );

    @Override
    public CustomPayload.Id<AppearanceUpdatePayload> getId() {
        return ID;
    }
}
