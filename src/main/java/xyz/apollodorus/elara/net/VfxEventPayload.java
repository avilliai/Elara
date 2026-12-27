package xyz.apollodorus.elara.net;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.platform.ElaraPlatform;

/**
 * Server -> client volumetric 3D VFX, Hitstop, Afterimage Ghost, Trauma Camera Shake &amp; Optional Photon2 FX trigger.
 */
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
) implements CustomPayload {

    // ---- Effect Type IDs ----
    public static final int VFX_SLASH_ARC         = 1;  // Single 3D crescent ribbon slash (1A / 2A / counter)
    public static final int VFX_X_SLASH           = 2;  // High-contrast twin diagonal X-slash (F2 2A / counter)
    public static final int VFX_DIMENSION_RIFT    = 3;  // Triple spatial tear ribbons + delayed shatter (裂穹星斩)
    public static final int VFX_PRISM_MIRROR      = 4;  // Octagonal mirror ring + refracted stasis beams (折光星镜)
    public static final int VFX_STAR_BUTTERFLIES  = 5;  // 3D hinged Bezier starlight butterflies (星蝶徊光)
    public static final int VFX_VOLUMETRIC_BEAM   = 6;  // Crossed-plane + helical railgun beam (苍穹星枪 / 星枢裁决)
    public static final int VFX_ORBITAL_BLADES    = 7;  // Converging 3D orbital starlight spears (3A / 5A)
    public static final int VFX_STAR_DOMAIN       = 8;  // Colossal Stellarealm Liberation + 8 lances + orbital beam (星海终末域)
    public static final int VFX_PLUNGE_BREAKER    = 9;  // Vertical spiral plunge slash + ground shockwaves (陨星裂地斩)
    public static final int VFX_WALTZ_STORM       = 10; // Triple 360° airborne blade ribbons (星穹华尔兹)
    public static final int VFX_PERFECT_DODGE     = 11; // Time-dilation halo + frozen skeletal afterimage + butterflies (时停星影)
    public static final int VFX_INTRO_ARRIVAL     = 12; // Intro Skill arrival prism burst + butterflies (晨星变奏)
    public static final int VFX_SHOCKWAVE_BURST   = 13; // Crisp single shockwave ripple (斥力 / 巨型陨晶)
    public static final int VFX_AFTERIMAGE_ONLY   = 14; // Pure frozen skeletal ghost snapshot (multi-blink combo step)
    public static final int VFX_MINI_RING         = 15; // Tiny translucent hairline ring for palm/meditation idles

    // ---- Feature Flag Bitmask ----
    public static final int FLAG_FORM_TWO    = 1;
    public static final int FLAG_HITSTOP     = 1 << 1;
    public static final int FLAG_SHAKE_LIGHT = 1 << 2;
    public static final int FLAG_SHAKE_HEAVY = 1 << 3;
    public static final int FLAG_AFTERIMAGE  = 1 << 4;
    public static final int FLAG_DODGE_FLASH = 1 << 5;
    public static final int FLAG_FOV_PUNCH   = 1 << 6;
    public static final int FLAG_REVERSE_ARC = 1 << 7;

    public static final CustomPayload.Id<VfxEventPayload> ID =
        new CustomPayload.Id<>(Identifier.of(ElaraMod.MOD_ID, "vfx_event"));

    public static final PacketCodec<RegistryByteBuf, VfxEventPayload> CODEC =
        PacketCodec.of(VfxEventPayload::write, VfxEventPayload::read);

    public void write(RegistryByteBuf buf) {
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

    public static VfxEventPayload read(RegistryByteBuf buf) {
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

    @Override
    public CustomPayload.Id<VfxEventPayload> getId() {
        return ID;
    }

    /** Broadcasts this 3D VFX event cleanly to all players within 64 blocks on both SP and multiplayer servers. */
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
