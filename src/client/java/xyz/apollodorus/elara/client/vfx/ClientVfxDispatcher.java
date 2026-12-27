package xyz.apollodorus.elara.client.vfx;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import xyz.apollodorus.elara.client.anim.ElaraPoseBlender;
import xyz.apollodorus.elara.net.VfxEventPayload;

/**
 * Central client-side dispatcher receiving {@link VfxEventPayload} packets and orchestrating:
 * <ol>
 *   <li>Native Photon-inspired 3D volumetric VFX ({@link ElaraVfxEngine})</li>
 *   <li>EntityStudio-inspired Hitstop freeze &amp; Frozen Pose Afterimage Ghosts ({@link ElaraPoseBlender})</li>
 *   <li>Trauma camera shake, FOV punch &amp; radial dodge/liberation edge glow ({@link ClientCombatFeel})</li>
 *   <li>Optional Low-Drag-MC Photon2 {@code assets/elara/fx/*.fx} runtime playback ({@link PhotonVfxBridge})</li>
 * </ol>
 */
public final class ClientVfxDispatcher {
    private ClientVfxDispatcher() {}

    public static void handle(VfxEventPayload p) {
        if (p == null) return;
        int id = p.entityId();
        boolean formTwo = (p.flags() & VfxEventPayload.FLAG_FORM_TWO) != 0;
        boolean reverse = (p.flags() & VfxEventPayload.FLAG_REVERSE_ARC) != 0;
        float scale = Math.max(0.35f, p.scale());
        int c1 = p.primaryColor() != 0 ? p.primaryColor() : (formTwo ? ElaraVfxEngine.STAR_GOLD : ElaraVfxEngine.ICE_BLUE);
        int c2 = p.secondaryColor() != 0 ? p.secondaryColor() : (formTwo ? ElaraVfxEngine.CYAN_GLOW : ElaraVfxEngine.CLOUD_WHITE);

        // 1. Native 3D Volumetric VFX Choreography
        String photonKey = switch (p.effectType()) {
            case VfxEventPayload.VFX_SLASH_ARC -> {
                float sweep = reverse ? -185f : 185f;
                float roll = reverse ? -24f : 26f;
                ElaraVfxEngine.spawnSlashArc(id, p.x(), p.y(), p.z(), p.yawDeg(), 10f, roll,
                    2.25f * scale, sweep, c1, c2, formTwo, 0.0f);
                yield formTwo ? "f2_slash_arc" : "f1_slash_arc";
            }
            case VfxEventPayload.VFX_X_SLASH -> {
                ElaraVfxEngine.spawnXSlash(id, p.x(), p.y(), p.z(), p.yawDeg(), scale, c1, c2, formTwo);
                yield "f2_x_slash";
            }
            case VfxEventPayload.VFX_DIMENSION_RIFT -> {
                ElaraVfxEngine.spawnDimensionRift(id, p.tx(), p.ty(), p.tz(), p.yawDeg(), scale);
                yield "f2_dimension_rift";
            }
            case VfxEventPayload.VFX_PRISM_MIRROR -> {
                ElaraVfxEngine.spawnPrismMirror(id, p.x(), p.y(), p.z(), p.tx(), p.ty(), p.tz(), scale);
                yield "f1_prism_mirror";
            }
            case VfxEventPayload.VFX_STAR_BUTTERFLIES -> {
                ElaraVfxEngine.spawnStarButterflies(id, p.x(), p.y(), p.z(), p.tx(), p.ty(), p.tz(), scale, formTwo);
                yield "f1_star_butterflies";
            }
            case VfxEventPayload.VFX_VOLUMETRIC_BEAM -> {
                ElaraVfxEngine.spawnVolumetricBeam(id, p.x(), p.y(), p.z(), p.tx(), p.ty(), p.tz(),
                    0.38f * scale, c1, c2, formTwo || scale >= 1.15f);
                yield formTwo ? "f2_railgun_beam" : "f1_forte_beam";
            }
            case VfxEventPayload.VFX_ORBITAL_BLADES -> {
                ElaraVfxEngine.spawnOrbitalBladeVolley(id, p.tx(), p.ty(), p.tz(), scale, formTwo ? 6 : 4);
                yield "f2_orbital_blades";
            }
            case VfxEventPayload.VFX_STAR_DOMAIN -> {
                ElaraVfxEngine.spawnStarDomainLiberation(id, p.tx(), p.ty(), p.tz(), scale);
                yield "f2_star_domain";
            }
            case VfxEventPayload.VFX_PLUNGE_BREAKER -> {
                ElaraVfxEngine.spawnPlungeBreaker(id, p.x(), p.y(), p.z(), p.tx(), p.ty(), p.tz(), scale);
                yield "f2_plunge_breaker";
            }
            case VfxEventPayload.VFX_WALTZ_STORM -> {
                ElaraVfxEngine.spawnWaltzStorm(id, p.x(), p.y(), p.z(), scale);
                yield "f2_waltz_storm";
            }
            case VfxEventPayload.VFX_PERFECT_DODGE -> {
                ElaraVfxEngine.spawnPerfectDodgeHalo(id, p.x(), p.y(), p.z(), p.tx(), p.ty(), p.tz(), formTwo);
                yield "perfect_dodge";
            }
            case VfxEventPayload.VFX_INTRO_ARRIVAL -> {
                ElaraVfxEngine.spawnShockwaveRipple(id, p.x(), p.y() + 0.12, p.z(), 2.1f * scale, 0.36f, c1, 85);
                ElaraVfxEngine.spawnStarButterflies(id, p.x(), p.y() + 1.1, p.z(), p.tx(), p.ty() + 0.6, p.tz(), scale * 0.78f, formTwo);
                yield "intro_starfall";
            }
            case VfxEventPayload.VFX_SHOCKWAVE_BURST -> {
                ElaraVfxEngine.spawnShockwaveRipple(id, p.x(), p.y(), p.z(), 2.8f * scale, 0.38f, c1, 100);
                yield "shockwave_burst";
            }
            case VfxEventPayload.VFX_MINI_RING -> {
                ElaraVfxEngine.spawnMiniHalo(id, p.x(), p.y(), p.z(), scale, 1.45f, c1);
                yield "";
            }
            case VfxEventPayload.VFX_AFTERIMAGE_ONLY -> "afterimage";
            default -> "";
        };

        // 2. Frozen Skeletal Pose Afterimage Ghost (EntityStudio FrozenPoseMesh style!)
        if ((p.flags() & VfxEventPayload.FLAG_AFTERIMAGE) != 0) {
            int ghostTint = formTwo ? ElaraVfxEngine.CYAN_GLOW : ElaraVfxEngine.ICE_BLUE;
            ElaraPoseBlender.spawnAfterimage(id, p.x(), p.y(), p.z(), p.yawDeg(), formTwo, ghostTint, formTwo ? 0.56f : 0.48f);
        }

        // 3. Wuthering Waves Hitstop (顿帧)
        if ((p.flags() & VfxEventPayload.FLAG_HITSTOP) != 0) {
            boolean heavy = (p.flags() & VfxEventPayload.FLAG_SHAKE_HEAVY) != 0;
            ElaraPoseBlender.triggerHitstop(id, heavy ? 0.085f : 0.052f, heavy ? 0.048f : 0.028f);
        }

        // 4. Distance-Attenuated Trauma Camera Shake, Action FOV Punch & Radial Edge Flash
        double impactX = (p.effectType() == VfxEventPayload.VFX_DIMENSION_RIFT
            || p.effectType() == VfxEventPayload.VFX_STAR_DOMAIN
            || p.effectType() == VfxEventPayload.VFX_PLUNGE_BREAKER) ? p.tx() : p.x();
        double impactY = (p.effectType() == VfxEventPayload.VFX_DIMENSION_RIFT
            || p.effectType() == VfxEventPayload.VFX_STAR_DOMAIN
            || p.effectType() == VfxEventPayload.VFX_PLUNGE_BREAKER) ? p.ty() : p.y();
        double impactZ = (p.effectType() == VfxEventPayload.VFX_DIMENSION_RIFT
            || p.effectType() == VfxEventPayload.VFX_STAR_DOMAIN
            || p.effectType() == VfxEventPayload.VFX_PLUNGE_BREAKER) ? p.tz() : p.z();

        if ((p.flags() & VfxEventPayload.FLAG_SHAKE_HEAVY) != 0) {
            ClientCombatFeel.addImpactShake(0.68f, impactX, impactY, impactZ);
        } else if ((p.flags() & VfxEventPayload.FLAG_SHAKE_LIGHT) != 0) {
            ClientCombatFeel.addImpactShake(0.32f, impactX, impactY, impactZ);
        }

        if ((p.flags() & VfxEventPayload.FLAG_FOV_PUNCH) != 0) {
            float fovDelta = p.effectType() == VfxEventPayload.VFX_PERFECT_DODGE ? -4.2f : 5.4f;
            ClientCombatFeel.triggerFovPunch(fovDelta, 0.30f, impactX, impactY, impactZ);
        }

        if ((p.flags() & VfxEventPayload.FLAG_DODGE_FLASH) != 0) {
            int flashCol = p.effectType() == VfxEventPayload.VFX_STAR_DOMAIN ? ElaraVfxEngine.STAR_GOLD : ElaraVfxEngine.CYAN_GLOW;
            ClientCombatFeel.triggerEdgeFlash(flashCol, 0.12f, 0.22f, impactX, impactY, impactZ);
        }

        // 5. Optional Low-Drag-MC Photon2 runtime bridge (fires assets/elara/fx/<key>.fx if Photon is installed!)
        if (!photonKey.isEmpty() && PhotonVfxBridge.isAvailable()) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && mc.world != null) {
                Entity ent = mc.world.getEntityById(id);
                if (ent != null) {
                    PhotonVfxBridge.tryTriggerEntityFx(ent, photonKey);
                }
            }
        }
    }
}
