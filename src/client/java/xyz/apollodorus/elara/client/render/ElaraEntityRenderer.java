package xyz.apollodorus.elara.client.render;

import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EntityPose;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Arm;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.entity.ElaraEntity;

/** Renders Elara with her customizable Form 1/2 skins, Form 1 Floating Grimoire, underwater diving, and bedside cuddle poses. */
public class ElaraEntityRenderer
        extends BipedEntityRenderer<ElaraEntity, ElaraRenderState, ElaraEntityModel> {

    public ElaraEntityRenderer(EntityRendererFactory.Context ctx) {
        super(ctx, new ElaraEntityModel(ctx.getPart(ModEntityModelLayers.ELARA)), 0.5f);
        // Grimoire is now a true independent spring-physics summon entity (ArcaneGrimoireEntity), never glued to her shoulder!
    }

    @Override
    public ElaraRenderState createRenderState() {
        return new ElaraRenderState();
    }

    @Override
    public void updateRenderState(ElaraEntity entity, ElaraRenderState state, float tickDelta) {
        super.updateRenderState(entity, state, tickDelta);
        Boolean forced = ElaraClient.FORCE_PREVIEW_FORM2;
        state.formTwo = forced != null ? forced : entity.isFormTwo();
        state.animId = entity.getAnimId();
        state.animDuration = entity.getAnimDuration();
        state.animElapsedTicks = Math.max(0.0f, (entity.age + tickDelta) - entity.getAnimStartAge());
        state.starSigils = entity.getStarSigils();
        state.renderAge = entity.age + tickDelta;
        state.sleeping = entity.getPose() == EntityPose.SLEEPING;
        state.cuddleSleeping = entity.isCuddleSleeping();
        state.cuddleSide = entity.getCuddleSide();
        state.lapSitting = entity.isLapSitting();
        state.idlePosture = entity.getIdlePosture();
        state.swimmingDive = entity.isSwimmingDive();
        state.swimPitch = net.minecraft.util.math.MathHelper.lerp(tickDelta, entity.prevClientSwimPitch, entity.clientSwimPitch);
        state.swimSpeed = net.minecraft.util.math.MathHelper.lerp(tickDelta, entity.prevClientSwimSpeed, entity.clientSwimSpeed);
        state.skinF1 = entity.getSyncedSkinF1();
        state.skinF2 = entity.getSyncedSkinF2();

        // Purely visual hands-free polish: tuck away pickaxes/crossbows/weapons during book reading, bed sitting,
        // napping, lap cuddles, hugs, kisses & cozy home moments so tools never poke through her book or face!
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
    protected void setupTransforms(ElaraRenderState state, MatrixStack matrices, float bodyYaw, float baseHeight) {
        super.setupTransforms(state, matrices, bodyYaw, baseHeight);
        if (state.cuddleSleeping) {
            // Peaceful curled side-lying sleeping pose mathematically verified ON TOP of 0.5625 mattress (ZERO bed/wall clipping!):
            // Entity Y = bedY + 0.5625; minY = 0.5745 > 0.5625; head Z <= +0.50, curled feet Z >= -1.50 (100% inside 2-block bed!).
            matrices.translate(0.0f, 0.43f, -1.59f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(state.cuddleSide * 32.0f));
        } else if (state.lapSitting && !state.formTwo) {
            // Cozy seated/nestled posture tucked warmly in the player's lap!
            matrices.translate(0.0f, -0.52f, 0.0f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-8.0f));
        } else if (state.idlePosture == ElaraEntity.POSTURE_BED_DUCK_SIT && !state.formTwo) {
            // Adorable W-sit / 鸭子坐 mathematically verified flush on top of 0.5625 mattress (minY = 0.5694 > 0.5625, ZERO clipping or floating!)
            matrices.translate(0.0f, -0.50f, 0.0f);
        } else if (state.idlePosture == ElaraEntity.POSTURE_BENCH_SIT && !state.formTwo) {
            // Cozy seated pose on wooden stairs / benches swinging her legs!
            matrices.translate(0.0f, -0.38f, 0.0f);
        } else if (state.idlePosture == ElaraEntity.POSTURE_CROUCH_COZY && !state.formTwo) {
            // Gentle cute crouch beside a fireplace/campfire or smelling a flower!
            matrices.translate(0.0f, -0.22f, 0.0f);
        } else if (state.swimmingDive && !state.formTwo && state.animId != ElaraEntity.ANIM_UNDERWATER_KISS) {
            // Dynamic free 3D underwater diving posture: glides smoothly along real 3D dive/climb pitch,
            // easing gently upright into buoyant mermaid hover when slowing down!
            float spd = net.minecraft.util.math.MathHelper.clamp(state.swimSpeed, 0.0f, 1.0f);
            float baseTilt = net.minecraft.util.math.MathHelper.lerp(spd, -18.0f, -68.0f);
            float dynamicTilt = net.minecraft.util.math.MathHelper.clamp(baseTilt + state.swimPitch * spd * 0.72f, -110.0f, -10.0f);
            matrices.translate(0.0f, net.minecraft.util.math.MathHelper.lerp(spd, -0.05f, -0.28f), 0.0f);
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
