package xyz.apollodorus.elara.platform;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import xyz.apollodorus.elara.net.ElaraPacket;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Multi-loader 1.20.1 runtime bridge (Fabric / NeoForge 1.20.1). */
public final class ElaraPlatform {
    private static volatile Path cachedConfigDir;
    private static volatile BiConsumer<ServerPlayerEntity, ElaraPacket> s2cSender = (p, payload) -> {};
    private static volatile Consumer<ElaraPacket> c2sSender = payload -> {};

    private ElaraPlatform() {}

    public static void setConfigDir(Path dir) { cachedConfigDir = dir; }
    public static void setS2CSender(BiConsumer<ServerPlayerEntity, ElaraPacket> sender) { if (sender != null) s2cSender = sender; }
    public static void setC2SSender(Consumer<ElaraPacket> sender) { if (sender != null) c2sSender = sender; }

    public static void sendToPlayer(ServerPlayerEntity player, ElaraPacket payload) {
        if (player != null && payload != null) {
            try { s2cSender.accept(player, payload); } catch (Throwable ignored) {}
        }
    }

    public static void sendToServer(ElaraPacket payload) {
        if (payload != null) {
            try { c2sSender.accept(payload); } catch (Throwable ignored) {}
        }
    }

    public static Path configDir() {
        Path existing = cachedConfigDir;
        if (existing != null) return existing;
        try {
            Class<?> fl = Class.forName("net.fabricmc.loader.api.FabricLoader");
            Object inst = fl.getMethod("getInstance").invoke(null);
            Path dir = (Path) fl.getMethod("getConfigDir").invoke(inst);
            if (dir != null) { cachedConfigDir = dir; return dir; }
        } catch (Throwable ignored) {}
        try {
            Class<?> fml = Class.forName("net.minecraftforge.fml.loading.FMLPaths");
            Object enumVal = fml.getField("CONFIGDIR").get(null);
            Path dir = (Path) fml.getMethod("get").invoke(enumVal);
            if (dir != null) { cachedConfigDir = dir; return dir; }
        } catch (Throwable ignored) {}
        Path fallback = Path.of("config");
        try { Files.createDirectories(fallback); } catch (Exception ignored) {}
        cachedConfigDir = fallback;
        return fallback;
    }

    public static ServerPlayerEntity acquireFakePlayer(ServerWorld world, GameProfile profile) {
        String[] factories = {
            "net.fabricmc.fabric.api.entity.FakePlayer",
            "net.minecraftforge.common.util.FakePlayerFactory"
        };
        for (String clsName : factories) {
            try {
                Class<?> cls = Class.forName(clsName);
                Method m = cls.getMethod("get", ServerWorld.class, GameProfile.class);
                Object fp = m.invoke(null, world, profile);
                if (fp instanceof ServerPlayerEntity sp) return sp;
            } catch (Throwable ignored) {}
        }
        return null;
    }
}
