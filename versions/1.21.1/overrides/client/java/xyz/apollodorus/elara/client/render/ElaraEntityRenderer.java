package xyz.apollodorus.elara.client.render;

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
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.client.SkinManager;
import xyz.apollodorus.elara.entity.ElaraEntity;

/** 1.21.1 BipedEntityRenderer for Elara (invisible worn armor preserved, full cozy/dive/cuddle transforms!). */
public class ElaraEntityRenderer extends BipedEntityRenderer<ElaraEntity, ElaraEntityModel> {
    public ElaraEntityRenderer(EntityRendererFactory.Context ctx) {
        super(ctx, new ElaraEntityModel(ctx.getPart(ModEntityModelLayers.ELARA)), 0.5f);
    }

    @Override
    public void render(ElaraEntity entity, float yaw, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider vertexConsumers, int light) {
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
        return anim == ElaraEntity.ANIM_IDLE_BOOK_READ
            || anim == ElaraEntity.ANIM_IDLE_READ_TURN
            || anim == ElaraEntity.ANIM_BED_DUCK_SIT
            || anim == ElaraEntity.ANIM_BED_DUCK_SIT_READ
            || anim == ElaraEntity.ANIM_BED_DUCK_SIT_POKE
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
            || anim == ElaraEntity.ANIM_BEHIND_HUG_SHY;
    }

    @Override
    protected void setupTransforms(ElaraEntity entity, MatrixStack matrices, float animationProgress, float bodyYaw, float tickDelta, float scale) {
        super.setupTransforms(entity, matrices, animationProgress, bodyYaw, tickDelta, scale);
        boolean formTwo = ElaraClient.FORCE_PREVIEW_FORM2 != null ? ElaraClient.FORCE_PREVIEW_FORM2 : entity.isFormTwo();
        if (entity.isCuddleSleeping()) {
            matrices.translate(0.0f, 0.43f, -1.59f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(entity.getCuddleSide() * 32.0f));
        } else if (entity.isLapSitting() && !formTwo) {
            matrices.translate(0.0f, -0.52f, 0.0f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-8.0f));
        } else if (entity.getIdlePosture() == ElaraEntity.POSTURE_BED_DUCK_SIT && !formTwo) {
            matrices.translate(0.0f, -0.50f, 0.0f);
        } else if (entity.getIdlePosture() == ElaraEntity.POSTURE_BENCH_SIT && !formTwo) {
            matrices.translate(0.0f, -0.38f, 0.0f);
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
