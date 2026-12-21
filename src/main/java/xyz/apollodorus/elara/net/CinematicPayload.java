package xyz.apollodorus.elara.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;

/**
 * Server -> client: triggers a smooth Cyberpunk 2077-style 60/144fps sub-tick interpolated first-person camera scene
 * tracking Elara's face, outstretched hand, or bedside sleeping silhouette (with optional subtle FOV zoom, organic
 * handheld breathing sway, roll tilt, and soft letterbox framing).
 */
public record CinematicPayload(
    int entityId,
    int sceneId,
    int durationTicks,
    float targetYOffset,
    float fovDelta,
    float rollDeg,
    boolean cinemaBars
) implements CustomPayload {
    public static final int SCENE_CLEAR             = 0;
    public static final int SCENE_UNDERWATER_KISS   = 1;
    public static final int SCENE_GOODNIGHT_KISS    = 2;
    public static final int SCENE_BED_CUDDLE        = 3;
    public static final int SCENE_MORNING_WAKE      = 4;
    public static final int SCENE_HAND_OFFER_GLANCE = 5;
    public static final int SCENE_DEATH_REVIVE      = 6;
    public static final int SCENE_HAND_HOLD_WALK    = 7;
    public static final int SCENE_HAND_ARRIVE       = 8;
    public static final int SCENE_FORM2_AWAKEN      = 9;
    public static final int SCENE_SUNSET_MOMENT     = 10;
    public static final int SCENE_THUNDER_CLING     = 11;
    public static final int SCENE_REUNION_WAVE      = 12;
    public static final int SCENE_GAZE_PULL_KISS    = 13;
    public static final int SCENE_GAZE_HUG          = 14;
    public static final int SCENE_GAZE_HEADPAT      = 15;
    public static final int SCENE_GAZE_INTIMATE     = 16;
    public static final int SCENE_LAP_CUDDLE        = 17;
    public static final int SCENE_LAP_TICKLE        = 18;
    public static final int SCENE_TEASE_REACTION    = 19;
    public static final int SCENE_RAIN_SHELTER      = 20;
    public static final int SCENE_STARGAZE          = 21;
    public static final int SCENE_FEED_CARE         = 22;

    /** True for ambient free-look cinema framing scenes (letterbox + subtle lens depth, ZERO camera hijack!). */
    public static boolean isFreeLookScene(int sceneId) {
        return sceneId == SCENE_HAND_HOLD_WALK
            || sceneId == SCENE_FORM2_AWAKEN
            || sceneId == SCENE_SUNSET_MOMENT
            || sceneId == SCENE_THUNDER_CLING
            || sceneId == SCENE_REUNION_WAVE
            || sceneId == SCENE_RAIN_SHELTER
            || sceneId == SCENE_STARGAZE;
    }

    public static final CustomPayload.Id<CinematicPayload> ID =
        new CustomPayload.Id<>(Identifier.of(ElaraMod.MOD_ID, "cinematic"));

    public static final PacketCodec<RegistryByteBuf, CinematicPayload> CODEC =
        PacketCodec.of(CinematicPayload::write, CinematicPayload::read);

    public static CinematicPayload clear() {
        return new CinematicPayload(-1, SCENE_CLEAR, 0, 1.4f, 0f, 0f, false);
    }

    private void write(RegistryByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeVarInt(sceneId);
        buf.writeVarInt(durationTicks);
        buf.writeFloat(targetYOffset);
        buf.writeFloat(fovDelta);
        buf.writeFloat(rollDeg);
        buf.writeBoolean(cinemaBars);
    }

    private static CinematicPayload read(RegistryByteBuf buf) {
        return new CinematicPayload(
            buf.readVarInt(),
            buf.readVarInt(),
            buf.readVarInt(),
            buf.readFloat(),
            buf.readFloat(),
            buf.readFloat(),
            buf.readBoolean()
        );
    }

    @Override
    public CustomPayload.Id<CinematicPayload> getId() {
        return ID;
    }
}
