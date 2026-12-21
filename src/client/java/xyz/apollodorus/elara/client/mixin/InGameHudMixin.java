package xyz.apollodorus.elara.client.mixin;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.apollodorus.elara.client.ClientCinematicController;

/** Draws subtle 2077-style letterbox framing &amp; Galgame interactive hand-hold prompt pills on the HUD. */
@Mixin(InGameHud.class)
public class InGameHudMixin {
    @Inject(method = "render", at = @At("TAIL"))
    private void elara$renderCinematicHud(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        ClientCinematicController.renderHudOverlay(context);
    }
}
