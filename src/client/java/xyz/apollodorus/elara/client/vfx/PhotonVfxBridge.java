package xyz.apollodorus.elara.client.vfx;

import net.minecraft.entity.Entity;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;
import xyz.apollodorus.elara.ElaraMod;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Optional zero-dependency runtime bridge to Low-Drag-MC's <b>Photon (2.x) + LDLib2</b> VFX engine.
 * <p>When running on NeoForge 1.21.1 with {@code photon} and {@code ldlib2} installed, Elara probes
 * {@code com.lowdragmc.photon.client.fx.FXHelper} via reflection once and can automatically fire
 * custom {@code assets/elara/fx/<name>.fx} effects authored in Photon Editor alongside Elara's built-in
 * 3D volumetric VFX engine. When Photon is absent (Fabric, 1.21.11, 1.20.1, or standalone NeoForge),
 * every call is a zero-overhead no-op with zero classloading risk.</p>
 */
public final class PhotonVfxBridge {
    private PhotonVfxBridge() {}

    private static volatile boolean probed = false;
    private static volatile boolean available = false;
    private static Method getFxMethod;
    private static Constructor<?> entityExecutorCtor;
    private static Method executorStartMethod;
    private static Object autoRotateForward;
    private static final Map<String, Boolean> MISSING_FX_CACHE = new ConcurrentHashMap<>();

    public static boolean isAvailable() {
        ensureProbed();
        return available;
    }

    private static void ensureProbed() {
        if (probed) return;
        probed = true;
        try {
            Class<?> fxHelperCls = Class.forName("com.lowdragmc.photon.client.fx.FXHelper");
            Class<?> fxCls = Class.forName("com.lowdragmc.photon.client.fx.FX");
            Class<?> execCls = Class.forName("com.lowdragmc.photon.client.fx.EntityEffectExecutor");
            Class<?> autoRotCls = Class.forName("com.lowdragmc.photon.client.fx.EntityEffectExecutor$AutoRotate");

            // Resolve ResourceLocation / Identifier class dynamically so this compiles across Yarn & Mojmap!
            Method foundGetFx = null;
            for (Method m : fxHelperCls.getMethods()) {
                if (m.getName().equals("getFX") && m.getParameterCount() == 1) {
                    foundGetFx = m;
                    break;
                }
            }
            Constructor<?> foundCtor = null;
            for (Constructor<?> c : execCls.getConstructors()) {
                if (c.getParameterCount() == 4 && c.getParameterTypes()[0] == fxCls && c.getParameterTypes()[3] == autoRotCls) {
                    foundCtor = c;
                    break;
                }
            }
            Method startM = execCls.getMethod("start");
            Object fwdEnum = null;
            Object[] constants = autoRotCls.getEnumConstants();
            if (constants != null) {
                for (Object c : constants) {
                    if (c.toString().equals("FORWARD")) {
                        fwdEnum = c;
                        break;
                    }
                }
                if (fwdEnum == null && constants.length > 0) fwdEnum = constants[0];
            }

            if (foundGetFx != null && foundCtor != null && startM != null && fwdEnum != null) {
                getFxMethod = foundGetFx;
                entityExecutorCtor = foundCtor;
                executorStartMethod = startM;
                autoRotateForward = fwdEnum;
                available = true;
                ElaraMod.LOGGER.info("Detected Low-Drag-MC Photon VFX runtime — optional assets/elara/fx/*.fx bridge enabled!");
            }
        } catch (Throwable ignored) {
            available = false;
        }
    }

    /**
     * Attempts to launch an optional Photon {@code elara:<fxName>} effect anchored to {@code entity}.
     * Caches misses so absent custom packs incur zero resource-manager lookup overhead.
     */
    public static void tryTriggerEntityFx(Entity entity, String fxName) {
        if (entity == null || fxName == null || fxName.isEmpty()) return;
        ensureProbed();
        if (!available) return;
        if (Boolean.TRUE.equals(MISSING_FX_CACHE.get(fxName))) return;
        try {
            World world = entity.getEntityWorld();
            if (world == null) return;
            Identifier id = Identifier.of(ElaraMod.MOD_ID, fxName);
            Object fx = getFxMethod.invoke(null, id);
            if (fx == null) {
                MISSING_FX_CACHE.put(fxName, Boolean.TRUE);
                return;
            }
            Object executor = entityExecutorCtor.newInstance(fx, world, entity, autoRotateForward);
            executorStartMethod.invoke(executor);
        } catch (Throwable ignored) {
            MISSING_FX_CACHE.put(fxName, Boolean.TRUE);
        }
    }

    public static void clearCache() {
        MISSING_FX_CACHE.clear();
    }
}
