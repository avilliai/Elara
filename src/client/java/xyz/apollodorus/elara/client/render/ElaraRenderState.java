package xyz.apollodorus.elara.client.render;

import net.minecraft.client.render.entity.state.BipedEntityRenderState;

/** Render state for Elara: speech bubble, Form 1/Form 2 flag, synced skeletal animation, and 星辉印记 count. */
public class ElaraRenderState extends BipedEntityRenderState {
    public String bubble;
    public boolean formTwo;
    public int animId;
    public float animElapsedTicks;
    public float animDuration;
    public int starSigils;
    public float renderAge;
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
}
