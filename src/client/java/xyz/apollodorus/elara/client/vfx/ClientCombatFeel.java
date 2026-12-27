package xyz.apollodorus.elara.client.vfx;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;
import xyz.apollodorus.elara.client.anim.ElaraCurves;

/**
 * EntityStudio {@code ShakeFunctions} / {@code ViewOverlays} × Wuthering Waves Combat Impact Feel Controller:
 * <ul>
 *   <li><b>Distance-Attenuated Trauma Camera Shake</b>: smooth multi-frequency quadratic trauma shake on
 *       Resonance Liberations, Dimension Rifts, Meteor Slams, and Plunge Breakers (max 22-block radius, zero motion sickness!).</li>
 *   <li><b>Action FOV Punch</b>: crisp transient FOV kick on Liberation release and Perfect Dodge Time-Stop!</li>
 *   <li><b>Radial Edge Flash</b>: brief feathered cyan-gold screen rim pulse during Perfect Dodge Time-Dilation
 *       and Ultimate bursts (ZERO cinema black bars during normal combat!).</li>
 * </ul>
 */
public final class ClientCombatFeel {
    private ClientCombatFeel() {}

    public record ShakeOffset(float yawDeg, float pitchDeg, float rollDeg) {
        public static final ShakeOffset ZERO = new ShakeOffset(0f, 0f, 0f);
    }

    private static float trauma = 0.0f;
    private static long lastShakeNs = 0L;

    // Transient action FOV punch
    private static float fovPunchPeak = 0.0f;
    private static long fovPunchStartNs = 0L;
    private static float fovPunchDurSec = 0.25f;

    // Brief radial edge flash (Perfect Dodge Time-Stop / Ultimate flare)
    private static int flashRgb = 0x8CE6FF;
    private static float flashPeakAlpha = 0.0f;
    private static long flashStartNs = 0L;
    private static float flashDurSec = 0.24f;

    /** Adds distance-attenuated trauma shake (0..1) if the player is within 24 blocks of the impact. */
    public static void addImpactShake(float rawAmount, double worldX, double worldY, double worldZ) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null) return;
        double dx = mc.player.getX() - worldX;
        double dy = mc.player.getY() - worldY;
        double dz = mc.player.getZ() - worldZ;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist > 24.0) return;
        float atten = (float) MathHelper.clamp(1.0 - dist / 24.0, 0.0, 1.0);
        float scaled = rawAmount * (0.35f + 0.65f * atten * atten);
        trauma = MathHelper.clamp(trauma + scaled, 0.0f, 1.0f);
    }

    /** Triggers a crisp action FOV punch (positive widens dramatically on blast, negative zooms briefly on dodge). */
    public static void triggerFovPunch(float peakDeltaDeg, float durationSec, double worldX, double worldY, double worldZ) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null) return;
        double d2 = mc.player.squaredDistanceTo(worldX, worldY, worldZ);
        if (d2 > 22.0 * 22.0) return;
        float atten = (float) MathHelper.clamp(1.0 - Math.sqrt(d2) / 22.0, 0.0, 1.0);
        fovPunchPeak = peakDeltaDeg * (0.4f + 0.6f * atten);
        fovPunchStartNs = System.nanoTime();
        fovPunchDurSec = Math.max(0.14f, durationSec);
    }

    /** Triggers a brief feathered radial rim flash on Perfect Dodge Time-Dilation or Resonance Liberation! */
    public static void triggerEdgeFlash(int rgb, float alpha, float durationSec, double worldX, double worldY, double worldZ) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.player == null) return;
        double d2 = mc.player.squaredDistanceTo(worldX, worldY, worldZ);
        if (d2 > 20.0 * 20.0) return;
        float atten = (float) MathHelper.clamp(1.0 - Math.sqrt(d2) / 20.0, 0.0, 1.0);
        flashRgb = rgb & 0xFFFFFF;
        flashPeakAlpha = MathHelper.clamp(alpha * (0.35f + 0.65f * atten), 0.0f, 0.14f);
        flashStartNs = System.nanoTime();
        flashDurSec = Math.max(0.14f, durationSec);
    }

    /** Evaluates current smooth trauma shake angular offset in degrees for {@code CameraMixin}. */
    public static ShakeOffset sampleCameraShake() {
        long now = System.nanoTime();
        float dt = lastShakeNs == 0L ? 0.016f : MathHelper.clamp((float) ((now - lastShakeNs) / 1_000_000_000.0), 0.001f, 0.06f);
        lastShakeNs = now;

        if (trauma <= 0.002f) {
            trauma = 0.0f;
            return ShakeOffset.ZERO;
        }
        trauma = Math.max(0.0f, trauma - dt * 2.25f);
        float s = trauma * trauma; // Quadratic trauma curve for punchy yet clean falloff!
        double t = now / 1_000_000_000.0;
        float yaw   = (float) (Math.sin(t * 47.0) * 0.65 + Math.cos(t * 73.0) * 0.35) * s * 1.45f;
        float pitch = (float) (Math.cos(t * 53.0) * 0.65 + Math.sin(t * 81.0) * 0.35) * s * 1.25f;
        float roll  = (float) (Math.sin(t * 39.0) * 0.70 + Math.cos(t * 67.0) * 0.30) * s * 1.85f;
        return new ShakeOffset(yaw, pitch, roll);
    }

    /** Evaluates current transient combat FOV delta for {@code GameRendererMixin}. */
    public static float sampleFovPunch() {
        if (fovPunchStartNs == 0L || Math.abs(fovPunchPeak) < 0.02f) return 0.0f;
        float elapsed = (float) ((System.nanoTime() - fovPunchStartNs) / 1_000_000_000.0);
        if (elapsed >= fovPunchDurSec) {
            fovPunchPeak = 0.0f;
            fovPunchStartNs = 0L;
            return 0.0f;
        }
        float u = elapsed / fovPunchDurSec;
        // Fast attack (0..0.22) -> smooth elastic recovery (0.22..1.0)
        float env = u < 0.22f
            ? ElaraCurves.eval(ElaraCurves.BlendOption.EXP_OUT, u / 0.22f)
            : (1.0f - ElaraCurves.eval(ElaraCurves.BlendOption.CUBIC_IN_OUT, (u - 0.22f) / 0.78f));
        return fovPunchPeak * env;
    }

    /** Renders a sleek, non-intrusive feathered screen rim glow during Perfect Dodge / Liberation bursts. */
    public static void renderCombatOverlay(DrawContext ctx) {
        if (flashStartNs == 0L || flashPeakAlpha <= 0.005f) return;
        float elapsed = (float) ((System.nanoTime() - flashStartNs) / 1_000_000_000.0);
        if (elapsed >= flashDurSec) {
            flashPeakAlpha = 0.0f;
            flashStartNs = 0L;
            return;
        }
        float u = elapsed / flashDurSec;
        float fade = u < 0.16f
            ? (u / 0.16f)
            : (1.0f - ElaraCurves.eval(ElaraCurves.BlendOption.EXP_OUT, (u - 0.16f) / 0.84f));
        float aF = flashPeakAlpha * fade;
        if (aF <= 0.004f) return;

        int sw = ctx.getScaledWindowWidth();
        int sh = ctx.getScaledWindowHeight();
        int steps = 5;
        int rimThick = Math.max(12, Math.min(sw, sh) / 14);
        for (int i = 0; i < steps; i++) {
            float frac = 1.0f - (i / (float) steps);
            int a = MathHelper.clamp(Math.round(aF * frac * frac * 255.0f), 0, 100);
            if (a <= 1) continue;
            int col = (a << 24) | flashRgb;
            int d0 = (i * rimThick) / steps;
            int d1 = ((i + 1) * rimThick) / steps;
            ctx.fill(0, d0, sw, d1, col);
            ctx.fill(0, sh - d1, sw, sh - d0, col);
            ctx.fill(d0, d1, d1, sh - d1, col);
            ctx.fill(sw - d1, d1, sw - d0, sh - d1, col);
        }
    }

    public static void clear() {
        trauma = 0.0f;
        fovPunchPeak = 0.0f;
        fovPunchStartNs = 0L;
        flashPeakAlpha = 0.0f;
        flashStartNs = 0L;
    }
}
