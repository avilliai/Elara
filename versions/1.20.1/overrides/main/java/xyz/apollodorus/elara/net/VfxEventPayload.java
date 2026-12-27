package xyz.apollodorus.elara.net;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.platform.ElaraPlatform;

/** 1.20.1 Server -> client volumetric 3D VFX, Hitstop, Afterimage Ghost &amp; Camera Shake packet. */
public record VfxEventPayload(
    int entityId,
    int effectType,
    double x, double y, double z,
    double tx, double ty, double tz,
    float scale,
    float yawDeg,
    int primaryColor,
    int secondaryColor,
    int flags
) implements ElaraPacket {

    public static final int VFX_SLASH_ARC         = 1;
    public static final int VFX_X_SLASH           = 2;
    public static final int VFX_DIMENSION_RIFT    = 3;
    public static final int VFX_PRISM_MIRROR      = 4;
    public static final int VFX_STAR_BUTTERFLIES  = 5;
    public static final int VFX_VOLUMETRIC_BEAM   = 6;
    public static final int VFX_ORBITAL_BLADES    = 7;
    public static final int VFX_STAR_DOMAIN       = 8;
    public static final int VFX_PLUNGE_BREAKER    = 9;
    public static final int VFX_WALTZ_STORM       = 10;
    public static final int VFX_PERFECT_DODGE     = 11;
    public static final int VFX_INTRO_ARRIVAL     = 12;
    public static final int VFX_SHOCKWAVE_BURST   = 13;
    public static final int VFX_AFTERIMAGE_ONLY   = 14;
    public static final int VFX_MINI_RING         = 15;

    public static final int FLAG_FORM_TWO    = 1;
    public static final int FLAG_HITSTOP     = 1 << 1;
    public static final int FLAG_SHAKE_LIGHT = 1 << 2;
    public static final int FLAG_SHAKE_HEAVY = 1 << 3;
    public static final int FLAG_AFTERIMAGE  = 1 << 4;
    public static final int FLAG_DODGE_FLASH = 1 << 5;
    public static final int FLAG_FOV_PUNCH   = 1 << 6;
    public static final int FLAG_REVERSE_ARC = 1 << 7;

    public static final Identifier ID = new Identifier(ElaraMod.MOD_ID, "vfx_event");

    @Override
    public Identifier packetId() {
        return ID;
    }

    @Override
    public void write(PacketByteBuf buf) {
        buf.writeVarInt(entityId);
        buf.writeVarInt(effectType);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeDouble(tx);
        buf.writeDouble(ty);
        buf.writeDouble(tz);
        buf.writeFloat(scale);
        buf.writeFloat(yawDeg);
        buf.writeInt(primaryColor);
        buf.writeInt(secondaryColor);
        buf.writeVarInt(flags);
    }

    public static VfxEventPayload read(PacketByteBuf buf) {
        return new VfxEventPayload(
            buf.readVarInt(),
            buf.readVarInt(),
            buf.readDouble(), buf.readDouble(), buf.readDouble(),
            buf.readDouble(), buf.readDouble(), buf.readDouble(),
            buf.readFloat(),
            buf.readFloat(),
            buf.readInt(),
            buf.readInt(),
            buf.readVarInt()
        );
    }

    public static void broadcast(ServerWorld sw, VfxEventPayload payload) {
        if (sw == null || payload == null) return;
        for (ServerPlayerEntity sp : sw.getPlayers()) {
            double dx = sp.getX() - payload.x;
            double dy = sp.getY() - payload.y;
            double dz = sp.getZ() - payload.z;
            if (dx * dx + dy * dy + dz * dz <= 64.0 * 64.0) {
                ElaraPlatform.sendToPlayer(sp, payload);
            }
        }
    }
}
