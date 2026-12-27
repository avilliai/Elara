package xyz.apollodorus.elara.client.mixin;

import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.apollodorus.elara.client.ClientCinematicController;
import xyz.apollodorus.elara.client.vfx.ClientCombatFeel;

/** Smoothly applies subtle intimate FOV shifts &amp; dynamic combat FOV punches. */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void elara$applyCinematicFov(Camera camera, float tickProgress, boolean changingFov, CallbackInfoReturnable<Float> cir) {
        float delta = ClientCinematicController.fovDelta() + ClientCombatFeel.sampleFovPunch();
        if (Math.abs(delta) > 0.01f) {
            float base = cir.getReturnValueF();
            cir.setReturnValue(MathHelper.clamp(base + delta, 30.0f, 110.0f));
        }
    }
}
