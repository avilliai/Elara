package xyz.apollodorus.elara.combat;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.world.TransientBlocks;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * World-anchored scheduler for Elara's abilities: active {@link AstralSanctuary} domains,
 * timed per-tick VFX/combat tasks, delayed callbacks, and {@link TransientBlocks}.
 */
public final class AbilityManager {
    private AbilityManager() {}

    private static final TransientBlocks BLOCKS = new TransientBlocks();
    private static final Map<UUID, AstralSanctuary> SANCTUARIES = new ConcurrentHashMap<>();
    private static final List<ScheduledTask> TASKS = new ArrayList<>();

    private record ScheduledTask(ServerWorld world, long endTick, boolean singleShot, Runnable action) {}

    public static TransientBlocks blocks() {
        return BLOCKS;
    }

    public static boolean hasDomain(ElaraEntity elara) {
        return SANCTUARIES.containsKey(elara.getUuid());
    }

    public static boolean deployDomain(ElaraEntity elara) {
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return false;
        if (SANCTUARIES.containsKey(elara.getUuid())) return false;
        AstralSanctuary domain = AstralSanctuary.create(sw, elara);
        SANCTUARIES.put(elara.getUuid(), domain);
        return true;
    }

    public static void endDomainFor(ElaraEntity elara) {
        AstralSanctuary d = SANCTUARIES.remove(elara.getUuid());
        if (d != null) d.end();
    }

    /** Run {@code action} every tick until {@code endTick} (inclusive). */
    public static void schedule(ServerWorld world, long endTick, Runnable action) {
        TASKS.add(new ScheduledTask(world, endTick, false, action));
    }

    /** Run {@code action} once when world time reaches {@code runAtTick}. */
    public static void delay(ServerWorld world, long runAtTick, Runnable action) {
        TASKS.add(new ScheduledTask(world, runAtTick, true, action));
    }

    public static void onServerTick(MinecraftServer server) {
        BLOCKS.tick();

        Iterator<Map.Entry<UUID, AstralSanctuary>> dit = SANCTUARIES.entrySet().iterator();
        while (dit.hasNext()) {
            Map.Entry<UUID, AstralSanctuary> e = dit.next();
            if (e.getValue().tick()) {
                dit.remove();
                e.getValue().end();
            }
        }

        if (!TASKS.isEmpty()) {
            // Copy-safe iteration so callbacks may schedule nested delays
            List<ScheduledTask> snapshot = new ArrayList<>(TASKS);
            List<ScheduledTask> toRemove = new ArrayList<>();
            for (ScheduledTask t : snapshot) {
                long now = t.world.getTime();
                if (t.singleShot) {
                    if (now >= t.endTick) {
                        toRemove.add(t);
                        try { t.action.run(); } catch (Exception ignored) {}
                    }
                } else {
                    try { t.action.run(); } catch (Exception ignored) {}
                    if (now >= t.endTick) toRemove.add(t);
                }
            }
            TASKS.removeAll(toRemove);
        }
    }

    public static void flushAll() {
        for (AstralSanctuary d : new ArrayList<>(SANCTUARIES.values())) {
            try { d.end(); } catch (Exception ignored) {}
        }
        SANCTUARIES.clear();
        TASKS.clear();
        BLOCKS.restoreAll();
        xyz.apollodorus.elara.entity.ArcaneGrimoireEntity.clearAllFleets();
    }
}
