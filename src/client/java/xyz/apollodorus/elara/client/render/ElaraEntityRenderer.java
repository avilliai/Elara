package xyz.apollodorus.elara.client.render;

import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.entity.EntityPose;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Arm;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.entity.ElaraEntity;

/** Renders Elara with her customizable Form 1 &amp; Form 2 skins and choreographed animations (armor stats apply without hiding her skin). */
public class ElaraEntityRenderer
        extends BipedEntityRenderer<ElaraEntity, ElaraRenderState, ElaraEntityModel> {

    public ElaraEntityRenderer(EntityRendererFactory.Context ctx) {
        super(ctx, new ElaraEntityModel(ctx.getPart(ModEntityModelLayers.ELARA)), 0.5f);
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
        state.skinF1 = entity.getSyncedSkinF1();
        state.skinF2 = entity.getSyncedSkinF2();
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
