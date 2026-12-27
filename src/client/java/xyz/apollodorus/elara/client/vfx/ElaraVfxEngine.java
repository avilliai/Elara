package xyz.apollodorus.elara.client.vfx;

import net.minecraft.util.math.MathHelper;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import xyz.apollodorus.elara.client.anim.ElaraCurves;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Photon-inspired Native 3D Volumetric VFX Engine for Elara (100% version-agnostic pure JOML geometry).
 * <p>Tuned for high visual clarity with zero light pollution: single-pass emissive geometry (no double-drawn
 * overdraw glare), razor-sharp multi-layered crescent slash ribbons, focused beams, delicate hairline rings
 * reserved strictly for signature moments, 3D flapping starlight butterflies, dimensional rifts, and smooth
 * Photon-style {@code AraTrail} motion ribbons.</p>
 */
public final class ElaraVfxEngine {
    private ElaraVfxEngine() {}

    /** Version-agnostic quad sink implemented cleanly by each MC version's {@code ElaraEntityRenderer}. */
    @FunctionalInterface
    public interface TexturedQuadSink {
        void emitQuad(int texId,
                      float x0, float y0, float z0, float u0, float v0,
                      float x1, float y1, float z1, float u1, float v1,
                      float x2, float y2, float z2, float u2, float v2,
                      float x3, float y3, float z3, float u3, float v3,
                      int r, int g, int b, int a);
    }

    private static final float DEG = (float) (Math.PI / 180.0);
    private static final int MAX_ACTIVE_EFFECTS = 140;

    // Color constants matching Elara's Dawnstar & Astral Sovereign palette
    public static final int ICE_BLUE     = 0x7EC8FF;
    public static final int CLOUD_WHITE  = 0xF4FAFF;
    public static final int STAR_GOLD    = 0xFFE082;
    public static final int CYAN_GLOW    = 0x8CE6FF;
    public static final int SAPPHIRE     = 0x4E92FF;
    public static final int COSMIC_BLACK = 0x0C0E17;

    private static abstract class VfxComponent {
        final int ownerEntityId;
        final long startNs;
        final float delaySec;
        final float durationSec;

        VfxComponent(int ownerEntityId, long nowNs, float delaySec, float durationSec) {
            this.ownerEntityId = ownerEntityId;
            this.startNs = nowNs + (long) (Math.max(0.0f, delaySec) * 1_000_000_000.0f);
            this.delaySec = Math.max(0.0f, delaySec);
            this.durationSec = Math.max(0.05f, durationSec);
        }

        float progress(long nowNs) {
            if (nowNs < startNs) return -1.0f;
            return (float) ((nowNs - startNs) / 1_000_000_000.0) / durationSec;
        }

        abstract void render(float t, double ox, double oy, double oz, double camX, double camY, double camZ, TexturedQuadSink sink);
    }

    // ==================== 1. 3D CRESCENT SLASH RIBBON (弧形刀光光带) ====================

    private static final class SlashRibbonEffect extends VfxComponent {
        final double cx, cy, cz;
        final float yawRad, pitchRad, rollRad;
        final float innerRadius, outerRadius, radiusGrow;
        final float startAngleRad, sweepAngleRad;
        final int primaryRgb, coreRgb;
        final boolean cosmicDarkRim;

        SlashRibbonEffect(int ownerId, long nowNs, float delay, float dur,
                          double cx, double cy, double cz,
                          float yawDeg, float pitchDeg, float rollDeg,
                          float innerR, float outerR, float growR,
                          float startDeg, float sweepDeg,
                          int primaryRgb, int coreRgb, boolean cosmicDarkRim) {
            super(ownerId, nowNs, delay, dur);
            this.cx = cx; this.cy = cy; this.cz = cz;
            this.yawRad = yawDeg * DEG;
            this.pitchRad = pitchDeg * DEG;
            this.rollRad = rollDeg * DEG;
            this.innerRadius = innerR;
            this.outerRadius = outerR;
            this.radiusGrow = growR;
            this.startAngleRad = startDeg * DEG;
            this.sweepAngleRad = sweepDeg * DEG;
            this.primaryRgb = primaryRgb;
            this.coreRgb = coreRgb;
            this.cosmicDarkRim = cosmicDarkRim;
        }

        @Override
        void render(float t, double ox, double oy, double oz, double camX, double camY, double camZ, TexturedQuadSink sink) {
            float headFrac = ElaraCurves.eval(ElaraCurves.BlendOption.EXP_OUT, Math.min(1.0f, t * 1.65f));
            float tailFrac = t < 0.16f ? 0.0f : ElaraCurves.eval(ElaraCurves.BlendOption.CUBIC_IN_OUT, (t - 0.16f) / 0.84f);
            float span = headFrac - tailFrac;
            if (span <= 0.02f) return;

            float alphaEnv = 1.0f - ElaraCurves.eval(ElaraCurves.BlendOption.CUBIC_IN_OUT, Math.max(0.0f, (t - 0.24f) / 0.76f));
            float grow = ElaraCurves.eval(ElaraCurves.BlendOption.EXP_OUT, t) * radiusGrow;

            Quaternionf q = new Quaternionf().rotateY(-yawRad).rotateX(pitchRad).rotateZ(rollRad);
            float rx = (float) (cx - ox);
            float ry = (float) (cy - oy);
            float rz = (float) (cz - oz);

            // Pass A: Cosmic Obsidian outer fracture edge (crisp Form 2 contrast)
            if (cosmicDarkRim) {
                emitArcLayer(q, rx, ry, rz, innerRadius + grow * 0.75f, outerRadius + grow + 0.24f,
                    tailFrac, headFrac, COSMIC_BLACK, MathHelper.clamp(Math.round(alphaEnv * 185.0f), 0, 195), 16, sink);
            }
            // Pass B: Sleek colored crescent blade ribbon
            emitArcLayer(q, rx, ry, rz, innerRadius + grow * 0.50f, outerRadius + grow,
                tailFrac, headFrac, primaryRgb, MathHelper.clamp(Math.round(alphaEnv * 185.0f), 0, 195), 18, sink);
            // Pass C: Razor-thin incandescent leading blade highlight
            float coreIn = MathHelper.lerp(0.62f, innerRadius + grow * 0.50f, outerRadius + grow);
            float coreOut = MathHelper.lerp(0.97f, innerRadius + grow * 0.50f, outerRadius + grow);
            emitArcLayer(q, rx, ry, rz, coreIn, coreOut,
                Math.min(headFrac - 0.01f, tailFrac + span * 0.18f), headFrac,
                coreRgb, MathHelper.clamp(Math.round(alphaEnv * 215.0f), 0, 225), 14, sink);
        }

        private void emitArcLayer(Quaternionf q, float ox, float oy, float oz,
                                  float rIn, float rOut, float f0, float f1,
                                  int rgb, int maxAlpha, int segs, TexturedQuadSink sink) {
            if (maxAlpha <= 4) return;
            int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
            Vector3f pIn0 = new Vector3f(), pOut0 = new Vector3f(), pIn1 = new Vector3f(), pOut1 = new Vector3f();
            for (int i = 0; i < segs; i++) {
                float u0 = i / (float) segs;
                float u1 = (i + 1) / (float) segs;
                float a0 = startAngleRad + MathHelper.lerp(u0, f0, f1) * sweepAngleRad;
                float a1 = startAngleRad + MathHelper.lerp(u1, f0, f1) * sweepAngleRad;

                float taper0 = MathHelper.sin(MathHelper.clamp(u0, 0.0f, 1.0f) * (float) Math.PI * 0.92f + 0.08f);
                float taper1 = MathHelper.sin(MathHelper.clamp(u1, 0.0f, 1.0f) * (float) Math.PI * 0.92f + 0.08f);
                float ri0 = MathHelper.lerp(1.0f - taper0, rIn, rOut * 0.88f);
                float ri1 = MathHelper.lerp(1.0f - taper1, rIn, rOut * 0.88f);

                float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
                float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);
                float yWave0 = MathHelper.sin(u0 * (float) Math.PI) * 0.06f;
                float yWave1 = MathHelper.sin(u1 * (float) Math.PI) * 0.06f;

                pIn0.set(c0 * ri0, yWave0, s0 * ri0).rotate(q).add(ox, oy, oz);
                pOut0.set(c0 * rOut, yWave0, s0 * rOut).rotate(q).add(ox, oy, oz);
                pIn1.set(c1 * ri1, yWave1, s1 * ri1).rotate(q).add(ox, oy, oz);
                pOut1.set(c1 * rOut, yWave1, s1 * rOut).rotate(q).add(ox, oy, oz);

                float segAlpha = MathHelper.clamp(0.22f + 0.78f * u1, 0.0f, 1.0f);
                int a = MathHelper.clamp(Math.round(maxAlpha * segAlpha), 0, 230);
                emitQuad(sink, ElaraVfxTextures.TEX_SLASH_RIBBON,
                    pIn0, u0, 0.0f, pOut0, u0, 1.0f, pOut1, u1, 1.0f, pIn1, u1, 0.0f, r, g, b, a);
            }
        }
    }

    // ==================== 2. VOLUMETRIC ENERGY BEAM (聚焦激光束) ====================

    private static final class VolumetricBeamEffect extends VfxComponent {
        final double sx, sy, sz, ex, ey, ez;
        final float maxRadius;
        final int outerRgb, coreRgb;
        final boolean helicalCoil;

        VolumetricBeamEffect(int ownerId, long nowNs, float delay, float dur,
                             double sx, double sy, double sz, double ex, double ey, double ez,
                             float maxRadius, int outerRgb, int coreRgb, boolean helicalCoil) {
            super(ownerId, nowNs, delay, dur);
            this.sx = sx; this.sy = sy; this.sz = sz;
            this.ex = ex; this.ey = ey; this.ez = ez;
            this.maxRadius = maxRadius;
            this.outerRgb = outerRgb;
            this.coreRgb = coreRgb;
            this.helicalCoil = helicalCoil;
        }

        @Override
        void render(float t, double ox, double oy, double oz, double camX, double camY, double camZ, TexturedQuadSink sink) {
            float widthScale = t < 0.14f
                ? ElaraCurves.eval(ElaraCurves.BlendOption.BACK_OUT, t / 0.14f)
                : (1.0f - ElaraCurves.eval(ElaraCurves.BlendOption.CUBIC_IN_OUT, (t - 0.14f) / 0.86f));
            if (widthScale <= 0.01f) return;

            Vector3f a = new Vector3f((float) (sx - ox), (float) (sy - oy), (float) (sz - oz));
            Vector3f b = new Vector3f((float) (ex - ox), (float) (ey - oy), (float) (ez - oz));
            Vector3f dir = new Vector3f(b).sub(a);
            float len = dir.length();
            if (len < 0.05f) return;
            dir.div(len);

            Vector3f ref = Math.abs(dir.y) > 0.92f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
            Vector3f sideA = new Vector3f(dir).cross(ref).normalize();
            Vector3f sideB = new Vector3f(dir).cross(sideA).normalize();
            Vector3f midWorld = new Vector3f((float) ((sx + ex) * 0.5), (float) ((sy + ey) * 0.5), (float) ((sz + ez) * 0.5));
            Vector3f toCam = new Vector3f((float) camX - midWorld.x, (float) camY - midWorld.y, (float) camZ - midWorld.z);
            Vector3f sideCam = new Vector3f(toCam).cross(dir);
            if (sideCam.lengthSquared() > 1e-4f) sideCam.normalize(); else sideCam.set(sideA);

            float uvScroll = -t * 3.0f;
            float uEnd = uvScroll + Math.max(1.0f, len * 0.42f);
            float rOuter = maxRadius * widthScale;
            float rCore = rOuter * 0.42f;
            int aOuter = MathHelper.clamp(Math.round(150 * Math.min(1.0f, widthScale * 1.2f)), 0, 165);
            int aCore  = MathHelper.clamp(Math.round(210 * Math.min(1.0f, widthScale * 1.3f)), 0, 220);

            emitBeamPlane(a, b, sideA, rOuter, uvScroll, uEnd, outerRgb, aOuter, sink);
            emitBeamPlane(a, b, sideB, rOuter, uvScroll + 0.33f, uEnd + 0.33f, outerRgb, aOuter, sink);
            emitBeamPlane(a, b, sideCam, rCore, uvScroll * 1.4f, uEnd * 1.4f, coreRgb, aCore, sink);

            if (helicalCoil && rOuter > 0.12f) {
                int steps = MathHelper.clamp((int) (len * 2.2f), 10, 26);
                float coilR = rOuter * 1.22f;
                float ribbonHalfW = Math.max(0.035f, rOuter * 0.20f);
                int r = (coreRgb >> 16) & 0xFF, g = (coreRgb >> 8) & 0xFF, bl = coreRgb & 0xFF;
                int ca = MathHelper.clamp(Math.round(aOuter * 0.78f), 0, 145);
                Vector3f prev = null, prevSide = null;
                for (int i = 0; i <= steps; i++) {
                    float f = i / (float) steps;
                    float ang = f * len * 2.2f - t * 16.0f;
                    float ca0 = MathHelper.cos(ang), sa0 = MathHelper.sin(ang);
                    Vector3f radial = new Vector3f(sideA).mul(ca0).fma(sa0, sideB);
                    Vector3f pt = new Vector3f(a).lerp(b, f).fma(coilR, radial);
                    Vector3f wVec = new Vector3f(radial).mul(ribbonHalfW);
                    if (prev != null) {
                        Vector3f p0 = new Vector3f(prev).sub(prevSide);
                        Vector3f p1 = new Vector3f(prev).add(prevSide);
                        Vector3f p2 = new Vector3f(pt).add(wVec);
                        Vector3f p3 = new Vector3f(pt).sub(wVec);
                        emitQuad(sink, ElaraVfxTextures.TEX_SLASH_RIBBON,
                            p0, f - 1f / steps, 0.0f, p1, f - 1f / steps, 1.0f,
                            p2, f, 1.0f, p3, f, 0.0f, r, g, bl, ca);
                    }
                    prev = pt;
                    prevSide = wVec;
                }
            }
        }

        private static void emitBeamPlane(Vector3f a, Vector3f b, Vector3f side, float halfW,
                                          float u0, float u1, int rgb, int alpha, TexturedQuadSink sink) {
            if (alpha <= 4) return;
            int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, bl = rgb & 0xFF;
            Vector3f s = new Vector3f(side).mul(halfW);
            Vector3f p0 = new Vector3f(a).sub(s);
            Vector3f p1 = new Vector3f(a).add(s);
            Vector3f p2 = new Vector3f(b).add(s);
            Vector3f p3 = new Vector3f(b).sub(s);
            emitQuad(sink, ElaraVfxTextures.TEX_ENERGY_BEAM,
                p0, u0, 0.0f, p1, u0, 1.0f, p2, u1, 1.0f, p3, u1, 0.0f, r, g, bl, alpha);
        }
    }

    // ==================== 3. DELICATE HAIRLINE RING / RIPPLE ====================

    private static final class HairlineRingEffect extends VfxComponent {
        final double cx, cy, cz;
        final float startRadius, endRadius;
        final float pitchDeg, rollDeg, initialYawDeg, spinDegPerSec;
        final float riseY;
        final int texId, rgb, maxAlpha;

        HairlineRingEffect(int ownerId, long nowNs, float delay, float dur,
                           double cx, double cy, double cz,
                           float startR, float endR,
                           float pitchDeg, float rollDeg, float initYawDeg, float spinDegPerSec,
                           float riseY, int texId, int rgb, int maxAlpha) {
            super(ownerId, nowNs, delay, dur);
            this.cx = cx; this.cy = cy; this.cz = cz;
            this.startRadius = startR; this.endRadius = endR;
            this.pitchDeg = pitchDeg; this.rollDeg = rollDeg;
            this.initialYawDeg = initYawDeg; this.spinDegPerSec = spinDegPerSec;
            this.riseY = riseY;
            this.texId = texId; this.rgb = rgb;
            this.maxAlpha = MathHelper.clamp(maxAlpha, 20, 140);
        }

        @Override
        void render(float t, double ox, double oy, double oz, double camX, double camY, double camZ, TexturedQuadSink sink) {
            float grow = ElaraCurves.eval(ElaraCurves.BlendOption.EXP_OUT, t);
            float alphaF = ElaraCurves.envelope(t, 0.14f, 0.36f);
            int a = MathHelper.clamp(Math.round(alphaF * maxAlpha), 0, maxAlpha);
            if (a <= 4) return;

            float rad = MathHelper.lerp(grow, startRadius, endRadius);
            float yaw = (initialYawDeg + spinDegPerSec * t * durationSec) * DEG;
            Quaternionf q = new Quaternionf().rotateX(pitchDeg * DEG).rotateZ(rollDeg * DEG).rotateY(yaw);

            float rx = (float) (cx - ox);
            float ry = (float) (cy - oy) + riseY * grow;
            float rz = (float) (cz - oz);
            int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;

            Vector3f p0 = new Vector3f(-rad, 0f, -rad).rotate(q).add(rx, ry, rz);
            Vector3f p1 = new Vector3f( rad, 0f, -rad).rotate(q).add(rx, ry, rz);
            Vector3f p2 = new Vector3f( rad, 0f,  rad).rotate(q).add(rx, ry, rz);
            Vector3f p3 = new Vector3f(-rad, 0f,  rad).rotate(q).add(rx, ry, rz);
            emitQuad(sink, texId, p0, 0f, 0f, p1, 1f, 0f, p2, 1f, 1f, p3, 0f, 1f, r, g, b, a);
        }
    }

    // ==================== 4. SPATIAL RIFT TEAR (次元空间裂隙) ====================

    private static final class SpatialRiftEffect extends VfxComponent {
        final double cx, cy, cz;
        final float yawDeg, rollDeg;
        final float length, height;
        final int rimRgb;

        SpatialRiftEffect(int ownerId, long nowNs, float delay, float dur,
                          double cx, double cy, double cz,
                          float yawDeg, float rollDeg, float length, float height, int rimRgb) {
            super(ownerId, nowNs, delay, dur);
            this.cx = cx; this.cy = cy; this.cz = cz;
            this.yawDeg = yawDeg; this.rollDeg = rollDeg;
            this.length = length; this.height = height;
            this.rimRgb = rimRgb;
        }

        @Override
        void render(float t, double ox, double oy, double oz, double camX, double camY, double camZ, TexturedQuadSink sink) {
            float openScale = t < 0.18f
                ? ElaraCurves.eval(ElaraCurves.BlendOption.BACK_OUT, t / 0.18f)
                : (t > 0.78f ? 1.0f - (t - 0.78f) / 0.22f : 1.0f);
            float pulse = 1.0f + 0.08f * MathHelper.sin(t * 32.0f);
            float halfL = length * 0.5f * MathHelper.clamp(openScale, 0.0f, 1.2f);
            float halfH = height * 0.5f * MathHelper.clamp(openScale, 0.0f, 1.2f) * pulse;
            int a = MathHelper.clamp(Math.round(Math.min(1.0f, openScale * 1.35f) * 215.0f), 0, 225);
            if (a <= 4 || halfL < 0.05f) return;

            Quaternionf q = new Quaternionf().rotateY(-yawDeg * DEG).rotateZ(rollDeg * DEG);
            float rx = (float) (cx - ox), ry = (float) (cy - oy), rz = (float) (cz - oz);
            int r = (rimRgb >> 16) & 0xFF, g = (rimRgb >> 8) & 0xFF, b = rimRgb & 0xFF;

            for (int plane = 0; plane < 2; plane++) {
                Quaternionf qp = plane == 0 ? q : new Quaternionf(q).rotateX(34.0f * DEG);
                Vector3f p0 = new Vector3f(-halfL, -halfH, 0f).rotate(qp).add(rx, ry, rz);
                Vector3f p1 = new Vector3f( halfL, -halfH, 0f).rotate(qp).add(rx, ry, rz);
                Vector3f p2 = new Vector3f( halfL,  halfH, 0f).rotate(qp).add(rx, ry, rz);
                Vector3f p3 = new Vector3f(-halfL,  halfH, 0f).rotate(qp).add(rx, ry, rz);
                emitQuad(sink, ElaraVfxTextures.TEX_SPATIAL_RIFT,
                    p0, 0f, 1f, p1, 1f, 1f, p2, 1f, 0f, p3, 0f, 0f, r, g, b, a);
            }
        }
    }

    // ==================== 5. 3D HINGED STARLIGHT BUTTERFLY (振翅星蝶) ====================

    private static final class StarButterflyEffect extends VfxComponent {
        final double x0, y0, z0, c1x, c1y, c1z, c2x, c2y, c2z, x1, y1, z1;
        final float wingSize, flapFreq, phaseSeed;
        final int rgb;

        StarButterflyEffect(int ownerId, long nowNs, float delay, float dur,
                            double x0, double y0, double z0,
                            double c1x, double c1y, double c1z,
                            double c2x, double c2y, double c2z,
                            double x1, double y1, double z1,
                            float wingSize, float flapFreq, float phaseSeed, int rgb) {
            super(ownerId, nowNs, delay, dur);
            this.x0 = x0; this.y0 = y0; this.z0 = z0;
            this.c1x = c1x; this.c1y = c1y; this.c1z = c1z;
            this.c2x = c2x; this.c2y = c2y; this.c2z = c2z;
            this.x1 = x1; this.y1 = y1; this.z1 = z1;
            this.wingSize = wingSize;
            this.flapFreq = flapFreq;
            this.phaseSeed = phaseSeed;
            this.rgb = rgb;
        }

        private void evalBezier(float u, Vector3f out) {
            float inv = 1.0f - u;
            float b0 = inv * inv * inv;
            float b1 = 3.0f * inv * inv * u;
            float b2 = 3.0f * inv * u * u;
            float b3 = u * u * u;
            out.set(
                (float) (b0 * x0 + b1 * c1x + b2 * c2x + b3 * x1),
                (float) (b0 * y0 + b1 * c1y + b2 * c2y + b3 * y1),
                (float) (b0 * z0 + b1 * c1z + b2 * c2z + b3 * z1)
            );
        }

        @Override
        void render(float t, double ox, double oy, double oz, double camX, double camY, double camZ, TexturedQuadSink sink) {
            float u = ElaraCurves.eval(ElaraCurves.BlendOption.CUBIC_IN_OUT, t);
            float alpha = ElaraCurves.envelope(t, 0.14f, 0.26f);
            int a = MathHelper.clamp(Math.round(alpha * 215.0f), 0, 225);
            if (a <= 4) return;

            Vector3f pos = new Vector3f();
            Vector3f ahead = new Vector3f();
            evalBezier(u, pos);
            evalBezier(Math.min(1.0f, u + 0.03f), ahead);
            Vector3f fwd = new Vector3f(ahead).sub(pos);
            if (fwd.lengthSquared() < 1e-5f) fwd.set(0, 0, 1); else fwd.normalize();

            float yaw = (float) Math.atan2(fwd.x, fwd.z);
            float pitch = -(float) Math.asin(MathHelper.clamp(fwd.y, -0.98f, 0.98f));
            float flap = MathHelper.sin(t * durationSec * flapFreq + phaseSeed) * 0.92f + 0.25f;

            float px = pos.x - (float) ox;
            float py = pos.y - (float) oy + MathHelper.sin(t * durationSec * flapFreq * 0.5f + phaseSeed) * 0.06f;
            float pz = pos.z - (float) oz;

            Quaternionf bodyQ = new Quaternionf().rotateY(yaw).rotateX(pitch);
            float w = wingSize * (0.72f + 0.34f * alpha);
            float h = w * 1.15f;
            float wx = w * MathHelper.cos(flap);
            float wy = w * MathHelper.sin(flap);
            int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;

            Vector3f cFront = new Vector3f(0f, 0f,  h * 0.5f).rotate(bodyQ).add(px, py, pz);
            Vector3f cBack  = new Vector3f(0f, 0f, -h * 0.5f).rotate(bodyQ).add(px, py, pz);
            Vector3f rFront = new Vector3f( wx, wy,  h * 0.5f).rotate(bodyQ).add(px, py, pz);
            Vector3f rBack  = new Vector3f( wx, wy, -h * 0.5f).rotate(bodyQ).add(px, py, pz);
            Vector3f lFront = new Vector3f(-wx, wy,  h * 0.5f).rotate(bodyQ).add(px, py, pz);
            Vector3f lBack  = new Vector3f(-wx, wy, -h * 0.5f).rotate(bodyQ).add(px, py, pz);

            emitQuad(sink, ElaraVfxTextures.TEX_STAR_BUTTERFLY,
                cBack, 0f, 1f, rBack, 1f, 1f, rFront, 1f, 0f, cFront, 0f, 0f, r, g, b, a);
            emitQuad(sink, ElaraVfxTextures.TEX_STAR_BUTTERFLY,
                cBack, 0f, 1f, lBack, 1f, 1f, lFront, 1f, 0f, cFront, 0f, 0f, r, g, b, a);
        }
    }

    // ==================== 6. 3D ORBITAL LANCE / BLADE ARRAY ====================

    private static final class OrbitalBladeEffect extends VfxComponent {
        final double sx, sy, sz, ex, ey, ez;
        final float bladeLen, bladeHalfW;
        final float chargeFrac;
        final int rgb;

        OrbitalBladeEffect(int ownerId, long nowNs, float delay, float dur,
                           double sx, double sy, double sz, double ex, double ey, double ez,
                           float bladeLen, float bladeHalfW, float chargeFrac, int rgb) {
            super(ownerId, nowNs, delay, dur);
            this.sx = sx; this.sy = sy; this.sz = sz;
            this.ex = ex; this.ey = ey; this.ez = ez;
            this.bladeLen = bladeLen;
            this.bladeHalfW = bladeHalfW;
            this.chargeFrac = MathHelper.clamp(chargeFrac, 0.05f, 0.75f);
            this.rgb = rgb;
        }

        @Override
        void render(float t, double ox, double oy, double oz, double camX, double camY, double camZ, TexturedQuadSink sink) {
            float moveU = t < chargeFrac ? 0.0f : ElaraCurves.eval(ElaraCurves.BlendOption.EXP_OUT, (t - chargeFrac) / (1.0f - chargeFrac));
            float scaleIn = t < chargeFrac ? ElaraCurves.eval(ElaraCurves.BlendOption.BACK_OUT, t / chargeFrac) : 1.0f;
            float alphaF = t > 0.82f ? 1.0f - (t - 0.82f) / 0.18f : Math.min(1.0f, scaleIn * 1.1f);
            int a = MathHelper.clamp(Math.round(alphaF * 215.0f), 0, 225);
            if (a <= 4) return;

            Vector3f from = new Vector3f((float) (sx - ox), (float) (sy - oy), (float) (sz - oz));
            Vector3f to   = new Vector3f((float) (ex - ox), (float) (ey - oy), (float) (ez - oz));
            Vector3f dir  = new Vector3f(to).sub(from);
            float dist = dir.length();
            if (dist < 0.05f) return;
            dir.div(dist);

            float pullBack = t < chargeFrac ? -0.30f * ElaraCurves.eval(ElaraCurves.BlendOption.SINUSOIDAL, t / chargeFrac) : 0.0f;
            Vector3f center = new Vector3f(from).lerp(to, moveU).fma(pullBack, dir);

            Vector3f ref = Math.abs(dir.y) > 0.92f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
            Vector3f sideA = new Vector3f(dir).cross(ref).normalize();
            Vector3f sideB = new Vector3f(dir).cross(sideA).normalize();

            float halfL = bladeLen * 0.5f * MathHelper.clamp(scaleIn, 0.2f, 1.2f) * (1.0f + moveU * 0.30f);
            float halfW = bladeHalfW * MathHelper.clamp(scaleIn, 0.2f, 1.15f);
            Vector3f tail = new Vector3f(center).fma(-halfL, dir);
            Vector3f tip  = new Vector3f(center).fma( halfL, dir);
            int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;

            for (int fin = 0; fin < 2; fin++) {
                Vector3f s = new Vector3f(fin == 0 ? sideA : sideB).mul(halfW);
                Vector3f p0 = new Vector3f(tail).sub(s);
                Vector3f p1 = new Vector3f(tail).add(s);
                Vector3f p2 = new Vector3f(tip).add(s);
                Vector3f p3 = new Vector3f(tip).sub(s);
                emitQuad(sink, ElaraVfxTextures.TEX_STAR_LANCE,
                    p0, 0f, 0f, p1, 0f, 1f, p2, 1f, 1f, p3, 1f, 0f, r, g, b, a);
            }
        }
    }

    // ==================== 7. PHOTON-STYLE ARA MOTION TRAIL ====================

    private static final class TrailPoint {
        final double x, y, z;
        final long timeNs;
        final int rgb;
        final float width;

        TrailPoint(double x, double y, double z, long timeNs, int rgb, float width) {
            this.x = x; this.y = y; this.z = z;
            this.timeNs = timeNs;
            this.rgb = rgb;
            this.width = width;
        }
    }

    private static final class AraTrailTrack {
        final int ownerElaraId;
        final ArrayDeque<TrailPoint> points = new ArrayDeque<>(28);
        final float maxLifeSec;
        long lastSampleNs = 0L;

        AraTrailTrack(int ownerElaraId, float maxLifeSec) {
            this.ownerElaraId = ownerElaraId;
            this.maxLifeSec = maxLifeSec;
        }

        void addSample(double x, double y, double z, int rgb, float width, long nowNs) {
            TrailPoint head = points.peekLast();
            if (head != null) {
                double d2 = (x - head.x) * (x - head.x) + (y - head.y) * (y - head.y) + (z - head.z) * (z - head.z);
                if (d2 < 0.022 && (nowNs - lastSampleNs) < 38_000_000L) return;
            }
            lastSampleNs = nowNs;
            points.addLast(new TrailPoint(x, y, z, nowNs, rgb, width));
            while (points.size() > 22) points.removeFirst();
        }

        boolean pruneAndCheckEmpty(long nowNs) {
            long maxNs = (long) (maxLifeSec * 1_000_000_000.0f);
            while (!points.isEmpty() && (nowNs - points.peekFirst().timeNs) > maxNs) {
                points.removeFirst();
            }
            return points.isEmpty();
        }

        void render(long nowNs, double ox, double oy, double oz, double camX, double camY, double camZ, TexturedQuadSink sink) {
            if (points.size() < 2) return;
            TrailPoint[] arr = points.toArray(new TrailPoint[0]);
            int n = arr.length;
            float maxLife = maxLifeSec;
            Vector3f prevL = null, prevR = null;
            float prevU = 0f;

            for (int i = 0; i < n; i++) {
                TrailPoint pt = arr[i];
                float ageSec = (float) ((nowNs - pt.timeNs) / 1_000_000_000.0);
                float lifeFrac = MathHelper.clamp(1.0f - ageSec / maxLife, 0.0f, 1.0f);
                float u = i / (float) (n - 1);

                TrailPoint pPrev = arr[Math.max(0, i - 1)];
                TrailPoint pNext = arr[Math.min(n - 1, i + 1)];
                Vector3f tangent = new Vector3f(
                    (float) (pNext.x - pPrev.x),
                    (float) (pNext.y - pPrev.y),
                    (float) (pNext.z - pPrev.z)
                );
                if (tangent.lengthSquared() < 1e-6f) tangent.set(0, 1, 0); else tangent.normalize();

                Vector3f toCam = new Vector3f((float) (camX - pt.x), (float) (camY - pt.y), (float) (camZ - pt.z));
                Vector3f side = new Vector3f(toCam).cross(tangent);
                if (side.lengthSquared() < 1e-5f) side.set(1, 0, 0); else side.normalize();

                float halfW = pt.width * 0.45f * lifeFrac * (0.25f + 0.75f * MathHelper.sin(u * (float) Math.PI * 0.9f + 0.1f));
                float rx = (float) (pt.x - ox), ry = (float) (pt.y - oy), rz = (float) (pt.z - oz);
                Vector3f curL = new Vector3f(rx, ry, rz).fma(-halfW, side);
                Vector3f curR = new Vector3f(rx, ry, rz).fma( halfW, side);

                if (prevL != null) {
                    int r = (pt.rgb >> 16) & 0xFF, g = (pt.rgb >> 8) & 0xFF, b = pt.rgb & 0xFF;
                    int a = MathHelper.clamp(Math.round(lifeFrac * 155.0f), 0, 168);
                    if (a > 4) {
                        emitQuad(sink, ElaraVfxTextures.TEX_SLASH_RIBBON,
                            prevL, prevU, 0.0f, prevR, prevU, 1.0f, curR, u, 1.0f, curL, u, 0.0f, r, g, b, a);
                    }
                }
                prevL = curL;
                prevR = curR;
                prevU = u;
            }
        }
    }

    // ==================== STATE & LIFECYCLE ====================

    private static final List<VfxComponent> EFFECTS = new ArrayList<>();
    private static final Map<Long, AraTrailTrack> TRAILS = new ConcurrentHashMap<>();

    private static void add(VfxComponent comp) {
        synchronized (EFFECTS) {
            if (EFFECTS.size() >= MAX_ACTIVE_EFFECTS) {
                EFFECTS.remove(0);
            }
            EFFECTS.add(comp);
        }
    }

    /** Records a live Photon-style AraTrail point (Form 2 aerial ribbons or Floating Grimoire wakes). */
    public static void recordTrailPoint(int ownerElaraId, int channelId, double x, double y, double z,
                                        int rgb, float width, float lifeSec) {
        if (ownerElaraId <= 0) return;
        long key = (((long) ownerElaraId) << 32) | (channelId & 0xFFFFFFFFL);
        AraTrailTrack track = TRAILS.computeIfAbsent(key, k -> new AraTrailTrack(ownerElaraId, lifeSec));
        track.addSample(x, y, z, rgb, width, System.nanoTime());
    }

    public static boolean hasActiveEffectsFor(int entityId) {
        long now = System.nanoTime();
        synchronized (EFFECTS) {
            for (VfxComponent c : EFFECTS) {
                if (c.ownerEntityId == entityId && c.progress(now) < 1.0f) return true;
            }
        }
        for (AraTrailTrack tr : TRAILS.values()) {
            if (tr.ownerElaraId == entityId && !tr.points.isEmpty()) return true;
        }
        return false;
    }

    /** Renders all active 3D volumetric VFX &amp; AraTrails belonging to {@code entityId}. */
    public static void renderForEntity(int entityId, double originX, double originY, double originZ,
                                       double camX, double camY, double camZ, TexturedQuadSink sink) {
        long now = System.nanoTime();
        List<VfxComponent> active = null;
        synchronized (EFFECTS) {
            Iterator<VfxComponent> it = EFFECTS.iterator();
            while (it.hasNext()) {
                VfxComponent c = it.next();
                float p = c.progress(now);
                if (p >= 1.0f) {
                    it.remove();
                    continue;
                }
                if (c.ownerEntityId == entityId && p >= 0.0f) {
                    if (active == null) active = new ArrayList<>(8);
                    active.add(c);
                }
            }
        }
        if (active != null) {
            for (VfxComponent c : active) {
                float p = c.progress(now);
                if (p >= 0.0f && p < 1.0f) {
                    c.render(p, originX, originY, originZ, camX, camY, camZ, sink);
                }
            }
        }

        Iterator<Map.Entry<Long, AraTrailTrack>> tit = TRAILS.entrySet().iterator();
        while (tit.hasNext()) {
            AraTrailTrack tr = tit.next().getValue();
            if (tr.pruneAndCheckEmpty(now)) {
                tit.remove();
                continue;
            }
            if (tr.ownerElaraId == entityId) {
                tr.render(now, originX, originY, originZ, camX, camY, camZ, sink);
            }
        }
    }

    // ==================== CLEAN, RESTRAINED COMPOSITE VFX PRESETS ====================

    public static void spawnSlashArc(int ownerId, double cx, double cy, double cz,
                                     float yawDeg, float pitchDeg, float rollDeg,
                                     float radius, float sweepDeg, int primaryRgb, int coreRgb, boolean darkRim, float delaySec) {
        long now = System.nanoTime();
        add(new SlashRibbonEffect(ownerId, now, delaySec, 0.30f, cx, cy, cz,
            yawDeg, pitchDeg, rollDeg, radius * 0.48f, radius, radius * 0.20f,
            -sweepDeg * 0.5f, sweepDeg, primaryRgb, coreRgb, darkRim));
    }

    /** Crisp X-Slash (Form 2 2A / Dodge Counter): pure twin intersecting crescent blade ribbons — ZERO floor rings! */
    public static void spawnXSlash(int ownerId, double cx, double cy, double cz, float yawDeg, float scale,
                                   int primaryRgb, int secondaryRgb, boolean darkRim) {
        long now = System.nanoTime();
        float r = 2.05f * scale;
        add(new SlashRibbonEffect(ownerId, now, 0.0f, 0.32f, cx, cy, cz,
            yawDeg, 18f, 36f, r * 0.44f, r, 0.42f, -92f, 188f, primaryRgb, CLOUD_WHITE, darkRim));
        add(new SlashRibbonEffect(ownerId, now, 0.08f, 0.34f, cx, cy, cz,
            yawDeg, -14f, -38f, r * 0.44f, r * 1.06f, 0.48f, 92f, -188f, secondaryRgb, STAR_GOLD, darkRim));
    }

    /**
     * Form 2 Dimension Rift Slash (「裂穹星斩」):
     * 3 razor-sharp intersecting slash arcs + 3 suspended jagged dark void rifts + ONE crisp detonation ripple!
     */
    public static void spawnDimensionRift(int ownerId, double cx, double cy, double cz, float yawDeg, float scale) {
        long now = System.nanoTime();
        float r = 2.45f * scale;
        float[] rolls = { 34f, -38f, 4f };
        float[] pitches = { 16f, -14f, 6f };
        int[] cols = { STAR_GOLD, CYAN_GLOW, SAPPHIRE };

        for (int i = 0; i < 3; i++) {
            float d = i * 0.11f;
            float sign = (i == 1) ? -1.0f : 1.0f;
            add(new SlashRibbonEffect(ownerId, now, d, 0.32f, cx, cy + (i - 1) * 0.22, cz,
                yawDeg + i * 24f, pitches[i], rolls[i], r * 0.44f, r * (0.92f + i * 0.10f), 0.50f,
                -100f * sign, 210f * sign, cols[i], CLOUD_WHITE, true));
            add(new SpatialRiftEffect(ownerId, now, d + 0.03f, 0.65f - d * 0.45f,
                cx, cy + (i - 1) * 0.20, cz, yawDeg + i * 24f, rolls[i], 3.1f * scale, 0.68f * scale, cols[i]));
        }
        // Single crisp thin detonation shockwave ripple (no heavy astrolabe clutter!)
        add(new HairlineRingEffect(ownerId, now, 0.54f, 0.34f, cx, cy, cz,
            0.35f, 3.2f * scale, 0f, 0f, yawDeg, 120f, 0.05f, ElaraVfxTextures.TEX_SHOCKWAVE_RING, STAR_GOLD, 95));
    }

    /**
     * Form 1 Prism Mirror Stasis (「折光星镜」):
     * ONE subtle hairline ground astrolabe + 4 slender refracted light beams — zero opaque mirror walls!
     */
    public static void spawnPrismMirror(int ownerId, double sx, double sy, double sz,
                                        double tx, double ty, double tz, float scale) {
        long now = System.nanoTime();
        float r = 2.15f * scale;
        add(new HairlineRingEffect(ownerId, now, 0.0f, 1.35f, tx, ty + 0.08, tz,
            0.40f, r, 0f, 0f, 0f, 36f, 0.0f, ElaraVfxTextures.TEX_ASTROLABE_RING, ICE_BLUE, 95));
        double m1x = tx + r * 0.90, m1z = tz + r * 0.25;
        double m2x = tx - r * 0.84, m2z = tz - r * 0.40;
        double m3x = tx + r * 0.14, m3z = tz - r * 0.92;
        add(new VolumetricBeamEffect(ownerId, now, 0.08f, 0.36f, sx, sy, sz, m1x, ty + 1.05, m1z, 0.12f, ICE_BLUE, CLOUD_WHITE, false));
        add(new VolumetricBeamEffect(ownerId, now, 0.18f, 0.38f, m1x, ty + 1.05, m1z, m2x, ty + 0.90, m2z, 0.14f, STAR_GOLD, CLOUD_WHITE, false));
        add(new VolumetricBeamEffect(ownerId, now, 0.28f, 0.38f, m2x, ty + 0.90, m2z, m3x, ty + 1.15, m3z, 0.14f, CYAN_GLOW, CLOUD_WHITE, false));
        add(new VolumetricBeamEffect(ownerId, now, 0.38f, 0.40f, m3x, ty + 1.15, m3z, tx, ty + 0.80, tz, 0.18f, STAR_GOLD, CLOUD_WHITE, false));
    }

    /**
     * Form 1 Starlight Butterflies (「星蝶徊光」):
     * Pure flock of delicate 3D flapping celestial butterflies along graceful Bezier ribbons — ZERO magic circles!
     */
    public static void spawnStarButterflies(int ownerId, double sx, double sy, double sz,
                                            double tx, double ty, double tz, float scale, boolean formTwo) {
        long now = System.nanoTime();
        int count = MathHelper.clamp(Math.round(8 * scale), 5, 11);
        double dx = tx - sx, dz = tz - sz;
        double horiz = Math.max(0.5, Math.hypot(dx, dz));
        double rx = -dz / horiz, rz = dx / horiz;

        for (int i = 0; i < count; i++) {
            float f = (i / (float) Math.max(1, count - 1)) * 2.0f - 1.0f;
            float arcSide = f * 2.3f * scale + (((i & 1) == 0) ? 0.55f : -0.55f);
            float arcUp = 0.7f + (i % 3) * 0.65f;
            double c1x = sx + dx * 0.32 + rx * arcSide;
            double c1y = sy + arcUp;
            double c1z = sz + dz * 0.32 + rz * arcSide;
            double c2x = sx + dx * 0.74 - rx * arcSide * 0.45;
            double c2y = ty + 0.65 + (i % 2) * 0.75;
            double c2z = sz + dz * 0.74 - rz * arcSide * 0.45;
            int col = (i % 3 == 0) ? STAR_GOLD : ((i % 3 == 1) ? CYAN_GLOW : ICE_BLUE);
            add(new StarButterflyEffect(ownerId, now, i * 0.035f, 0.74f + (i % 3) * 0.07f,
                sx, sy, sz, c1x, c1y, c1z, c2x, c2y, c2z,
                tx + rx * (f * 0.4), ty + 0.55, tz + rz * (f * 0.4),
                0.21f * scale, 22.0f + (i % 4) * 3.0f, i * 1.7f, col));
        }
    }

    /** Sleek Volumetric Beam (Form 2 4A / Form 1 Forte Beam): focused laser lance + ONE tiny impact ripple! */
    public static void spawnVolumetricBeam(int ownerId, double sx, double sy, double sz,
                                           double tx, double ty, double tz, float radius,
                                           int outerRgb, int coreRgb, boolean helicalCoil) {
        long now = System.nanoTime();
        float r = MathHelper.clamp(radius * 0.68f, 0.14f, 0.46f);
        add(new VolumetricBeamEffect(ownerId, now, 0.0f, 0.46f, sx, sy, sz, tx, ty, tz, r, outerRgb, coreRgb, helicalCoil));
        add(new HairlineRingEffect(ownerId, now, 0.0f, 0.30f, tx, ty + 0.10, tz,
            0.25f, Math.min(2.6f, Math.max(1.4f, r * 5.2f)), 0f, 0f, 0f, 90f, 0.0f,
            ElaraVfxTextures.TEX_SHOCKWAVE_RING, outerRgb, 85));
    }

    /**
     * Form 2 Resonance Liberation (「星海终末域」):
     * ONE subtle hairline ground astrolabe + 8 converging 3D Orbital Star Lances + focused Helical Beam + ONE shockwave ripple!
     */
    public static void spawnStarDomainLiberation(int ownerId, double cx, double cy, double cz, float scale) {
        long now = System.nanoTime();
        float domR = 4.4f * scale;
        // Single subtle hairline astrolabe on the ground (clean, never blinds the screen!)
        add(new HairlineRingEffect(ownerId, now, 0.0f, 1.55f, cx, cy + 0.08, cz,
            0.7f, domR, 0f, 0f, 0f, 28f, 0.0f, ElaraVfxTextures.TEX_ASTROLABE_RING, STAR_GOLD, 105));

        for (int i = 0; i < 8; i++) {
            double ang = i * (Math.PI * 2.0 / 8.0);
            double lx = cx + Math.cos(ang) * (domR * 0.72);
            double lz = cz + Math.sin(ang) * (domR * 0.72);
            double ly = cy + 6.0 + (i % 2) * 1.0;
            int col = (i % 2 == 0) ? STAR_GOLD : CYAN_GLOW;
            add(new OrbitalBladeEffect(ownerId, now, 0.16f + i * 0.055f, 0.54f,
                lx, ly, lz, cx + Math.cos(ang) * 0.45, cy + 0.35, cz + Math.sin(ang) * 0.45,
                2.5f, 0.28f, 0.34f, col));
        }

        add(new VolumetricBeamEffect(ownerId, now, 0.72f, 0.68f,
            cx, cy + 12.0, cz, cx, cy + 0.1, cz, 0.54f * scale, SAPPHIRE, STAR_GOLD, true));
        add(new HairlineRingEffect(ownerId, now, 0.76f, 0.44f, cx, cy + 0.15, cz,
            0.5f, domR * 1.15f, 0f, 0f, 0f, 95f, 0.08f, ElaraVfxTextures.TEX_SHOCKWAVE_RING, STAR_GOLD, 110));
    }

    /** Orbital Blade Volley (Form 2 3A / 5A): pure 3D converging starlight spears — ZERO circles! */
    public static void spawnOrbitalBladeVolley(int ownerId, double cx, double cy, double cz, float scale, int count) {
        long now = System.nanoTime();
        int n = MathHelper.clamp(count, 3, 7);
        float r = 2.9f * scale;
        for (int i = 0; i < n; i++) {
            double ang = i * (Math.PI * 2.0 / n) + 0.35;
            double sx = cx + Math.cos(ang) * r;
            double sz = cz + Math.sin(ang) * r;
            double sy = cy + 0.8 + ((i & 1) == 0 ? 0.50 : -0.20);
            int col = (i % 2 == 0) ? STAR_GOLD : CYAN_GLOW;
            add(new OrbitalBladeEffect(ownerId, now, i * 0.045f, 0.46f,
                sx, sy, sz, cx, cy + 0.3, cz, 1.85f * scale, 0.22f * scale, 0.36f, col));
        }
    }

    /** Form 2 Aerial Plunge Breaker (「陨星裂地斩」): vertical lance + crescent slash + ONE thin ground ripple! */
    public static void spawnPlungeBreaker(int ownerId, double sx, double sy, double sz,
                                          double tx, double ty, double tz, float scale) {
        long now = System.nanoTime();
        add(new VolumetricBeamEffect(ownerId, now, 0.0f, 0.36f, sx, sy, sz, tx, ty + 0.1, tz, 0.30f * scale, STAR_GOLD, CLOUD_WHITE, true));
        add(new SlashRibbonEffect(ownerId, now, 0.04f, 0.36f, tx, ty + 1.0, tz,
            0f, 82f, 0f, 0.65f, 2.35f * scale, 0.55f, -105f, 225f, CYAN_GLOW, STAR_GOLD, true));
        add(new HairlineRingEffect(ownerId, now, 0.08f, 0.38f, tx, ty + 0.10, tz,
            0.35f, 3.6f * scale, 0f, 0f, 0f, 110f, 0.02f, ElaraVfxTextures.TEX_SHOCKWAVE_RING, STAR_GOLD, 105));
    }

    /** Form 2 Exclusive Wide-Area Astral Waltz (「星穹华尔兹」): pure triple tilted 360° blade arcs — ZERO floor circle! */
    public static void spawnWaltzStorm(int ownerId, double cx, double cy, double cz, float scale) {
        long now = System.nanoTime();
        float r = 4.2f * scale;
        add(new SlashRibbonEffect(ownerId, now, 0.0f, 0.50f, cx, cy + 0.75, cz,
            0f, 12f, 14f, r * 0.52f, r, 1.1f, 0f, 320f, CYAN_GLOW, CLOUD_WHITE, true));
        add(new SlashRibbonEffect(ownerId, now, 0.14f, 0.52f, cx, cy + 1.05, cz,
            90f, -14f, -16f, r * 0.55f, r * 1.12f, 1.2f, 180f, -320f, STAR_GOLD, CLOUD_WHITE, true));
        add(new SlashRibbonEffect(ownerId, now, 0.28f, 0.50f, cx, cy + 0.65, cz,
            45f, 6f, 22f, r * 0.58f, r * 1.20f, 1.25f, 0f, 330f, SAPPHIRE, STAR_GOLD, true));
    }

    /** Perfect Dodge (「时停星影」): sleek warp line + 3 tiny butterflies + ONE crisp tiny ripple — ZERO heavy magic circles! */
    public static void spawnPerfectDodgeHalo(int ownerId, double ox, double oy, double oz,
                                             double dx, double dy, double dz, boolean formTwo) {
        long now = System.nanoTime();
        int col1 = formTwo ? STAR_GOLD : ICE_BLUE;
        int col2 = formTwo ? CYAN_GLOW : CLOUD_WHITE;
        add(new HairlineRingEffect(ownerId, now, 0.0f, 0.30f, ox, oy + 0.95, oz,
            0.25f, 1.55f, 0f, 0f, 0f, 120f, 0.0f, ElaraVfxTextures.TEX_SHOCKWAVE_RING, col2, 85));
        add(new VolumetricBeamEffect(ownerId, now, 0.0f, 0.24f, ox, oy + 0.95, oz, dx, dy + 0.95, dz, 0.10f, col1, CLOUD_WHITE, false));
        for (int i = 0; i < 3; i++) {
            double ang = i * (Math.PI * 2.0 / 3.0) + 0.4;
            add(new StarButterflyEffect(ownerId, now, 0.02f * i, 0.58f,
                ox, oy + 0.95, oz,
                ox + Math.cos(ang) * 0.9, oy + 1.35, oz + Math.sin(ang) * 0.9,
                ox + Math.cos(ang + 0.6) * 1.5, oy + 1.75, oz + Math.sin(ang + 0.6) * 1.5,
                dx + Math.cos(ang) * 0.35, dy + 1.15, dz + Math.sin(ang) * 0.35,
                0.18f, 24.0f, i * 2.1f, (i & 1) == 0 ? col1 : col2));
        }
    }

    /** Single clean thin expanding shockwave ripple (never stacks multiple bright discs!). */
    public static void spawnShockwaveRipple(int ownerId, double cx, double cy, double cz,
                                            float radius, float durationSec, int rgb, int maxAlpha) {
        long now = System.nanoTime();
        add(new HairlineRingEffect(ownerId, now, 0.0f, durationSec, cx, cy, cz,
            0.25f, Math.min(4.2f, radius), 0f, 0f, 0f, 90f, 0.04f,
            ElaraVfxTextures.TEX_SHOCKWAVE_RING, rgb, maxAlpha));
    }

    /** Tiny, whisper-delicate hairline hologram ring strictly for palm idle &amp; Form 2 meditation! */
    public static void spawnMiniHalo(int ownerId, double cx, double cy, double cz,
                                     float radius, float durationSec, int rgb) {
        long now = System.nanoTime();
        add(new HairlineRingEffect(ownerId, now, 0.0f, durationSec, cx, cy, cz,
            radius * 0.45f, Math.min(1.15f, radius), 0f, 0f, 0f, 42f, 0.03f,
            ElaraVfxTextures.TEX_ASTROLABE_RING, rgb, 78));
    }

    // ==================== SINGLE-PASS GEOMETRY HELPER ====================

    /** Emits ONE clean quad (Minecraft's {@code entityTranslucentEmissive} already disables culling — no double-draw glare!). */
    private static void emitQuad(TexturedQuadSink sink, int texId,
                                 Vector3f p0, float u0, float v0,
                                 Vector3f p1, float u1, float v1,
                                 Vector3f p2, float u2, float v2,
                                 Vector3f p3, float u3, float v3,
                                 int r, int g, int b, int a) {
        sink.emitQuad(texId,
            p0.x, p0.y, p0.z, u0, v0,
            p1.x, p1.y, p1.z, u1, v1,
            p2.x, p2.y, p2.z, u2, v2,
            p3.x, p3.y, p3.z, u3, v3,
            r, g, b, a);
    }

    public static void clearAll() {
        synchronized (EFFECTS) { EFFECTS.clear(); }
        TRAILS.clear();
    }
}
