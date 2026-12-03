package xyz.apollodorus.elara.client.render;

import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.feature.ArmorFeatureRenderer;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.EquipmentModelData;
import net.minecraft.entity.EntityPose;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Arm;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.client.ElaraClient;
import xyz.apollodorus.elara.entity.ElaraEntity;

/** Renders Elara with her customizable Form 1 &amp; Form 2 skins, worn armor, and choreographed animations. */
public class ElaraEntityRenderer
        extends BipedEntityRenderer<ElaraEntity, ElaraRenderState, ElaraEntityModel> {

    public ElaraEntityRenderer(EntityRendererFactory.Context ctx) {
        super(ctx, new ElaraEntityModel(ctx.getPart(ModEntityModelLayers.ELARA)), 0.5f);
        this.addFeature(new ArmorFeatureRenderer<>(
            this,
            EquipmentModelData.mapToEntityModel(EntityModelLayers.PLAYER_EQUIPMENT, ctx.getEntityModels(), ElaraEntityModel::new),
            ctx.getEquipmentRenderer()
        ));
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
        return state.formTwo ? ElaraClient.SKIN2 : ElaraClient.SKIN;
    }
}
