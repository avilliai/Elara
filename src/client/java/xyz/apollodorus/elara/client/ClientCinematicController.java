package xyz.apollodorus.elara.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.net.CinematicPayload;
import xyz.apollodorus.elara.net.InteractPromptPayload;

/**
 * Cyberpunk 2077-Style First-Person Cinematic Director &amp; Galgame Prompt Renderer:
 * <ul>
 *   <li><b>Tier A (Focus Shots)</b>: 60/144fps nanosecond sub-tick interpolated first-person framing tracking Elara's face,
 *       outstretched hand, bedside sleeping silhouette, or lethal-rescue catch — layered with organic handheld breathing sway,
 *       subtle roll tilt, FOV intimacy zoom, and seamless scene-to-scene handoffs!</li>
 *   <li><b>Tier B (Free-Look Ambient Cinema Framing)</b>: sleek 2.35:1 cinema letterbox bars + feathered vignette + thematic
 *       rim glow with ZERO camera hijack during hand-in-hand walks to chests/beds, Form 2 Awakening, sunset gazing,
 *       thunderstorm lean-in, and reunion waves!</li>
 *   <li><b>Safety First</b>: cleanly yields if player leaves world or gets hurt (exempting Underwater Kiss, Death Revive,
 *       and non-intrusive free-look framing).</li>
 * </ul>
 */
public final class ClientCinematicController {
    private ClientCinematicController() {}

    public record CameraAdjustment(boolean active, float yaw, float pitch, float rollDeg, float yOffset) {
        public static final CameraAdjustment NONE = new CameraAdjustment(false, 0f, 0f, 0f, 0f);
    }

    // Active camera scene state (nanosecond monotonic clock for silky high-Hz motion)
    private static int entityId = -1;
    private static int sceneId = CinematicPayload.SCENE_CLEAR;
    private static long startNs = 0L;
    private static double durationSec = 0.0;
    private static float targetYOffset = 1.46f;
    private static float targetFovDelta = 0.0f;
    private static float targetRollDeg = 0.0f;
    private static boolean showBars = false;

    // Interactive HUD prompt pill state (e.g. "[右键拉住她的手 · 去看宝箱]")
    private static String promptText = "";
    private static long promptExpireNs = 0L;

    // Seamless scene-to-scene continuity (e.g., Goodnight Kiss -> Bed Cuddle, Hand Walk -> Arrival Glance!)
    private static boolean hasPrevPose = false;
    private static float prevYaw = 0f, prevPitch = 0f, prevRoll = 0f, prevFov = 0f;
    private static float transitionFromYaw = 0f, transitionFromPitch = 0f, transitionFromRoll = 0f, transitionFromFov = 0f;
    private static boolean seamlessHandoff = false;
    private static float currentBarHeightRatio = 0.0f;
    private static long lastOverlayNs = 0L;

    public static void handleCinematic(CinematicPayload p) {
        if (p == null || p.sceneId() == CinematicPayload.SCENE_CLEAR || p.durationTicks() <= 0) {
            clearScene();
            return;
        }
        boolean prevWasCamera = sceneId != CinematicPayload.SCENE_CLEAR && !CinematicPayload.isFreeLookScene(sceneId);
        boolean nextIsCamera = !CinematicPayload.isFreeLookScene(p.sceneId());
        seamlessHandoff = (prevWasCamera && nextIsCamera && hasPrevPose);
        if (seamlessHandoff) {
            transitionFromYaw = prevYaw;
            transitionFromPitch = prevPitch;
            transitionFromRoll = prevRoll;
            transitionFromFov = prevFov;
        }
        entityId = p.entityId();
        sceneId = p.sceneId();
        startNs = System.nanoTime();
        durationSec = Math.max(0.45, p.durationTicks() / 20.0);
        targetYOffset = p.targetYOffset();
        targetFovDelta = p.fovDelta();
        targetRollDeg = p.rollDeg();
        showBars = p.cinemaBars();
    }

    public static void handlePrompt(InteractPromptPayload p) {
        if (p == null || p.promptText() == null || p.promptText().isBlank() || p.ttlTicks() <= 0) {
            promptText = "";
            promptExpireNs = 0L;
            return;
        }
        promptText = p.promptText();
        promptExpireNs = System.nanoTime() + (long) (p.ttlTicks() * 50_000_000L);
    }

    public static void clearScene() {
        entityId = -1;
        sceneId = CinematicPayload.SCENE_CLEAR;
        durationSec = 0.0;
        showBars = false;
        hasPrevPose = false;
        seamlessHandoff = false;
    }

    private static double elapsedSec() {
        return Math.max(0.0, (System.nanoTime() - startNs) / 1_000_000_000.0);
    }

    /** Smooth blend weight [0..1]: eases in gracefully, holds focus, then eases smoothly back to full player control! */
    private static float currentWeight() {
        if (sceneId == CinematicPayload.SCENE_CLEAR || durationSec <= 0.0) return 0.0f;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || mc.world == null) { clearScene(); return 0.0f; }

        boolean freeLook = CinematicPayload.isFreeLookScene(sceneId);
        // Never trap player camera on surprise damage — except Underwater Kiss (drowning ticks), Death Revive (triggered ON hit!), and Free-Look bars!
        if (!freeLook && mc.player.hurtTime > 0
                && sceneId != CinematicPayload.SCENE_UNDERWATER_KISS
                && sceneId != CinematicPayload.SCENE_DEATH_REVIVE) {
            clearScene();
            return 0.0f;
        }
        if (sceneId == CinematicPayload.SCENE_BED_CUDDLE && !mc.player.isSleeping()) {
            clearScene();
            return 0.0f;
        }

        double el = elapsedSec();
        if (el >= durationSec) {
            if (sceneId == CinematicPayload.SCENE_BED_CUDDLE && mc.player.isSleeping()) {
                return 0.88f;
            }
            clearScene();
            return 0.0f;
        }

        double easeIn = (sceneId == CinematicPayload.SCENE_DEATH_REVIVE)
            ? 0.22
            : Math.min(0.42, durationSec * 0.26);
        double easeOut = Math.min(0.55, durationSec * 0.30);
        if (el < easeIn) {
            return easeOutCubic((float) (el / easeIn));
        }
        if (sceneId != CinematicPayload.SCENE_BED_CUDDLE && el > durationSec - easeOut) {
            return easeOutCubic((float) Math.max(0.0, (durationSec - el) / easeOut));
        }
        return 1.0f;
    }

    /** Computes silky 60/144fps interpolated camera yaw/pitch/roll for {@link CameraMixin}. */
    public static CameraAdjustment computeCamera(Camera camera, float tickDelta) {
        float w = currentWeight();
        if (w <= 0.001f || camera == null) return CameraAdjustment.NONE;
        if (CinematicPayload.isFreeLookScene(sceneId)) return CameraAdjustment.NONE;

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.world == null || mc.player == null) return CameraAdjustment.NONE;
        if (camera.isThirdPerson()) return CameraAdjustment.NONE;

        Entity target = mc.world.getEntityById(entityId);
        if (target == null || !target.isAlive()) {
            clearScene();
            return CameraAdjustment.NONE;
        }

        Vec3d camPos = camera.getCameraPos();
        // Smooth seated eye-height lock (~1.15m above feet) during Lap Cuddle / Tickle!
        // Computes exact delta against current camera height so releasing or holding Shift causes ZERO vertical snap!
        boolean isLapScene = (sceneId == CinematicPayload.SCENE_LAP_CUDDLE || sceneId == CinematicPayload.SCENE_LAP_TICKLE);
        float yOffset = 0.0f;
        if (isLapScene) {
            double currentEyeAboveFeet = camPos.y - mc.player.getLerpedPos(tickDelta).y;
            double desiredDelta = MathHelper.clamp(1.15 - currentEyeAboveFeet, -0.58, 0.15);
            yOffset = (float) (desiredDelta * w);
        }
        Vec3d effectiveCamPos = camPos.add(0.0, yOffset, 0.0);
        Vec3d targetPos = target.getLerpedPos(tickDelta).add(0.0, targetYOffset, 0.0);
        Vec3d diff = targetPos.subtract(effectiveCamPos);
        if (diff.lengthSquared() < 1e-4) return CameraAdjustment.NONE;

        double horiz = Math.sqrt(diff.x * diff.x + diff.z * diff.z);
        float desiredYaw = (float) (Math.toDegrees(Math.atan2(diff.z, diff.x)) - 90.0);
        float desiredPitch = (float) -Math.toDegrees(Math.atan2(diff.y, Math.max(1e-4, horiz)));

        // Organic Cyberpunk 2077 handheld breathing micro-sway (+ playful giggling bounce during Lap Tickle!)
        double el = elapsedSec();
        float swayScale = (sceneId == CinematicPayload.SCENE_DEATH_REVIVE) ? 1.35f : 1.0f;
        float swayYaw = (float) (Math.cos(el * 1.45) * 0.42 * swayScale);
        float swayPitch = (float) (Math.sin(el * 2.05) * 0.50 * swayScale);
        float swayRoll = (float) (Math.sin(el * 1.55) * 0.60 * swayScale);
        if (sceneId == CinematicPayload.SCENE_LAP_TICKLE) {
            swayYaw += (float) (Math.sin(el * 11.5) * 1.15);
            swayPitch += (float) (Math.cos(el * 13.0) * 0.95);
            swayRoll += (float) (Math.sin(el * 9.5) * 2.10);
        }

        float blendStrength = switch (sceneId) {
            case CinematicPayload.SCENE_HAND_OFFER_GLANCE -> 0.78f * w;
            case CinematicPayload.SCENE_HAND_ARRIVE,
                 CinematicPayload.SCENE_GAZE_INTIMATE,
                 CinematicPayload.SCENE_FEED_CARE -> 0.86f * w;
            case CinematicPayload.SCENE_MORNING_WAKE,
                 CinematicPayload.SCENE_GAZE_HEADPAT,
                 CinematicPayload.SCENE_TEASE_REACTION -> 0.90f * w;
            case CinematicPayload.SCENE_BED_CUDDLE,
                 CinematicPayload.SCENE_LAP_CUDDLE,
                 CinematicPayload.SCENE_LAP_TICKLE -> 0.93f * w;
            case CinematicPayload.SCENE_DEATH_REVIVE,
                 CinematicPayload.SCENE_GAZE_HUG -> 0.95f * w;
            case CinematicPayload.SCENE_UNDERWATER_KISS,
                 CinematicPayload.SCENE_GAZE_PULL_KISS -> 0.98f * w;
            default -> 0.97f * w;
        };

        float baseYaw = camera.getYaw();
        float basePitch = camera.getPitch();
        float outYaw, outPitch, outRoll;
        if (seamlessHandoff && el < 0.70) {
            float u = easeOutCubic((float) (el / 0.70));
            float fullYaw = baseYaw + MathHelper.wrapDegrees(desiredYaw - baseYaw) * 0.94f + swayYaw;
            float fullPitch = MathHelper.clamp(basePitch + (desiredPitch - basePitch) * 0.94f + swayPitch, -84f, 84f);
            outYaw = transitionFromYaw + MathHelper.wrapDegrees(fullYaw - transitionFromYaw) * u;
            outPitch = MathHelper.clamp(MathHelper.lerp(u, transitionFromPitch, fullPitch), -84f, 84f);
            outRoll = MathHelper.lerp(u, transitionFromRoll, targetRollDeg + swayRoll);
        } else {
            seamlessHandoff = false;
            float deltaYaw = MathHelper.wrapDegrees(desiredYaw - baseYaw);
            outYaw = baseYaw + deltaYaw * blendStrength + swayYaw * w;
            outPitch = MathHelper.clamp(basePitch + (desiredPitch - basePitch) * blendStrength + swayPitch * w, -84f, 84f);
            outRoll = (targetRollDeg + swayRoll) * w;
        }

        prevYaw = outYaw;
        prevPitch = outPitch;
        prevRoll = outRoll;
        prevFov = targetFovDelta * w;
        hasPrevPose = true;
        return new CameraAdjustment(true, outYaw, outPitch, outRoll, yOffset);
    }

    /**
     * Hands-Free Hand-Holding Autopilot (runs every client tick while walking hand-in-hand with Elara!):
     * Lets the player take BOTH hands completely off the keyboard while Elara leads smoothly up hills,
     * across 1-block gaps, through doors, and over water — with 100% free mouse look and zero rubberbanding!
     */
    public static void tickHandHoldAutopilot(MinecraftClient mc) {
        if (sceneId != CinematicPayload.SCENE_HAND_HOLD_WALK || currentWeight() <= 0.01f) return;
        if (mc == null || mc.player == null || mc.world == null || mc.currentScreen != null) return;
        if (mc.player.isSneaking() || mc.player.hasVehicle() || mc.player.isSleeping()) return;
        // Respect player explicitly walking backward to pause/pull back
        if (mc.options.backKey.isPressed()) return;

        Entity elara = mc.world.getEntityById(entityId);
        if (elara == null || !elara.isAlive()) return;

        Vec3d pPos = mc.player.getEntityPos();
        Vec3d ePos = elara.getEntityPos();
        double dx = ePos.x - pPos.x;
        double dz = ePos.z - pPos.z;
        double horiz = Math.hypot(dx, dz);
        if (horiz > 10.0) return;

        if (horiz > 1.12) {
            double dirX = dx / horiz;
            double dirZ = dz / horiz;
            // Smooth cozy hand-holding walking velocity (scales gently with separation so she never leaves you behind!)
            double targetSpeed = MathHelper.clamp(0.11 + (horiz - 1.12) * 0.085, 0.11, 0.255);
            Vec3d cur = mc.player.getVelocity();
            double vx = MathHelper.lerp(0.45, cur.x, dirX * targetSpeed);
            double vz = MathHelper.lerp(0.45, cur.z, dirZ * targetSpeed);
            double vy = cur.y;

            // Smooth water buoyancy if crossing a shallow stream/puddle together
            if (mc.player.isTouchingWater()) {
                vy = Math.max(vy, 0.11);
            }

            mc.player.setVelocity(vx, vy, vz);

            // Auto-Jump seamlessly over obstacles, steep steps, or 1-block gaps!
            // (Paired with server temporary STEP_HEIGHT = 1.15 so normal 1-block terrain glides up butter-smooth!)
            if (mc.player.isOnGround()) {
                BlockPos aheadFoot = BlockPos.ofFloored(pPos.x + dirX * 0.78, pPos.y + 0.15, pPos.z + dirZ * 0.78);
                BlockPos aheadBelow = aheadFoot.down();
                BlockPos aheadHead = aheadFoot.up();
                boolean solidStepAhead = !mc.world.getBlockState(aheadFoot).getCollisionShape(mc.world, aheadFoot).isEmpty()
                    && mc.world.getBlockState(aheadHead).getCollisionShape(mc.world, aheadHead).isEmpty();
                boolean smallGapAhead = mc.world.getBlockState(aheadBelow).getCollisionShape(mc.world, aheadBelow).isEmpty()
                    && mc.world.getFluidState(aheadBelow).isEmpty()
                    && (ePos.y >= pPos.y - 0.5);
                if (mc.player.horizontalCollision || smallGapAhead || (solidStepAhead && ePos.y > pPos.y + 0.65)) {
                    mc.player.jump();
                }
            }
        }
    }

    /** Subtle smooth FOV shift (degrees) applied in {@link GameRendererMixin}. */
    public static float fovDelta() {
        float w = currentWeight();
        if (w <= 0.001f) return 0.0f;
        double el = elapsedSec();
        if (seamlessHandoff && el < 0.70) {
            return MathHelper.lerp(easeOutCubic((float) (el / 0.70)), transitionFromFov, targetFovDelta);
        }
        return targetFovDelta * w;
    }

    /** Renders sleek 2077-style cinema letterbox bars with feathered edges, thematic rim glow, revive flash &amp; Galgame prompts! */
    public static void renderHudOverlay(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null || mc.options.hudHidden) return;
        int sw = ctx.getScaledWindowWidth();
        int sh = ctx.getScaledWindowHeight();

        long nowNs = System.nanoTime();
        double dt = lastOverlayNs == 0L ? 0.016 : Math.min(0.08, Math.max(0.001, (nowNs - lastOverlayNs) / 1_000_000_000.0));
        lastOverlayNs = nowNs;

        float w = currentWeight();
        float desiredBarRatio = (w > 0.005f && showBars) ? (barScaleForScene(sceneId) * w) : 0.0f;
        // Silky continuous cinema bar easing even across seamless scene transitions or sudden clear!
        float rate = (desiredBarRatio > currentBarHeightRatio) ? 9.0f : 6.5f;
        currentBarHeightRatio += (desiredBarRatio - currentBarHeightRatio) * (float) Math.min(1.0, dt * rate);
        if (currentBarHeightRatio < 0.003f && desiredBarRatio == 0.0f) currentBarHeightRatio = 0.0f;

        if (currentBarHeightRatio > 0.004f) {
            int maxBar = Math.max(22, Math.round(sh * 0.105f));
            int barH = Math.round(maxBar * currentBarHeightRatio);
            int solidAlpha = MathHelper.clamp(Math.round(225 * Math.min(1.0f, currentBarHeightRatio * 1.15f)), 0, 232);
            int barColor = (solidAlpha << 24) | 0x06080F;

            // Main 2.35:1 cinema top & bottom letterbox bars
            ctx.fill(0, 0, sw, barH, barColor);
            ctx.fill(0, sh - barH, sw, sh, barColor);

            // Soft 5-step feathered inner gradient for a refined film-grade transition
            int featherSteps = 5;
            for (int i = 0; i < featherSteps; i++) {
                float frac = 1.0f - (i + 1) / (float) (featherSteps + 1);
                int fa = MathHelper.clamp(Math.round(solidAlpha * frac * 0.42f), 0, 110);
                int fc = (fa << 24) | 0x06080F;
                ctx.fill(0, barH + i * 2, sw, barH + (i + 1) * 2, fc);
                ctx.fill(0, sh - barH - (i + 1) * 2, sw, sh - barH - i * 2, fc);
            }

            // Crisp 1px thematic rim accent hairline kissing the inner cinema frame
            int accentRgb = accentColorForScene(sceneId);
            int rimAlpha = MathHelper.clamp(Math.round(96 * Math.min(1.0f, currentBarHeightRatio)), 0, 128);
            int rimColor = (rimAlpha << 24) | accentRgb;
            ctx.fill(0, barH, sw, barH + 1, rimColor);
            ctx.fill(0, sh - barH - 1, sw, sh - barH, rimColor);
        }

        // Subtle thematic glow / rescue pulse during active scenes
        if (w > 0.01f) {
            int accentRgb = accentColorForScene(sceneId);
            double el = elapsedSec();
            if (sceneId == CinematicPayload.SCENE_DEATH_REVIVE && el < 0.55) {
                // Warm golden-white lifeline flash fading gracefully as Elara catches you!
                float flash = easeOutCubic(1.0f - (float) (el / 0.55));
                int fa = MathHelper.clamp(Math.round(105 * flash), 0, 120);
                ctx.fill(0, 0, sw, sh, (fa << 24) | 0xFFF2C6);
            } else if (sceneId == CinematicPayload.SCENE_FORM2_AWAKEN && el < 0.40) {
                // Crisp sapphire-gold awakening pulse
                float flash = easeOutCubic(1.0f - (float) (el / 0.40));
                int fa = MathHelper.clamp(Math.round(52 * flash), 0, 64);
                ctx.fill(0, 0, sw, sh, (fa << 24) | 0x8CE2FF);
            }
            // Delicate atmospheric edge tint
            int tintAlpha = MathHelper.clamp(Math.round(24 * w), 0, 36);
            int edgeColor = (tintAlpha << 24) | accentRgb;
            ctx.fill(0, 0, sw, 2, edgeColor);
            ctx.fill(0, sh - 2, sw, sh, edgeColor);
        }

        // Delicate Galgame / 2077-style interactive hand-hold prompt pill above hotbar
        if (!promptText.isEmpty() && nowNs < promptExpireNs && mc.currentScreen == null) {
            double secLeft = (promptExpireNs - nowNs) / 1_000_000_000.0;
            float fade = (float) Math.min(1.0, secLeft / 0.45);
            float pulse = 0.85f + 0.15f * (float) Math.sin(nowNs / 220_000_000.0);

            String label = "✦ " + promptText + " ✦";
            int textW = mc.textRenderer.getWidth(label);
            int padX = 12;
            int boxW = textW + padX * 2;
            int boxH = 18;
            int x1 = (sw - boxW) / 2;
            int y1 = sh - 66;

            int bgA = MathHelper.clamp(Math.round(188 * fade), 0, 210);
            int bdA = MathHelper.clamp(Math.round(230 * fade * pulse), 0, 255);
            int txA = MathHelper.clamp(Math.round(255 * fade), 0, 255);

            ctx.fill(x1, y1, x1 + boxW, y1 + boxH, (bgA << 24) | 0x131726);
            int border = (bdA << 24) | 0xFFE082;
            ctx.fill(x1, y1, x1 + boxW, y1 + 1, border);
            ctx.fill(x1, y1 + boxH - 1, x1 + boxW, y1 + boxH, border);
            ctx.fill(x1, y1, x1 + 1, y1 + boxH, border);
            ctx.fill(x1 + boxW - 1, y1, x1 + boxW, y1 + boxH, border);

            ctx.drawCenteredTextWithShadow(mc.textRenderer, Text.literal(label), sw / 2, y1 + 5, (txA << 24) | 0xFFF7DC);
        } else if (!promptText.isEmpty() && nowNs >= promptExpireNs) {
            promptText = "";
        }
    }

    private static float barScaleForScene(int id) {
        return switch (id) {
            case CinematicPayload.SCENE_UNDERWATER_KISS,
                 CinematicPayload.SCENE_GOODNIGHT_KISS,
                 CinematicPayload.SCENE_DEATH_REVIVE,
                 CinematicPayload.SCENE_GAZE_PULL_KISS -> 1.00f;
            case CinematicPayload.SCENE_GAZE_HUG,
                 CinematicPayload.SCENE_LAP_CUDDLE,
                 CinematicPayload.SCENE_LAP_TICKLE -> 0.94f;
            case CinematicPayload.SCENE_BED_CUDDLE,
                 CinematicPayload.SCENE_FORM2_AWAKEN,
                 CinematicPayload.SCENE_HAND_ARRIVE,
                 CinematicPayload.SCENE_GAZE_HEADPAT,
                 CinematicPayload.SCENE_TEASE_REACTION -> 0.86f;
            case CinematicPayload.SCENE_MORNING_WAKE,
                 CinematicPayload.SCENE_HAND_OFFER_GLANCE,
                 CinematicPayload.SCENE_HAND_HOLD_WALK,
                 CinematicPayload.SCENE_GAZE_INTIMATE,
                 CinematicPayload.SCENE_FEED_CARE -> 0.76f;
            case CinematicPayload.SCENE_SUNSET_MOMENT,
                 CinematicPayload.SCENE_THUNDER_CLING,
                 CinematicPayload.SCENE_REUNION_WAVE,
                 CinematicPayload.SCENE_RAIN_SHELTER,
                 CinematicPayload.SCENE_STARGAZE -> 0.64f;
            default -> 0.80f;
        };
    }

    private static int accentColorForScene(int id) {
        return switch (id) {
            case CinematicPayload.SCENE_UNDERWATER_KISS -> 0x66E0FF;
            case CinematicPayload.SCENE_DEATH_REVIVE -> 0xFFE082;
            case CinematicPayload.SCENE_FORM2_AWAKEN -> 0x7BC6FF;
            case CinematicPayload.SCENE_THUNDER_CLING,
                 CinematicPayload.SCENE_RAIN_SHELTER -> 0x8BA8FF;
            case CinematicPayload.SCENE_STARGAZE -> 0x9E96FF;
            case CinematicPayload.SCENE_SUNSET_MOMENT -> 0xFFAE70;
            case CinematicPayload.SCENE_GAZE_PULL_KISS,
                 CinematicPayload.SCENE_GAZE_HUG,
                 CinematicPayload.SCENE_LAP_CUDDLE,
                 CinematicPayload.SCENE_LAP_TICKLE -> 0xFFA3B8;
            case CinematicPayload.SCENE_GAZE_HEADPAT,
                 CinematicPayload.SCENE_GAZE_INTIMATE,
                 CinematicPayload.SCENE_TEASE_REACTION,
                 CinematicPayload.SCENE_FEED_CARE -> 0xFFD2A6;
            case CinematicPayload.SCENE_HAND_OFFER_GLANCE,
                 CinematicPayload.SCENE_HAND_HOLD_WALK,
                 CinematicPayload.SCENE_HAND_ARRIVE,
                 CinematicPayload.SCENE_MORNING_WAKE,
                 CinematicPayload.SCENE_REUNION_WAVE -> 0xFFE49A;
            default -> 0xFFB896;
        };
    }

    private static float easeOutCubic(float x) {
        float t = MathHelper.clamp(x, 0.0f, 1.0f);
        float inv = 1.0f - t;
        return 1.0f - inv * inv * inv;
    }
}
