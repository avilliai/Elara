package xyz.apollodorus.elara.client.render;

import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.BookModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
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

/** 1.20.1 renderer for Elara's independent spring-physics floating Grimoire with glowing runes and fluttering 3D pages. */
public class ArcaneGrimoireEntityRenderer extends EntityRenderer<ArcaneGrimoireEntity> {
    private static final Identifier F1_TEX      = new Identifier(ElaraMod.MOD_ID, "textures/entity/elara_grimoire.png");
    private static final Identifier F1_GLOW_TEX = new Identifier(ElaraMod.MOD_ID, "textures/entity/elara_grimoire_glow.png");
    private static final Identifier F2_TEX      = new Identifier(ElaraMod.MOD_ID, "textures/entity/elara_grimoire_f2.png");
    private static final Identifier F2_GLOW_TEX = new Identifier(ElaraMod.MOD_ID, "textures/entity/elara_grimoire_f2_glow.png");
    private static final Identifier PAGE_TEX    = new Identifier(ElaraMod.MOD_ID, "textures/entity/elara_grimoire_page.png");

    private final BookModel bookModel;

    public ArcaneGrimoireEntityRenderer(EntityRendererFactory.Context ctx) {
        super(ctx);
        this.shadowRadius = 0.0f;
        this.bookModel = new BookModel(ctx.getPart(EntityModelLayers.BOOK));
    }

    @Override
    public Identifier getTexture(ArcaneGrimoireEntity entity) {
        return entity.isFormTwo() ? F2_TEX : F1_TEX;
    }

    @Override
    public void render(ArcaneGrimoireEntity entity, float yaw, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider vcp, int light) {
        float scaleAnim = MathHelper.lerp(tickDelta, entity.prevScaleAnim, entity.scaleAnim);
        if (scaleAnim <= 0.02f) return;

        boolean formTwo = entity.isFormTwo();
        int slotIndex = entity.getSlotIndex();
        float age = entity.age + tickDelta;
        float pageAngle = MathHelper.lerp(tickDelta, entity.prevPageAngle, entity.pageAngle);
        float openness = MathHelper.lerp(tickDelta, entity.prevOpenness, entity.openness);
        float flurry = MathHelper.lerp(tickDelta, entity.prevFlurryVisual, entity.flurryVisual);
        int ownerId = entity.getOwnerEntityId();
        if (ownerId > 0 && scaleAnim > 0.25f && (formTwo || flurry > 0.22f)) {
            Vec3d gp = entity.getLerpedPos(tickDelta);
            int col = formTwo
                ? ((slotIndex & 1) == 0 ? ElaraVfxEngine.STAR_GOLD : ElaraVfxEngine.CYAN_GLOW)
                : ElaraVfxEngine.ICE_BLUE;
            ElaraVfxEngine.recordTrailPoint(ownerId, 100 + slotIndex, gp.x, gp.y + 0.24, gp.z,
                col, formTwo ? 0.24f : 0.18f, formTwo ? 0.34f : 0.26f);
        }

        float dyaw = entity.bookYawRad - entity.prevBookYawRad;
        while (dyaw >= (float) Math.PI) dyaw -= (float) (Math.PI * 2.0);
        while (dyaw < -(float) Math.PI) dyaw += (float) (Math.PI * 2.0);
        float bookYawRad = entity.prevBookYawRad + dyaw * tickDelta;
        float bookPitchDeg = MathHelper.lerp(tickDelta, entity.prevBookPitchDeg, entity.bookPitchDeg);
        float bankRollDeg = MathHelper.lerp(tickDelta, entity.prevBankRollDeg, entity.bankRollDeg);
        float hoverBob = MathHelper.sin(age * 0.11f + slotIndex * 1.7f) * 0.045f;

        matrices.push();
        matrices.translate(0.0f, 0.22f + hoverBob, 0.0f);

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Y.rotation(-bookYawRad));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(80.0f - bookPitchDeg * 0.45f));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(bankRollDeg));
        matrices.scale(scaleAnim, scaleAnim, scaleAnim);

        float flipL = MathHelper.clamp(MathHelper.fractionalPart(pageAngle + 0.25f) * 1.6f - 0.3f, 0.0f, 1.0f);
        float flipR = MathHelper.clamp(MathHelper.fractionalPart(pageAngle + 0.75f) * 1.6f - 0.3f, 0.0f, 1.0f);
        this.bookModel.setPageAngles(age, flipL, flipR, openness);

        Identifier bodyTex = formTwo ? F2_TEX : F1_TEX;
        Identifier glowTex = formTwo ? F2_GLOW_TEX : F1_GLOW_TEX;

        VertexConsumer bodyVc = vcp.getBuffer(RenderLayer.getEntityCutoutNoCull(bodyTex));
        this.bookModel.renderBook(matrices, bodyVc, light, OverlayTexture.DEFAULT_UV, 1.0f, 1.0f, 1.0f, 1.0f);

        float glowAlpha = MathHelper.clamp((formTwo ? 0.96f : 0.75f) * Math.min(1.0f, 0.55f + flurry * 0.6f), 0.43f, 1.0f);
        VertexConsumer glowVc = vcp.getBuffer(RenderLayer.getEntityTranslucentEmissive(glowTex));
        this.bookModel.renderBook(matrices, glowVc, LightmapTextureManager.MAX_LIGHT_COORDINATE, OverlayTexture.DEFAULT_UV, 1.0f, 1.0f, 1.0f, glowAlpha);
        matrices.pop();

        if (flurry > 0.05f && openness > 0.25f) {
            renderFlutteringPages(formTwo, slotIndex, age, scaleAnim, flurry, matrices, vcp);
        }
        matrices.pop();
    }

    private void renderFlutteringPages(boolean formTwo, int slot, float age, float scaleAnim, float flurry,
                                       MatrixStack matrices, VertexConsumerProvider vcp) {
        int pageCount = MathHelper.clamp(Math.round((formTwo ? 4.0f : 2.0f) + flurry * (formTwo ? 8.0f : 6.0f)), 2, 12);
        float cycleTicks = formTwo ? 34.0f : 44.0f;
        VertexConsumer vc = vcp.getBuffer(RenderLayer.getEntityTranslucentEmissive(PAGE_TEX));
        MatrixStack.Entry entry = matrices.peek();

        for (int i = 0; i < pageCount; i++) {
            float seed = i * 1.6180339f + slot * 2.71828f;
            float phase = ((age / cycleTicks) + (i / (float) pageCount)) % 1.0f;
            float lifeAlpha = MathHelper.sin(phase * (float) Math.PI);
            float alphaF = MathHelper.clamp(lifeAlpha * (0.48f + flurry * 0.52f) * scaleAnim, 0.0f, 0.96f);
            if (alphaF < 0.04f) continue;

            float orbitSpeed = formTwo ? 0.145f : 0.095f;
            float angle = seed * 6.283f + age * orbitSpeed * ((i & 1) == 0 ? 1.0f : -0.82f) + phase * 3.8f;
            float maxR = (formTwo ? 1.05f : 0.68f) + flurry * (formTwo ? 0.50f : 0.36f);
            float radius = 0.18f + (float) Math.pow(phase, 0.72) * maxR;
            float px = MathHelper.cos(angle) * radius;
            float pz = MathHelper.sin(angle) * radius;
            float py = -0.06f + phase * (formTwo ? 0.72f : 0.50f) + MathHelper.sin(age * 0.22f + seed * 4.0f) * 0.14f;

            float rotY = -angle + MathHelper.sin(age * 0.18f + seed * 3.0f) * 0.65f;
            float rotX = 0.35f + MathHelper.cos(age * 0.24f + seed * 2.1f) * 0.75f;
            float rotZ = MathHelper.sin(age * 0.28f + seed * 5.0f) * 0.65f;
            float bendRad = 0.20f + 0.34f * MathHelper.sin(age * 0.42f + seed * 7.0f);

            Quaternionf q = new Quaternionf().rotateY(rotY).rotateX(rotX).rotateZ(rotZ);
            float halfW = (formTwo ? 0.115f : 0.095f) * (0.72f + 0.38f * lifeAlpha);
            float halfH = halfW * 1.32f;

            int r, g, b;
            if (formTwo) {
                if ((i % 3) == 0) { r = 255; g = 232; b = 152; }
                else if ((i % 3) == 1) { r = 178; g = 232; b = 255; }
                else { r = 252; g = 248; b = 236; }
            } else {
                if ((i % 2) == 0) { r = 252; g = 246; b = 224; }
                else { r = 196; g = 236; b = 255; }
            }
            int a = MathHelper.clamp(Math.round(alphaF * 255.0f), 0, 255);

            float wingX = halfW * MathHelper.cos(bendRad);
            float wingZ = halfW * MathHelper.sin(bendRad);
            Vector3f cTop = transformPt(q, 0.0f,  halfH, 0.0f, px, py, pz);
            Vector3f cBot = transformPt(q, 0.0f, -halfH, 0.0f, px, py, pz);
            Vector3f lTop = transformPt(q, -wingX,  halfH, wingZ, px, py, pz);
            Vector3f lBot = transformPt(q, -wingX, -halfH, wingZ, px, py, pz);
            Vector3f rTop = transformPt(q,  wingX,  halfH, wingZ, px, py, pz);
            Vector3f rBot = transformPt(q,  wingX, -halfH, wingZ, px, py, pz);

            emitDoubleSidedQuad(vc, entry, lBot, cBot, cTop, lTop, 0.12f, 0.50f, 0.06f, 0.94f, r, g, b, a);
            emitDoubleSidedQuad(vc, entry, cBot, rBot, rTop, cTop, 0.50f, 0.88f, 0.06f, 0.94f, r, g, b, a);
        }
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
        putVert(vc, entry, p0, u0, v1, r, g, b, a, light, 0f, 1f, 0f);
        putVert(vc, entry, p1, u1, v1, r, g, b, a, light, 0f, 1f, 0f);
        putVert(vc, entry, p2, u1, v0, r, g, b, a, light, 0f, 1f, 0f);
        putVert(vc, entry, p3, u0, v0, r, g, b, a, light, 0f, 1f, 0f);
        putVert(vc, entry, p3, u0, v0, r, g, b, a, light, 0f, -1f, 0f);
        putVert(vc, entry, p2, u1, v0, r, g, b, a, light, 0f, -1f, 0f);
        putVert(vc, entry, p1, u1, v1, r, g, b, a, light, 0f, -1f, 0f);
        putVert(vc, entry, p0, u0, v1, r, g, b, a, light, 0f, -1f, 0f);
    }

    private static void putVert(VertexConsumer vc, MatrixStack.Entry entry, Vector3f p,
                                float u, float v, int r, int g, int b, int a, int light,
                                float nx, float ny, float nz) {
        vc.vertex(entry.getPositionMatrix(), p.x, p.y, p.z)
            .color(r, g, b, a)
            .texture(u, v)
            .overlay(OverlayTexture.DEFAULT_UV)
            .light(light)
            .normal(entry.getNormalMatrix(), nx, ny, nz)
            .next();
    }
}
