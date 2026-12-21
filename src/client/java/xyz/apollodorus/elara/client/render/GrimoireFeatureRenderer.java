package xyz.apollodorus.elara.client.render;

import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.BookModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.ElaraEntity;

/**
 * Form 1 Signature Floating Arcane Grimoire:
 * Renders an articulated 3D floating spellbook right beside Elara in Form 1!
 * <ul>
 *   <li><b>Idle / Exploring</b>: gently bobs &amp; hovers beside her right shoulder, softly half-open with slow page breathing.</li>
 *   <li><b>Form 1 Combat Casting</b>: glides forward &amp; snaps wide open facing the target, pages flipping briskly with
 *       a fullbright glowing cyan-gold rune layer!</li>
 *   <li><b>Idle Book Reading</b> ({@code ANIM_IDLE_BOOK_READ}): glides right in front of her hands while she flips a page!</li>
 *   <li><b>Form 2 / Sleeping / Kissing / Hand-Holding</b>: gracefully tucks away so it never clips during intimate scenes or Form 2!</li>
 * </ul>
 */
public class GrimoireFeatureRenderer extends FeatureRenderer<ElaraRenderState, ElaraEntityModel> {
    private static final Identifier GRIMOIRE_TEX      = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara_grimoire.png");
    private static final Identifier GRIMOIRE_GLOW_TEX = Identifier.of(ElaraMod.MOD_ID, "textures/entity/elara_grimoire_glow.png");

    private final BookModel bookModel;

    public GrimoireFeatureRenderer(FeatureRendererContext<ElaraRenderState, ElaraEntityModel> context,
                                   EntityRendererFactory.Context rendererCtx) {
        super(context);
        this.bookModel = new BookModel(rendererCtx.getPart(EntityModelLayers.BOOK));
    }

    @Override
    public void render(MatrixStack matrices, OrderedRenderCommandQueue queue, int light,
                       ElaraRenderState state, float limbAngle, float limbDistance) {
        if (state.formTwo || state.sleeping || state.cuddleSleeping) return;
        // Tuck away gracefully during close-up intimate animations so it never clips into faces or hands!
        if (isIntimateAnim(state.animId)) return;

        float age = state.renderAge;
        boolean casting = isForm1CastingAnim(state.animId);
        boolean reading = state.animId == ElaraEntity.ANIM_IDLE_BOOK_READ;

        // Smooth floating orbit beside her right shoulder/waist, gliding forward when casting or reading
        float bob = MathHelper.sin(age * 0.095f) * 0.075f;
        float sway = MathHelper.cos(age * 0.065f) * 0.045f;

        float tx, ty, tz;
        float rotYDeg, rotZDeg, rotXDeg;
        float openness;
        float flipL, flipR;

        if (reading) {
            tx = -0.14f;
            ty = 0.28f + bob * 0.5f;
            tz = -0.52f;
            rotYDeg = -12.0f + MathHelper.sin(age * 0.08f) * 6.0f;
            rotZDeg = -18.0f;
            rotXDeg = 28.0f;
            openness = 0.92f;
            float turn = (age * 0.045f) % 1.0f;
            flipL = MathHelper.clamp(turn * 1.4f, 0.05f, 0.95f);
            flipR = MathHelper.clamp((1.0f - turn) * 1.2f, 0.05f, 0.95f);
        } else if (casting) {
            float pulse = MathHelper.sin(age * 0.55f);
            tx = -0.44f;
            ty = 0.10f + bob * 0.6f;
            tz = -0.58f;
            rotYDeg = -78.0f + pulse * 8.0f;
            rotZDeg = -62.0f + pulse * 5.0f;
            rotXDeg = 12.0f;
            openness = 1.08f;
            float turn = (age * 0.22f) % 1.0f;
            flipL = MathHelper.clamp(0.15f + 0.75f * MathHelper.sin(turn * (float) Math.PI), 0.05f, 0.95f);
            flipR = MathHelper.clamp(0.85f - 0.70f * MathHelper.sin(turn * (float) Math.PI), 0.05f, 0.95f);
        } else {
            // Poised magical hover at right shoulder-side
            tx = -0.64f + sway;
            ty = 0.14f + bob;
            tz = -0.10f + MathHelper.sin(age * 0.07f) * 0.05f;
            rotYDeg = -68.0f + MathHelper.sin(age * 0.055f) * 14.0f;
            rotZDeg = -58.0f + MathHelper.cos(age * 0.06f) * 7.0f;
            rotXDeg = 8.0f;
            openness = 0.62f + MathHelper.sin(age * 0.075f) * 0.14f;
            flipL = 0.18f + 0.08f * MathHelper.sin(age * 0.09f);
            flipR = 0.82f - 0.08f * MathHelper.sin(age * 0.09f);
        }

        BookModel.BookModelState bookState = new BookModel.BookModelState(0.0f, flipL, flipR, openness);

        matrices.push();
        matrices.translate(tx, ty, tz);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(rotYDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rotZDeg));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(rotXDeg));
        float scale = casting ? 0.88f : 0.78f;
        matrices.scale(scale, scale, scale);

        // 1. Solid ornate Grimoire mesh
        queue.submitModel(
            this.bookModel,
            bookState,
            matrices,
            RenderLayers.entityCutoutNoCull(GRIMOIRE_TEX),
            light,
            OverlayTexture.DEFAULT_UV,
            -1,
            null,
            state.outlineColor,
            null
        );

        // 2. Fullbright glowing cyan-gold arcane runes on cover & open pages!
        int glowTint = casting ? 0xFFFFFFFF : (reading ? 0xDDFFFFFF : 0x99FFFFFF);
        queue.submitModel(
            this.bookModel,
            bookState,
            matrices,
            RenderLayers.entityTranslucentEmissive(GRIMOIRE_GLOW_TEX),
            LightmapTextureManager.MAX_LIGHT_COORDINATE,
            OverlayTexture.DEFAULT_UV,
            glowTint,
            null,
            0,
            null
        );

        matrices.pop();
    }

    private static boolean isForm1CastingAnim(int animId) {
        return animId == ElaraEntity.ANIM_F1_1A
            || animId == ElaraEntity.ANIM_F1_2A
            || animId == ElaraEntity.ANIM_F1_3A
            || animId == ElaraEntity.ANIM_F1_4A
            || animId == ElaraEntity.ANIM_F1_5A
            || animId == ElaraEntity.ANIM_F1_SKILL
            || animId == ElaraEntity.ANIM_F1_ZEROG
            || animId == ElaraEntity.ANIM_F1_VORTEX
            || animId == ElaraEntity.ANIM_F1_COUNTER_SLAM;
    }

    private static boolean isIntimateAnim(int animId) {
        return animId == ElaraEntity.ANIM_UNDERWATER_KISS
            || animId == ElaraEntity.ANIM_GOODNIGHT_KISS
            || animId == ElaraEntity.ANIM_SLEEP_CUDDLE
            || animId == ElaraEntity.ANIM_OFFER_HAND
            || animId == ElaraEntity.ANIM_HOLD_HAND_WALK
            || animId == ElaraEntity.ANIM_SHY_BLUSH;
    }
}
