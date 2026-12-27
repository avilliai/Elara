package xyz.apollodorus.elara.client.anim;

import net.minecraft.util.math.MathHelper;

/**
 * EntityStudio-inspired {@code AlphaBlend} easing curves &amp; cubic Hermite {@code RichCurve} evaluator.
 * Provides crisp anime action-combat timing (anticipation -> explosive snap -> overshoot settle)
 * for both skeletal animation cross-fading and 3D VFX ribbon/shockwave envelopes.
 */
public final class ElaraCurves {
    private ElaraCurves() {}

    public enum BlendOption {
        LINEAR,
        CUBIC_IN_OUT,
        EXP_OUT,
        EXP_IN_OUT,
        SINUSOIDAL,
        BACK_OUT,
        WHIP_SNAP
    }

    /** Evaluates an {@code AlphaBlendOption}-style curve for normalized {@code t} in {@code [0, 1]}. */
    public static float eval(BlendOption opt, float t) {
        float x = MathHelper.clamp(t, 0.0f, 1.0f);
        return switch (opt) {
            case LINEAR -> x;
            case CUBIC_IN_OUT -> x < 0.5f
                ? 4.0f * x * x * x
                : 1.0f - (float) Math.pow(-2.0f * x + 2.0f, 3.0) * 0.5f;
            case EXP_OUT -> x >= 1.0f ? 1.0f : 1.0f - (float) Math.pow(2.0, -10.0 * x);
            case EXP_IN_OUT -> {
                if (x <= 0.0f) yield 0.0f;
                if (x >= 1.0f) yield 1.0f;
                yield x < 0.5f
                    ? (float) Math.pow(2.0, 20.0 * x - 10.0) * 0.5f
                    : (2.0f - (float) Math.pow(2.0, -20.0 * x + 10.0)) * 0.5f;
            }
            case SINUSOIDAL -> 0.5f - 0.5f * MathHelper.cos(x * (float) Math.PI);
            case BACK_OUT -> {
                float c1 = 1.70158f;
                float c3 = c1 + 1.0f;
                float u = x - 1.0f;
                yield 1.0f + c3 * u * u * u + c1 * u * u;
            }
            case WHIP_SNAP -> {
                // Action-combat whip curve: tight windup anticipation -> razor-fast release -> smooth crisp hold
                if (x < 0.18f) {
                    float a = x / 0.18f;
                    yield -0.08f * MathHelper.sin(a * (float) Math.PI);
                }
                float s = (x - 0.18f) / 0.82f;
                float inv = 1.0f - s;
                yield 1.0f - inv * inv * inv * inv;
            }
        };
    }

    /**
     * Evaluates a 1D cubic Hermite spline ({@code RichCurve} core) between two keys {@code (t0,v0,m0)} and {@code (t1,v1,m1)}.
     */
    public static float hermite(float t0, float v0, float leaveTangent,
                                float t1, float v1, float arriveTangent, float t) {
        float dt = Math.max(1e-5f, t1 - t0);
        float u = MathHelper.clamp((t - t0) / dt, 0.0f, 1.0f);
        float u2 = u * u;
        float u3 = u2 * u;
        float h00 = 2.0f * u3 - 3.0f * u2 + 1.0f;
        float h10 = u3 - 2.0f * u2 + u;
        float h01 = -2.0f * u3 + 3.0f * u2;
        float h11 = u3 - u2;
        return h00 * v0 + h10 * (leaveTangent * dt) + h01 * v1 + h11 * (arriveTangent * dt);
    }

    /**
     * Evaluates a multi-key piecewise Hermite {@code RichCurve} defined by parallel arrays {@code times}, {@code values}
     * with automatic Catmull-Rom tangents (zero allocations at runtime).
     */
    public static float evalRichCurve(float[] times, float[] values, float t) {
        int n = Math.min(times.length, values.length);
        if (n <= 0) return 0.0f;
        if (n == 1 || t <= times[0]) return values[0];
        if (t >= times[n - 1]) return values[n - 1];

        int idx = 0;
        while (idx + 1 < n - 1 && t > times[idx + 1]) {
            idx++;
        }
        float t0 = times[idx], v0 = values[idx];
        float t1 = times[idx + 1], v1 = values[idx + 1];
        float m0 = autoTangent(times, values, idx);
        float m1 = autoTangent(times, values, idx + 1);
        return hermite(t0, v0, m0, t1, v1, m1, t);
    }

    private static float autoTangent(float[] times, float[] values, int i) {
        int n = times.length;
        if (i <= 0) return (values[1] - values[0]) / Math.max(1e-5f, times[1] - times[0]);
        if (i >= n - 1) return (values[n - 1] - values[n - 2]) / Math.max(1e-5f, times[n - 1] - times[n - 2]);
        return (values[i + 1] - values[i - 1]) / Math.max(1e-5f, times[i + 1] - times[i - 1]);
    }

    /** Smoothly lerps shortest angle in radians. */
    public static float lerpAngleRad(float a, float b, float t) {
        float diff = b - a;
        while (diff > (float) Math.PI) diff -= (float) (Math.PI * 2.0);
        while (diff < -(float) Math.PI) diff += (float) (Math.PI * 2.0);
        return a + diff * MathHelper.clamp(t, 0.0f, 1.0f);
    }

    /** Smooth fade-in / fade-out envelope for VFX and animation layers. */
    public static float envelope(float t, float inFrac, float outFrac) {
        float x = MathHelper.clamp(t, 0.0f, 1.0f);
        float fadeIn = inFrac <= 1e-4f ? 1.0f : MathHelper.clamp(x / inFrac, 0.0f, 1.0f);
        float fadeOut = outFrac <= 1e-4f ? 1.0f : MathHelper.clamp((1.0f - x) / outFrac, 0.0f, 1.0f);
        return Math.min(eval(BlendOption.CUBIC_IN_OUT, fadeIn), eval(BlendOption.CUBIC_IN_OUT, fadeOut));
    }
}
