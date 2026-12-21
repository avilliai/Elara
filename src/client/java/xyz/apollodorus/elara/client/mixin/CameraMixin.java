package xyz.apollodorus.elara.client.mixin;

import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.apollodorus.elara.client.ClientCinematicController;

/** Smoothly applies 60/144fps sub-tick interpolated 2077-style first-person camera tracking, seated height drop &amp; gentle roll. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow @Final private Quaternionf rotation;
    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Shadow protected abstract void setPos(double x, double y, double z);

    @Inject(method = "update", at = @At("TAIL"))
    private void elara$applyCinematicCamera(World area, Entity focusedEntity, boolean thirdPerson, boolean inverseView, float tickProgress, CallbackInfo ci) {
        if (thirdPerson) return;
        Camera self = (Camera) (Object) this;
        ClientCinematicController.CameraAdjustment adj = ClientCinematicController.computeCamera(self, tickProgress);
        if (adj.active()) {
            if (Math.abs(adj.yOffset()) > 0.002f) {
                var pos = self.getCameraPos();
                this.setPos(pos.x, pos.y + adj.yOffset(), pos.z);
            }
            this.setRotation(adj.yaw(), adj.pitch());
            if (Math.abs(adj.rollDeg()) > 0.01f) {
                this.rotation.rotateZ((float) Math.toRadians(adj.rollDeg()));
            }
        }
    }
}
