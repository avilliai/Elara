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
import xyz.apollodorus.elara.client.vfx.ClientCombatFeel;

/** Smoothly applies 60/144fps sub-tick interpolated cinematic camera tracking, seated height drop, roll &amp; combat trauma shake. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow @Final private Quaternionf rotation;
    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Shadow protected abstract void setPos(double x, double y, double z);

    @Inject(method = "update", at = @At("TAIL"))
    private void elara$applyCinematicCamera(World area, Entity focusedEntity, boolean thirdPerson, boolean inverseView, float tickProgress, CallbackInfo ci) {
        Camera self = (Camera) (Object) this;
        ClientCombatFeel.ShakeOffset shake = ClientCombatFeel.sampleCameraShake();
        boolean hasShake = Math.abs(shake.yawDeg()) > 0.004f || Math.abs(shake.pitchDeg()) > 0.004f || Math.abs(shake.rollDeg()) > 0.004f;
        if (thirdPerson) {
            if (hasShake) {
                this.setRotation(self.getYaw() + shake.yawDeg(), self.getPitch() + shake.pitchDeg());
                if (Math.abs(shake.rollDeg()) > 0.01f) {
                    this.rotation.rotateZ((float) Math.toRadians(shake.rollDeg()));
                }
            }
            return;
        }
        ClientCinematicController.CameraAdjustment adj = ClientCinematicController.computeCamera(self, tickProgress);
        if (adj.active()) {
            if (Math.abs(adj.yOffset()) > 0.002f) {
                var pos = self.getCameraPos();
                this.setPos(pos.x, pos.y + adj.yOffset(), pos.z);
            }
            this.setRotation(adj.yaw() + shake.yawDeg(), adj.pitch() + shake.pitchDeg());
            float totalRoll = adj.rollDeg() + shake.rollDeg();
            if (Math.abs(totalRoll) > 0.01f) {
                this.rotation.rotateZ((float) Math.toRadians(totalRoll));
            }
        } else if (hasShake) {
            this.setRotation(self.getYaw() + shake.yawDeg(), self.getPitch() + shake.pitchDeg());
            if (Math.abs(shake.rollDeg()) > 0.01f) {
                this.rotation.rotateZ((float) Math.toRadians(shake.rollDeg()));
            }
        }
    }
}
