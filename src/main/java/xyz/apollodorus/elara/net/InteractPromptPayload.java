package xyz.apollodorus.elara.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

/**
 * Server -> client: displays a delicate Galgame/2077-style floating interactive prompt pill on HUD
 * (e.g. when Elara extends her hand inviting you to hold hands to check a chest or go to sleep together).
 */
public record InteractPromptPayload(int entityId, String promptText, int ttlTicks) implements CustomPayload {
    public static final CustomPayload.Id<InteractPromptPayload> ID =
        new CustomPayload.Id<>(Identifier.of(ElaraMod.MOD_ID, "interact_prompt"));

    public static final PacketCodec<RegistryByteBuf, InteractPromptPayload> CODEC = PacketCodec.tuple(
        PacketCodecs.VAR_INT, InteractPromptPayload::entityId,
        PacketCodecs.STRING, InteractPromptPayload::promptText,
        PacketCodecs.VAR_INT, InteractPromptPayload::ttlTicks,
        InteractPromptPayload::new
    );

    public static InteractPromptPayload clear() {
        return new InteractPromptPayload(-1, "", 0);
    }

    @Override
    public CustomPayload.Id<InteractPromptPayload> getId() {
        return ID;
    }
}
