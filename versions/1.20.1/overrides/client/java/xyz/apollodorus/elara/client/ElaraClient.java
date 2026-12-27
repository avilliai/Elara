package xyz.apollodorus.elara.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.client.screen.CompanionTaskScreen;
import xyz.apollodorus.elara.client.tts.TtsClient;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.client.vfx.ClientVfxDispatcher;
import xyz.apollodorus.elara.net.CinematicPayload;
import xyz.apollodorus.elara.net.InteractPromptPayload;
import xyz.apollodorus.elara.net.SpeechPayload;
import xyz.apollodorus.elara.net.TaskQueueSyncPayload;
import xyz.apollodorus.elara.net.VfxEventPayload;

/** Loader-agnostic client core for Elara 1.20.1 (shared by Fabric &amp; NeoForge). */
public final class ElaraClient {
    private static final Identifier DEFAULT_SKIN  = new Identifier(ElaraMod.MOD_ID, "textures/entity/elara.png");
    private static final Identifier DEFAULT_SKIN2 = new Identifier(ElaraMod.MOD_ID, "textures/entity/elara_astral.png");

    public static volatile Identifier SKIN  = DEFAULT_SKIN;
    public static volatile Identifier SKIN2 = DEFAULT_SKIN2;
    public static volatile Boolean FORCE_PREVIEW_FORM2 = null;

    private ElaraClient() {}

    public static void initCommon() {
        SkinManager.skinsDir();
        reloadSkins();
    }

    public static void onSpeechPayload(MinecraftClient mc, SpeechPayload payload) {
        if (mc == null || payload == null) return;
        SpeechBubbleManager.show(payload.entityId(), payload.text());
        if (!payload.playTts()) return;
        boolean formTwo = mc.world != null
            && mc.world.getEntityById(payload.entityId()) instanceof ElaraEntity comp
            && comp.isFormTwo();
        TtsClient.speak(SpeechPayload.stripBars(payload.text()), formTwo, payload.important());
    }

    public static void onTaskQueueSyncPayload(MinecraftClient mc, TaskQueueSyncPayload payload) {
        if (mc != null && payload != null && mc.currentScreen instanceof CompanionTaskScreen taskScreen) {
            taskScreen.applySync(payload.entityId(), payload.activity(), payload.tasksData());
        }
    }

    public static void onCinematicPayload(CinematicPayload payload) {
        ClientCinematicController.handleCinematic(payload);
    }

    public static void onInteractPromptPayload(InteractPromptPayload payload) {
        ClientCinematicController.handlePrompt(payload);
    }

    public static void onVfxEventPayload(VfxEventPayload payload) {
        ClientVfxDispatcher.handle(payload);
    }

    public static void reloadSkins() {
        SkinManager.clearCache();
        var persona = ConfigManager.get().persona;
        SKIN  = SkinManager.resolveTexture(persona.skinTexture, DEFAULT_SKIN, "dynamic_skin_f1");
        SKIN2 = SkinManager.resolveTexture(persona.skinTextureForm2, DEFAULT_SKIN2, "dynamic_skin_f2");
    }

    public static void previewSkins(String spec1, String spec2) {
        SKIN  = SkinManager.resolveTexture(spec1, DEFAULT_SKIN, "preview_skin_f1");
        SKIN2 = SkinManager.resolveTexture(spec2, DEFAULT_SKIN2, "preview_skin_f2");
    }
}
