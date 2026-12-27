package xyz.apollodorus.elara.client.render;

import net.minecraft.client.render.entity.state.BipedEntityRenderState;

/** Render state for Elara: speech bubble, Form 1/Form 2 flag, synced skeletal animation, and 星辉印记 count. */
public class ElaraRenderState extends BipedEntityRenderState {
    public int entityId;
    public String bubble;
    public boolean formTwo;
    public int animId;
    public int animStartAge;
    public float animElapsedTicks;
    public float animDuration;
    public int starSigils;
    public float renderAge;
    public float bodyYawDeg;
    public double lerpedX;
    public double lerpedY;
    public double lerpedZ;
    public boolean sleeping;
    public boolean cuddleSleeping;
    public int cuddleSide;
    public boolean lapSitting;
    public int idlePosture;
    public boolean swimmingDive;
    public float swimPitch;
    public float swimSpeed;
    public String skinF1;
    public String skinF2;
    /** Non-null only when submitting a frozen skeletal Afterimage Ghost via {@code OrderedRenderCommandQueue}. */
    public xyz.apollodorus.elara.client.anim.ElaraPoseBlender.PoseSnapshot ghostPose;
}
