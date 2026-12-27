package xyz.apollodorus.elara.client.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.client.SkinManager;
import xyz.apollodorus.elara.client.anim.ElaraCurves;
import xyz.apollodorus.elara.client.anim.ElaraPoseBlender;
import xyz.apollodorus.elara.client.vfx.ElaraVfxEngine;
import xyz.apollodorus.elara.client.vfx.ElaraVfxTextures;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.List;

/** 1.20.1 BipedEntityRenderer for Elara (3D Volumetric VFX, Frozen Afterimage Ghosts, AraTrails &amp; cozy poses!). */
public class ElaraEntityRenderer extends BipedEntityRenderer<ElaraEntity, ElaraEntityModel> {
    private final ElaraEntityModel ghostModel;

    public ElaraEntityRenderer(EntityRendererFactory.Context ctx) {
        super(ctx, new ElaraEntityModel(ctx.getPart(ModEntityModelLayers.ELARA)), 0.5f);
        this.ghostModel = new ElaraEntityModel(ctx.getPart(ModEntityModelLayers.ELARA));
    }

    @Override
    public boolean shouldRender(ElaraEntity entity, Frustum frustum, double x, double y, double z) {
        if (super.shouldRender(entity, frustum, x, y, z)) return true;
        if (entity.squaredDistanceTo(x, y, z) <= 64.0 * 64.0) {
            return ElaraVfxEngine.hasActiveEffectsFor(entity.getId())
                || ElaraPoseBlender.hasActiveGhostsFor(entity.getId());
        }
        return false;
    }

    @Override
    public void render(ElaraEntity entity, float yaw, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider vertexConsumers, int light) {
        if (entity.isAnchoredPose()) {
            float ay = entity.getAnchorYaw();
            entity.setBodyYaw(ay);
            entity.prevBodyYaw = ay;
        }
        boolean formTwo = ElaraClient.FORCE_PREVIEW_FORM2 != null ? ElaraClient.FORCE_PREVIEW_FORM2 : entity.isFormTwo();
        boolean handsFree = !formTwo && (entity.isCuddleSleeping() || entity.isLapSitting()
            || entity.getIdlePosture() != ElaraEntity.POSTURE_NONE
            || isHandsFreeImmersionAnim(entity.getAnimId()));

        if (handsFree) {
            this.model.rightArmPose = BipedEntityModel.ArmPose.EMPTY;
            this.model.leftArmPose = BipedEntityModel.ArmPose.EMPTY;
        } else {
            this.model.rightArmPose = armPoseFor(entity, entity.getMainHandStack());
            this.model.leftArmPose = armPoseFor(entity, entity.getOffHandStack());
        }
        super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);

        if (ElaraClient.FORCE_PREVIEW_FORM2 != null) return;
        Vec3d lerped = entity.getLerpedPos(tickDelta);
        float bodyYawDeg = MathHelper.lerpAngleDegrees(tickDelta, entity.prevBodyYaw, entity.bodyYaw);
        ElaraPoseBlender.updateEntityTransform(entity.getId(), lerped.x, lerped.y, lerped.z, bodyYawDeg, formTwo);

        double spdSq = entity.getVelocity().lengthSquared();
        if (formTwo && (spdSq > 0.018 || entity.getAnimId() == ElaraEntity.ANIM_F2_WALTZ
                || entity.getAnimId() == ElaraEntity.ANIM_F2_DIMENSION_RIFT
                || entity.getAnimId() == ElaraEntity.ANIM_F2_PLUNGE_BREAKER)) {
            ElaraVfxEngine.recordTrailPoint(entity.getId(), 1, lerped.x, lerped.y + 0.95, lerped.z,
                ElaraVfxEngine.CYAN_GLOW, 0.42f, 0.36f);
            ElaraVfxEngine.recordTrailPoint(entity.getId(), 2, lerped.x, lerped.y + 0.45, lerped.z,
                ElaraVfxEngine.STAR_GOLD, 0.28f, 0.30f);
        }

        renderVolumetricVfx(entity.getId(), lerped, matrices, vertexConsumers);
        renderAfterimageGhosts(entity, lerped, matrices, vertexConsumers);
    }

    private void renderVolumetricVfx(int entityId, Vec3d origin, MatrixStack matrices, VertexConsumerProvider vcp) {
        if (!ElaraVfxEngine.hasActiveEffectsFor(entityId)) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        Vec3d cam = (mc != null && mc.gameRenderer != null && mc.gameRenderer.getCamera() != null)
            ? mc.gameRenderer.getCamera().getPos()
            : origin.add(0, 1.6, 0);
        MatrixStack.Entry entry = matrices.peek();
        int fullLight = LightmapTextureManager.MAX_LIGHT_COORDINATE;

        ElaraVfxEngine.renderForEntity(entityId, origin.x, origin.y, origin.z, cam.x, cam.y, cam.z,
            (texId, x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, r, g, b, a) -> {
                VertexConsumer vc = vcp.getBuffer(RenderLayer.getEntityTranslucentEmissive(ElaraVfxTextures.get(texId)));
                putVert(vc, entry, x0, y0, z0, u0, v0, r, g, b, a, fullLight);
                putVert(vc, entry, x1, y1, z1, u1, v1, r, g, b, a, fullLight);
                putVert(vc, entry, x2, y2, z2, u2, v2, r, g, b, a, fullLight);
                putVert(vc, entry, x3, y3, z3, u3, v3, r, g, b, a, fullLight);
            });
    }

    private void renderAfterimageGhosts(ElaraEntity entity, Vec3d origin, MatrixStack matrices, VertexConsumerProvider vcp) {
        List<ElaraPoseBlender.AfterimageGhost> ghosts = ElaraPoseBlender.getActiveGhostsFor(entity.getId());
        if (ghosts.isEmpty()) return;
        long now = System.nanoTime();
        Identifier tex = getTexture(entity);
        VertexConsumer vc = vcp.getBuffer(RenderLayer.getEntityTranslucentEmissive(tex));

        for (ElaraPoseBlender.AfterimageGhost g : ghosts) {
            float prog = g.progress(now);
            if (prog >= 1.0f) continue;
            float fade = 1.0f - ElaraCurves.eval(ElaraCurves.BlendOption.EXP_OUT, prog);
            float alphaF = MathHelper.clamp(fade * 0.65f, 0.0f, 0.68f);
            if (alphaF <= 0.025f) continue;
            float rF = ((g.tintRgb >> 16) & 0xFF) / 255.0f;
            float gF = ((g.tintRgb >> 8) & 0xFF) / 255.0f;
            float bF = (g.tintRgb & 0xFF) / 255.0f;

            this.ghostModel.applyFrozenGhostPose(g.pose);
            float expand = 0.9375f * (1.0f + prog * 0.08f);
            matrices.push();
            matrices.translate(g.worldX - origin.x, g.worldY - origin.y, g.worldZ - origin.z);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0f - g.bodyYawDeg));
            matrices.scale(-expand, -expand, expand);
            matrices.translate(0.0f, -1.501f, 0.0f);
            this.ghostModel.render(matrices, vc, LightmapTextureManager.MAX_LIGHT_COORDINATE, OverlayTexture.DEFAULT_UV, rF, gF, bF, alphaF);
            matrices.pop();
        }
    }

    private static void putVert(VertexConsumer vc, MatrixStack.Entry entry,
                                float x, float y, float z, float u, float v,
                                int r, int g, int b, int a, int light) {
        vc.vertex(entry.getPositionMatrix(), x, y, z)
            .color(r, g, b, a)
            .texture(u, v)
            .overlay(OverlayTexture.DEFAULT_UV)
            .light(light)
            .normal(entry.getNormalMatrix(), 0f, 1f, 0f)
            .next();
    }

    private static BipedEntityModel.ArmPose armPoseFor(ElaraEntity entity, ItemStack stack) {
        if (stack.isEmpty()) return BipedEntityModel.ArmPose.EMPTY;
        if (stack.isOf(Items.FISHING_ROD)) return BipedEntityModel.ArmPose.ITEM;
        if (stack.isOf(Items.BOW) || stack.isOf(Items.CROSSBOW)) {
            if (entity.isAttacking()) {
                return stack.isOf(Items.CROSSBOW) ? BipedEntityModel.ArmPose.CROSSBOW_HOLD : BipedEntityModel.ArmPose.BOW_AND_ARROW;
            }
        }
        return BipedEntityModel.ArmPose.ITEM;
    }

    private static boolean isHandsFreeImmersionAnim(int anim) {
        return anim == ElaraEntity.ANIM_IDLE_BOOK_READ || anim == ElaraEntity.ANIM_IDLE_READ_TURN
            || anim == ElaraEntity.ANIM_BED_EDGE_SIT || anim == ElaraEntity.ANIM_BED_EDGE_SIT_READ
            || anim == ElaraEntity.ANIM_BED_EDGE_SIT_POKE || anim == ElaraEntity.ANIM_DAY_NAP_TUCK
            || anim == ElaraEntity.ANIM_WARM_HANDS || anim == ElaraEntity.ANIM_WINDOW_GAZE
            || anim == ElaraEntity.ANIM_SMELL_FLOWER || anim == ElaraEntity.ANIM_BENCH_SWING
            || anim == ElaraEntity.ANIM_UNDERWATER_KISS || anim == ElaraEntity.ANIM_GOODNIGHT_KISS
            || anim == ElaraEntity.ANIM_SLEEP_CUDDLE || anim == ElaraEntity.ANIM_LAP_NESTLE
            || anim == ElaraEntity.ANIM_LAP_HEADPAT || anim == ElaraEntity.ANIM_LAP_TICKLE
            || anim == ElaraEntity.ANIM_GAZE_PULL_KISS || anim == ElaraEntity.ANIM_GAZE_HUG
            || anim == ElaraEntity.ANIM_GAZE_HEADPAT_ASK || anim == ElaraEntity.ANIM_HEADPAT_HAPPY
            || anim == ElaraEntity.ANIM_GAZE_WHISPER || anim == ElaraEntity.ANIM_BEHIND_HUG_SHY
            || (anim >= ElaraEntity.ANIM_IDLE_BUTTERFLY_PERCH && anim <= ElaraEntity.ANIM_IDLE_HUM_SWAY);
    }

    @Override
    protected void setupTransforms(ElaraEntity entity, MatrixStack matrices, float animationProgress, float bodyYaw, float tickDelta) {
        super.setupTransforms(entity, matrices, animationProgress, bodyYaw, tickDelta);
        boolean formTwo = ElaraClient.FORCE_PREVIEW_FORM2 != null ? ElaraClient.FORCE_PREVIEW_FORM2 : entity.isFormTwo();
        if (entity.isCuddleSleeping()) {
            matrices.translate(0.0f, 0.21f, -1.53f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
        } else if (entity.isLapSitting() && !formTwo) {
            matrices.translate(0.0f, -0.52f, 0.0f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-8.0f));
        } else if (entity.getIdlePosture() == ElaraEntity.POSTURE_BED_EDGE_SIT && !formTwo) {
            matrices.translate(0.0f, -0.62f, 0.0f);
        } else if (entity.getIdlePosture() == ElaraEntity.POSTURE_BENCH_SIT && !formTwo) {
            matrices.translate(0.0f, -0.60f, 0.0f);
        } else if (entity.getIdlePosture() == ElaraEntity.POSTURE_CROUCH_COZY && !formTwo) {
            matrices.translate(0.0f, -0.22f, 0.0f);
        } else if (entity.isSwimmingDive() && !formTwo && entity.getAnimId() != ElaraEntity.ANIM_UNDERWATER_KISS) {
            float spd = MathHelper.clamp(MathHelper.lerp(tickDelta, entity.prevClientSwimSpeed, entity.clientSwimSpeed), 0.0f, 1.0f);
            float pitch = MathHelper.lerp(tickDelta, entity.prevClientSwimPitch, entity.clientSwimPitch);
            float baseTilt = MathHelper.lerp(spd, -18.0f, -68.0f);
            float dynamicTilt = MathHelper.clamp(baseTilt + pitch * spd * 0.72f, -110.0f, -10.0f);
            matrices.translate(0.0f, MathHelper.lerp(spd, -0.05f, -0.28f), 0.0f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(dynamicTilt));
        }
    }

    @Override
    public Identifier getTexture(ElaraEntity entity) {
        boolean formTwo = ElaraClient.FORCE_PREVIEW_FORM2 != null ? ElaraClient.FORCE_PREVIEW_FORM2 : entity.isFormTwo();
        if (ElaraClient.FORCE_PREVIEW_FORM2 != null) {
            return formTwo ? ElaraClient.SKIN2 : ElaraClient.SKIN;
        }
        if (formTwo) {
            return SkinManager.resolveCachedTexture(entity.getSyncedSkinF2(), ElaraClient.SKIN2);
        }
        return SkinManager.resolveCachedTexture(entity.getSyncedSkinF1(), ElaraClient.SKIN);
    }
}
