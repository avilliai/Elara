package xyz.apollodorus.elara.client.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.state.CameraRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EntityPose;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Arm;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.client.anim.ElaraCurves;
import xyz.apollodorus.elara.client.anim.ElaraPoseBlender;
import xyz.apollodorus.elara.client.vfx.ElaraVfxEngine;
import xyz.apollodorus.elara.client.vfx.ElaraVfxTextures;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders Elara with her customizable Form 1/2 skins, underwater diving, cozy poses,
 * Photon-inspired 3D volumetric VFX (slash ribbons, beams, astrolabes, butterflies, rifts, AraTrails),
 * and EntityStudio-inspired Frozen Skeletal Afterimage Ghosts!
 */
public class ElaraEntityRenderer
        extends BipedEntityRenderer<ElaraEntity, ElaraRenderState, ElaraEntityModel> {

    private final ElaraEntityModel ghostModel;

    public ElaraEntityRenderer(EntityRendererFactory.Context ctx) {
        super(ctx, new ElaraEntityModel(ctx.getPart(ModEntityModelLayers.ELARA)), 0.5f);
        this.ghostModel = new ElaraEntityModel(ctx.getPart(ModEntityModelLayers.ELARA)) {
            @Override
            public void setAngles(ElaraRenderState st) {
                if (st != null && st.ghostPose != null) {
                    applyFrozenGhostPose(st.ghostPose);
                }
            }
        };
    }

    @Override
    public ElaraRenderState createRenderState() {
        return new ElaraRenderState();
    }

    @Override
    public boolean shouldRender(ElaraEntity entity, Frustum frustum, double x, double y, double z) {
        if (super.shouldRender(entity, frustum, x, y, z)) return true;
        // Keep rendering 3D volumetric slash ribbons / beams / ghosts even if Elara herself steps slightly out of frustum!
        if (entity.squaredDistanceTo(x, y, z) <= 64.0 * 64.0) {
            return ElaraVfxEngine.hasActiveEffectsFor(entity.getId())
                || ElaraPoseBlender.hasActiveGhostsFor(entity.getId());
        }
        return false;
    }

    @Override
    public void updateRenderState(ElaraEntity entity, ElaraRenderState state, float tickDelta) {
        if (entity.isAnchoredPose()) {
            float ay = entity.getAnchorYaw();
            entity.setBodyYaw(ay);
            entity.lastBodyYaw = ay;
        }
        super.updateRenderState(entity, state, tickDelta);
        Boolean forced = ElaraClient.FORCE_PREVIEW_FORM2;
        state.entityId = forced != null ? -1 : entity.getId();
        state.formTwo = forced != null ? forced : entity.isFormTwo();
        state.animId = entity.getAnimId();
        state.animStartAge = entity.getAnimStartAge();
        state.animDuration = entity.getAnimDuration();
        state.animElapsedTicks = Math.max(0.0f, (entity.age + tickDelta) - entity.getAnimStartAge());
        state.starSigils = entity.getStarSigils();
        state.renderAge = entity.age + tickDelta;
        state.bodyYawDeg = MathHelper.lerpAngleDegrees(tickDelta, entity.lastBodyYaw, entity.bodyYaw);
        Vec3d lerped = entity.getLerpedPos(tickDelta);
        state.lerpedX = lerped.x;
        state.lerpedY = lerped.y;
        state.lerpedZ = lerped.z;
        state.sleeping = entity.getPose() == EntityPose.SLEEPING;
        state.cuddleSleeping = entity.isCuddleSleeping();
        state.cuddleSide = entity.getCuddleSide();
        state.lapSitting = entity.isLapSitting();
        state.idlePosture = entity.getIdlePosture();
        state.swimmingDive = entity.isSwimmingDive();
        state.swimPitch = MathHelper.lerp(tickDelta, entity.prevClientSwimPitch, entity.clientSwimPitch);
        state.swimSpeed = MathHelper.lerp(tickDelta, entity.prevClientSwimSpeed, entity.clientSwimSpeed);
        state.skinF1 = entity.getSyncedSkinF1();
        state.skinF2 = entity.getSyncedSkinF2();
        state.ghostPose = null;

        if (forced == null) {
            ElaraPoseBlender.updateEntityTransform(entity.getId(), lerped.x, lerped.y, lerped.z, state.bodyYawDeg, state.formTwo);
            // Record silky Photon-style AraMotionTrail ribbons during Form 2 flight glides or fast combat surges!
            double spdSq = entity.getVelocity().lengthSquared();
            if (state.formTwo && (spdSq > 0.018 || state.animId == ElaraEntity.ANIM_F2_WALTZ
                    || state.animId == ElaraEntity.ANIM_F2_DIMENSION_RIFT
                    || state.animId == ElaraEntity.ANIM_F2_PLUNGE_BREAKER)) {
                ElaraVfxEngine.recordTrailPoint(entity.getId(), 1, lerped.x, lerped.y + 0.95, lerped.z,
                    ElaraVfxEngine.CYAN_GLOW, 0.42f, 0.36f);
                ElaraVfxEngine.recordTrailPoint(entity.getId(), 2, lerped.x, lerped.y + 0.45, lerped.z,
                    ElaraVfxEngine.STAR_GOLD, 0.28f, 0.30f);
            }
        }

        // Purely visual hands-free polish: tuck away tools during reading, cozy home poses, hugs, kisses & showpiece idles!
        if (!state.formTwo && (state.cuddleSleeping || state.lapSitting
                || state.idlePosture != ElaraEntity.POSTURE_NONE
                || isHandsFreeImmersionAnim(state.animId))) {
            state.rightHandItemState.clear();
            state.leftHandItemState.clear();
            state.rightHandItem = ItemStack.EMPTY;
            state.leftHandItem = ItemStack.EMPTY;
            state.rightArmPose = BipedEntityModel.ArmPose.EMPTY;
            state.leftArmPose = BipedEntityModel.ArmPose.EMPTY;
        }
    }

    @Override
    public void render(ElaraRenderState state, MatrixStack matrices, OrderedRenderCommandQueue queue, CameraRenderState cameraState) {
        super.render(state, matrices, queue, cameraState);
        if (state.entityId <= 0 || ElaraClient.FORCE_PREVIEW_FORM2 != null) return;

        renderVolumetricVfx(state, matrices, queue);
        renderAfterimageGhosts(state, matrices, queue);
    }

    private record QueuedQuad(
        float x0, float y0, float z0, float u0, float v0,
        float x1, float y1, float z1, float u1, float v1,
        float x2, float y2, float z2, float u2, float v2,
        float x3, float y3, float z3, float u3, float v3,
        int r, int g, int b, int a
    ) {}

    @SuppressWarnings("unchecked")
    private void renderVolumetricVfx(ElaraRenderState state, MatrixStack matrices, OrderedRenderCommandQueue queue) {
        if (!ElaraVfxEngine.hasActiveEffectsFor(state.entityId)) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        Vec3d cam = (mc != null && mc.gameRenderer != null && mc.gameRenderer.getCamera() != null)
            ? mc.gameRenderer.getCamera().getCameraPos()
            : new Vec3d(state.lerpedX, state.lerpedY + 1.6, state.lerpedZ);

        List<QueuedQuad>[] buckets = new List[ElaraVfxTextures.COUNT];
        ElaraVfxEngine.renderForEntity(state.entityId, state.lerpedX, state.lerpedY, state.lerpedZ,
            cam.x, cam.y, cam.z,
            (texId, x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, r, g, b, a) -> {
                if (texId < 0 || texId >= buckets.length) return;
                List<QueuedQuad> list = buckets[texId];
                if (list == null) { list = new ArrayList<>(24); buckets[texId] = list; }
                list.add(new QueuedQuad(x0, y0, z0, u0, v0, x1, y1, z1, u1, v1, x2, y2, z2, u2, v2, x3, y3, z3, u3, v3, r, g, b, a));
            });

        for (int texId = 0; texId < buckets.length; texId++) {
            List<QueuedQuad> quads = buckets[texId];
            if (quads == null || quads.isEmpty()) continue;
            final List<QueuedQuad> batch = quads;
            queue.submitCustom(matrices, RenderLayers.entityTranslucentEmissive(ElaraVfxTextures.get(texId)), (entry, vc) -> {
                int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
                for (QueuedQuad q : batch) {
                    putVert(vc, entry, q.x0, q.y0, q.z0, q.u0, q.v0, q.r, q.g, q.b, q.a, light);
                    putVert(vc, entry, q.x1, q.y1, q.z1, q.u1, q.v1, q.r, q.g, q.b, q.a, light);
                    putVert(vc, entry, q.x2, q.y2, q.z2, q.u2, q.v2, q.r, q.g, q.b, q.a, light);
                    putVert(vc, entry, q.x3, q.y3, q.z3, q.u3, q.v3, q.r, q.g, q.b, q.a, light);
                }
            });
        }
    }

    private void renderAfterimageGhosts(ElaraRenderState state, MatrixStack matrices, OrderedRenderCommandQueue queue) {
        List<ElaraPoseBlender.AfterimageGhost> ghosts = ElaraPoseBlender.getActiveGhostsFor(state.entityId);
        if (ghosts.isEmpty()) return;
        long now = System.nanoTime();
        Identifier tex = getTexture(state);

        for (ElaraPoseBlender.AfterimageGhost g : ghosts) {
            float prog = g.progress(now);
            if (prog >= 1.0f) continue;
            float fade = 1.0f - ElaraCurves.eval(ElaraCurves.BlendOption.EXP_OUT, prog);
            int alpha = MathHelper.clamp(Math.round(fade * 165.0f), 0, 175);
            if (alpha <= 6) continue;
            int tint = (alpha << 24) | (g.tintRgb & 0xFFFFFF);

            ElaraRenderState ghostState = new ElaraRenderState();
            ghostState.ghostPose = g.pose;
            ghostState.light = LightmapTextureManager.MAX_LIGHT_COORDINATE;

            float expand = 0.9375f * (1.0f + prog * 0.08f);
            matrices.push();
            matrices.translate(g.worldX - state.lerpedX, g.worldY - state.lerpedY, g.worldZ - state.lerpedZ);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0f - g.bodyYawDeg));
            matrices.scale(-expand, -expand, expand);
            matrices.translate(0.0f, -1.501f, 0.0f);
            queue.submitModel(
                this.ghostModel,
                ghostState,
                matrices,
                RenderLayers.entityTranslucentEmissive(tex),
                LightmapTextureManager.MAX_LIGHT_COORDINATE,
                OverlayTexture.DEFAULT_UV,
                tint,
                null,
                0,
                null
            );
            matrices.pop();
        }
    }

    private static void putVert(VertexConsumer vc, MatrixStack.Entry entry,
                                float x, float y, float z, float u, float v,
                                int r, int g, int b, int a, int light) {
        vc.vertex(entry, x, y, z)
            .color(r, g, b, a)
            .texture(u, v)
            .overlay(OverlayTexture.DEFAULT_UV)
            .light(light)
            .normal(entry, 0f, 1f, 0f);
    }

    private static boolean isHandsFreeImmersionAnim(int anim) {
        return anim == ElaraEntity.ANIM_IDLE_BOOK_READ
            || anim == ElaraEntity.ANIM_IDLE_READ_TURN
            || anim == ElaraEntity.ANIM_BED_EDGE_SIT
            || anim == ElaraEntity.ANIM_BED_EDGE_SIT_READ
            || anim == ElaraEntity.ANIM_BED_EDGE_SIT_POKE
            || anim == ElaraEntity.ANIM_DAY_NAP_TUCK
            || anim == ElaraEntity.ANIM_WARM_HANDS
            || anim == ElaraEntity.ANIM_WINDOW_GAZE
            || anim == ElaraEntity.ANIM_SMELL_FLOWER
            || anim == ElaraEntity.ANIM_BENCH_SWING
            || anim == ElaraEntity.ANIM_UNDERWATER_KISS
            || anim == ElaraEntity.ANIM_GOODNIGHT_KISS
            || anim == ElaraEntity.ANIM_SLEEP_CUDDLE
            || anim == ElaraEntity.ANIM_LAP_NESTLE
            || anim == ElaraEntity.ANIM_LAP_HEADPAT
            || anim == ElaraEntity.ANIM_LAP_TICKLE
            || anim == ElaraEntity.ANIM_GAZE_PULL_KISS
            || anim == ElaraEntity.ANIM_GAZE_HUG
            || anim == ElaraEntity.ANIM_GAZE_HEADPAT_ASK
            || anim == ElaraEntity.ANIM_HEADPAT_HAPPY
            || anim == ElaraEntity.ANIM_GAZE_WHISPER
            || anim == ElaraEntity.ANIM_BEHIND_HUG_SHY
            || (anim >= ElaraEntity.ANIM_IDLE_BUTTERFLY_PERCH && anim <= ElaraEntity.ANIM_IDLE_HUM_SWAY);
    }

    @Override
    protected void setupTransforms(ElaraRenderState state, MatrixStack matrices, float bodyYaw, float baseHeight) {
        super.setupTransforms(state, matrices, bodyYaw, baseHeight);
        if (state.cuddleSleeping) {
            matrices.translate(0.0f, 0.21f, -1.53f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
        } else if (state.lapSitting && !state.formTwo) {
            matrices.translate(0.0f, -0.52f, 0.0f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-8.0f));
        } else if (state.idlePosture == ElaraEntity.POSTURE_BED_EDGE_SIT && !state.formTwo) {
            matrices.translate(0.0f, -0.62f, 0.0f);
        } else if (state.idlePosture == ElaraEntity.POSTURE_BENCH_SIT && !state.formTwo) {
            matrices.translate(0.0f, -0.60f, 0.0f);
        } else if (state.idlePosture == ElaraEntity.POSTURE_CROUCH_COZY && !state.formTwo) {
            matrices.translate(0.0f, -0.22f, 0.0f);
        } else if (state.swimmingDive && !state.formTwo && state.animId != ElaraEntity.ANIM_UNDERWATER_KISS) {
            float spd = MathHelper.clamp(state.swimSpeed, 0.0f, 1.0f);
            float baseTilt = MathHelper.lerp(spd, -18.0f, -68.0f);
            float dynamicTilt = MathHelper.clamp(baseTilt + state.swimPitch * spd * 0.72f, -110.0f, -10.0f);
            matrices.translate(0.0f, MathHelper.lerp(spd, -0.05f, -0.28f), 0.0f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(dynamicTilt));
        }
    }

    @Override
    protected BipedEntityModel.ArmPose getArmPose(ElaraEntity entity, Arm arm) {
        ItemStack stack = entity.getStackInArm(arm);
        if (!stack.isEmpty()) {
            if (stack.isOf(Items.FISHING_ROD)) return BipedEntityModel.ArmPose.ITEM;
            if (stack.isOf(Items.BOW) || stack.isOf(Items.CROSSBOW)) {
                if (entity.isAttacking()) {
                    return stack.isOf(Items.CROSSBOW) ? BipedEntityModel.ArmPose.CROSSBOW_HOLD : BipedEntityModel.ArmPose.BOW_AND_ARROW;
                }
            }
        }
        return super.getArmPose(entity, arm);
    }

    @Override
    public Identifier getTexture(ElaraRenderState state) {
        if (ElaraClient.FORCE_PREVIEW_FORM2 != null) {
            return state.formTwo ? ElaraClient.SKIN2 : ElaraClient.SKIN;
        }
        if (state.formTwo) {
            return xyz.apollodorus.elara.client.SkinManager.resolveCachedTexture(state.skinF2, ElaraClient.SKIN2);
        }
        return xyz.apollodorus.elara.client.SkinManager.resolveCachedTexture(state.skinF1, ElaraClient.SKIN);
    }
}
