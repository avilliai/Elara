package xyz.apollodorus.elara.client.render;

import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.BookModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.state.CameraRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.client.vfx.ElaraVfxEngine;
import xyz.apollodorus.elara.entity.ArcaneGrimoireEntity;

/**
 * Renders Elara's independent, spring-physics floating {@link ArcaneGrimoireEntity}:
 * <ul>
 *   <li>Exact Minecraft <b>Enchanting-Table Book</b> articulation ({@link BookModel} with smooth damped page flipping,
 *       automatic target tracking, dynamic inertial banking tilt, and fullbright emissive rune glow layer!).</li>
 *   <li>Distinct Form 1 (Royal Navy &amp; Star-Gold) and Form 2 (Cosmic Obsidian-Sapphire &amp; Blazing Gold) grimoire skins.</li>
 *   <li><b>Real 3D Fluttering Glowing Pages ({@code 书页纷飞})</b>: hinged two-panel bending parchment quads swirling along
 *       helical trajectories around each open book, scaling organically from delicate ambient drift to a furious
 *       Form 2 battle storm!</li>
 * </ul>
 */
public class ArcaneGrimoireEntityRenderer extends EntityRenderer<ArcaneGrimoireEntity, ArcaneGrimoireRenderState> {
    private static final Identifier F1_TEX      = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara_grimoire.png");
    private static final Identifier F1_GLOW_TEX = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara_grimoire_glow.png");
    private static final Identifier F2_TEX      = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara_grimoire_f2.png");
    private static final Identifier F2_GLOW_TEX = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara_grimoire_f2_glow.png");
    private static final Identifier PAGE_TEX    = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara_grimoire_page.png");

    private final BookModel bookModel;

    public ArcaneGrimoireEntityRenderer(EntityRendererFactory.Context ctx) {
        super(ctx);
        this.shadowRadius = 0.0f;
        this.bookModel = new BookModel(ctx.getPart(EntityModelLayers.BOOK));
    }

    @Override
    public ArcaneGrimoireRenderState createRenderState() {
        return new ArcaneGrimoireRenderState();
    }

    @Override
    public void updateRenderState(ArcaneGrimoireEntity entity, ArcaneGrimoireRenderState state, float tickDelta) {
        super.updateRenderState(entity, state, tickDelta);
        state.formTwo = entity.isFormTwo();
        state.slotIndex = entity.getSlotIndex();
        state.mode = entity.getMode();
        state.renderAge = entity.age + tickDelta;
        state.pageAngle = MathHelper.lerp(tickDelta, entity.prevPageAngle, entity.pageAngle);
        state.openness = MathHelper.lerp(tickDelta, entity.prevOpenness, entity.openness);

        // Shortest-arc radian lerp matching EnchantingTableBlockEntityRenderer
        float dyaw = entity.bookYawRad - entity.prevBookYawRad;
        while (dyaw >= (float) Math.PI) dyaw -= (float) (Math.PI * 2.0);
        while (dyaw < -(float) Math.PI) dyaw += (float) (Math.PI * 2.0);
        state.bookYawRad = entity.prevBookYawRad + dyaw * tickDelta;

        state.bookPitchDeg = MathHelper.lerp(tickDelta, entity.prevBookPitchDeg, entity.bookPitchDeg);
        state.bankRollDeg = MathHelper.lerp(tickDelta, entity.prevBankRollDeg, entity.bankRollDeg);
        state.scaleAnim = MathHelper.lerp(tickDelta, entity.prevScaleAnim, entity.scaleAnim);
        state.flurry = MathHelper.lerp(tickDelta, entity.prevFlurryVisual, entity.flurryVisual);
        // Feed live swooping grimoire position into Elara's Photon-style AraTrail ribbon renderer!
        int ownerId = entity.getOwnerEntityId();
        if (ownerId > 0 && state.scaleAnim > 0.25f && (state.formTwo || state.flurry > 0.22f)) {
            Vec3d gp = entity.getLerpedPos(tickDelta);
            int col = state.formTwo
                ? ((state.slotIndex & 1) == 0 ? ElaraVfxEngine.STAR_GOLD : ElaraVfxEngine.CYAN_GLOW)
                : ElaraVfxEngine.ICE_BLUE;
            ElaraVfxEngine.recordTrailPoint(ownerId, 100 + state.slotIndex, gp.x, gp.y + 0.24, gp.z,
                col, state.formTwo ? 0.24f : 0.18f, state.formTwo ? 0.34f : 0.26f);
        }
    }

    @Override
    public void render(ArcaneGrimoireRenderState state, MatrixStack matrices,
                       OrderedRenderCommandQueue queue, CameraRenderState cameraState) {
        if (state.scaleAnim <= 0.02f) return;

        float age = state.renderAge;
        float hoverBob = MathHelper.sin(age * 0.11f + state.slotIndex * 1.7f) * 0.045f;

        matrices.push();
        matrices.translate(0.0f, 0.22f + hoverBob, 0.0f);

        // 1. Render the Enchanting-Table articulated 3D Grimoire with smooth inertial banking!
        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Y.rotation(-state.bookYawRad));
        // Exact vanilla Enchanting Table 80° lectern tilt + dynamic pitch toward targets & velocity bank!
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(80.0f - state.bookPitchDeg * 0.45f));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(state.bankRollDeg));
        matrices.scale(state.scaleAnim, state.scaleAnim, state.scaleAnim);

        // Exact EnchantingTableBlockEntityRenderer page flip phase formula!
        float flipL = MathHelper.clamp(MathHelper.fractionalPart(state.pageAngle + 0.25f) * 1.6f - 0.3f, 0.0f, 1.0f);
        float flipR = MathHelper.clamp(MathHelper.fractionalPart(state.pageAngle + 0.75f) * 1.6f - 0.3f, 0.0f, 1.0f);
        BookModel.BookModelState bookState = new BookModel.BookModelState(age, flipL, flipR, state.openness);

        Identifier bodyTex = state.formTwo ? F2_TEX : F1_TEX;
        Identifier glowTex = state.formTwo ? F2_GLOW_TEX : F1_GLOW_TEX;

        queue.submitModel(
            this.bookModel,
            bookState,
            matrices,
            RenderLayers.entityCutoutNoCull(bodyTex),
            state.light,
            OverlayTexture.DEFAULT_UV,
            -1,
            null,
            state.outlineColor,
            null
        );

        int glowAlpha = MathHelper.clamp(Math.round((state.formTwo ? 245 : 190) * Math.min(1.0f, 0.55f + state.flurry * 0.6f)), 110, 255);
        int glowTint = (glowAlpha << 24) | 0xFFFFFF;
        queue.submitModel(
            this.bookModel,
            bookState,
            matrices,
            RenderLayers.entityTranslucentEmissive(glowTex),
            LightmapTextureManager.MAX_LIGHT_COORDINATE,
            OverlayTexture.DEFAULT_UV,
            glowTint,
            null,
            0,
            null
        );
        matrices.pop();

        // 2. Render 3D Swirling Hinged Fluttering Rune Pages (书页纷飞) orbiting the open book!
        if (state.flurry > 0.05f && state.openness > 0.25f) {
            renderFlutteringPages(state, matrices, queue);
        }

        matrices.pop();
    }

    /**
     * Emits swirling 3D double-sided hinged parchment pages emerging from the open book spine and spiraling
     * outward with organic paper-bending flutter ({@code 书页纷飞})!
     */
    private void renderFlutteringPages(ArcaneGrimoireRenderState state, MatrixStack matrices, OrderedRenderCommandQueue queue) {
        final float flurry = state.flurry;
        final boolean formTwo = state.formTwo;
        final float age = state.renderAge;
        final int slot = state.slotIndex;
        final int pageCount = MathHelper.clamp(Math.round((formTwo ? 4.0f : 2.0f) + flurry * (formTwo ? 8.0f : 6.0f)), 2, 12);
        final float cycleTicks = formTwo ? 34.0f : 44.0f;

        queue.submitCustom(matrices, RenderLayers.entityTranslucentEmissive(PAGE_TEX), (entry, vc) -> {
            for (int i = 0; i < pageCount; i++) {
                float seed = i * 1.6180339f + slot * 2.71828f;
                float phase = ((age / cycleTicks) + (i / (float) pageCount)) % 1.0f;
                // Smooth fade in right off the book pages & fade gracefully out at spiral edge
                float lifeAlpha = MathHelper.sin(phase * (float) Math.PI);
                float alphaF = MathHelper.clamp(lifeAlpha * (0.48f + flurry * 0.52f) * state.scaleAnim, 0.0f, 0.96f);
                if (alphaF < 0.04f) continue;

                // Helical outward swirl trajectory
                float orbitSpeed = formTwo ? 0.145f : 0.095f;
                float angle = seed * 6.283f + age * orbitSpeed * ((i & 1) == 0 ? 1.0f : -0.82f) + phase * 3.8f;
                float maxR = (formTwo ? 1.05f : 0.68f) + flurry * (formTwo ? 0.50f : 0.36f);
                float radius = 0.18f + (float) Math.pow(phase, 0.72) * maxR;
                float px = MathHelper.cos(angle) * radius;
                float pz = MathHelper.sin(angle) * radius;
                float py = -0.06f + phase * (formTwo ? 0.72f : 0.50f) + MathHelper.sin(age * 0.22f + seed * 4.0f) * 0.14f;

                // Organic fluttering page tumble + paper wing-crease bend!
                float rotY = -angle + MathHelper.sin(age * 0.18f + seed * 3.0f) * 0.65f;
                float rotX = 0.35f + MathHelper.cos(age * 0.24f + seed * 2.1f) * 0.75f;
                float rotZ = MathHelper.sin(age * 0.28f + seed * 5.0f) * 0.65f;
                float bendRad = 0.20f + 0.34f * MathHelper.sin(age * 0.42f + seed * 7.0f);

                Quaternionf q = new Quaternionf().rotateY(rotY).rotateX(rotX).rotateZ(rotZ);

                float halfW = (formTwo ? 0.115f : 0.095f) * (0.72f + 0.38f * lifeAlpha);
                float halfH = halfW * 1.32f;

                // Subtle warm gold / ice-cyan tint alternating across pages
                int r, g, b;
                if (formTwo) {
                    if ((i % 3) == 0) { r = 255; g = 232; b = 152; }      // Star-Gold rune glow
                    else if ((i % 3) == 1) { r = 178; g = 232; b = 255; } // Sapphire-Cyan glow
                    else { r = 252; g = 248; b = 236; }                   // Pure parchment
                } else {
                    if ((i % 2) == 0) { r = 252; g = 246; b = 224; }
                    else { r = 196; g = 236; b = 255; }
                }
                int a = MathHelper.clamp(Math.round(alphaF * 255.0f), 0, 255);

                // Two hinged half-quads meeting at x = 0 so every detached page visibly bends & flutters in 3D!
                float wingX = halfW * MathHelper.cos(bendRad);
                float wingZ = halfW * MathHelper.sin(bendRad);

                Vector3f cTop = transformPt(q, 0.0f,  halfH, 0.0f, px, py, pz);
                Vector3f cBot = transformPt(q, 0.0f, -halfH, 0.0f, px, py, pz);
                Vector3f lTop = transformPt(q, -wingX,  halfH, wingZ, px, py, pz);
                Vector3f lBot = transformPt(q, -wingX, -halfH, wingZ, px, py, pz);
                Vector3f rTop = transformPt(q,  wingX,  halfH, wingZ, px, py, pz);
                Vector3f rBot = transformPt(q,  wingX, -halfH, wingZ, px, py, pz);

                // Left half-page (front + back for 100% double-sided crispness)
                emitDoubleSidedQuad(vc, entry, lBot, cBot, cTop, lTop, 0.12f, 0.50f, 0.06f, 0.94f, r, g, b, a);
                // Right half-page (front + back)
                emitDoubleSidedQuad(vc, entry, cBot, rBot, rTop, cTop, 0.50f, 0.88f, 0.06f, 0.94f, r, g, b, a);
            }
        });
    }

    private static Vector3f transformPt(Quaternionf q, float lx, float ly, float lz, float ox, float oy, float oz) {
        Vector3f v = new Vector3f(lx, ly, lz);
        q.transform(v);
        v.add(ox, oy, oz);
        return v;
    }

    private static void emitDoubleSidedQuad(VertexConsumer vc, MatrixStack.Entry entry,
                                            Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3,
                                            float u0, float u1, float v0, float v1,
                                            int r, int g, int b, int a) {
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        // Front face
        putVert(vc, entry, p0, u0, v1, r, g, b, a, light, 0f, 1f, 0f);
        putVert(vc, entry, p1, u1, v1, r, g, b, a, light, 0f, 1f, 0f);
        putVert(vc, entry, p2, u1, v0, r, g, b, a, light, 0f, 1f, 0f);
        putVert(vc, entry, p3, u0, v0, r, g, b, a, light, 0f, 1f, 0f);
        // Back face
        putVert(vc, entry, p3, u0, v0, r, g, b, a, light, 0f, -1f, 0f);
        putVert(vc, entry, p2, u1, v0, r, g, b, a, light, 0f, -1f, 0f);
        putVert(vc, entry, p1, u1, v1, r, g, b, a, light, 0f, -1f, 0f);
        putVert(vc, entry, p0, u0, v1, r, g, b, a, light, 0f, -1f, 0f);
    }

    private static void putVert(VertexConsumer vc, MatrixStack.Entry entry, Vector3f p,
                                float u, float v, int r, int g, int b, int a, int light,
                                float nx, float ny, float nz) {
        vc.vertex(entry, p.x, p.y, p.z)
            .color(r, g, b, a)
            .texture(u, v)
            .overlay(OverlayTexture.DEFAULT_UV)
            .light(light)
            .normal(entry, nx, ny, nz);
    }
}
