package xyz.apollodorus.elara.util;

import net.minecraft.server.network.ServerPlayerEntity;
import xyz.apollodorus.elara.entity.ElaraEntity;

/**
 * Locates loaded Elara companion entities safely for both singleplayer and multiplayer servers.
 * Strictly respects ownership so a stranger can NEVER hijack another player's Elara!
 */
public final class CompanionFinder {
    private CompanionFinder() {}

    /** Locates the nearest loaded Elara owned by {@code player} in the same world within {@code radius}. */
    public static ElaraEntity nearestOwned(ServerPlayerEntity player, double radius) {
        double maxSq = radius * radius;
        ElaraEntity best = null;
        double bestSq = Double.MAX_VALUE;
        for (ElaraEntity comp : ElaraEntity.ACTIVE) {
            if (comp.isRemoved() || !comp.isAlive() || !comp.isOwner(player)) continue;
            if (comp.getEntityWorld() != player.getEntityWorld()) continue;
            double d = comp.squaredDistanceTo(player);
            if (d <= maxSq && d < bestSq) {
                bestSq = d;
                best = comp;
            }
        }
        return best;
    }

    /** Locates the nearest strictly UNOWNED Elara within {@code radius} (never returns another player's companion). */
    public static ElaraEntity nearestUnowned(ServerPlayerEntity player, double radius) {
        double maxSq = radius * radius;
        ElaraEntity best = null;
        double bestSq = Double.MAX_VALUE;
        for (ElaraEntity comp : ElaraEntity.ACTIVE) {
            if (comp.isRemoved() || !comp.isAlive()) continue;
            if (comp.getOwnerUuid() != null) continue;
            if (comp.getEntityWorld() != player.getEntityWorld()) continue;
            double d = comp.squaredDistanceTo(player);
            if (d <= maxSq && d < bestSq) {
                bestSq = d;
                best = comp;
            }
        }
        return best;
    }

    /** Backward-compatible helper: prefers owned companion, otherwise unowned only (never another player's). */
    public static ElaraEntity nearest(ServerPlayerEntity player, double radius) {
        ElaraEntity owned = nearestOwned(player, radius);
        return owned != null ? owned : nearestUnowned(player, radius);
    }

    /**
     * Locates the player's companion for chat/commands:
     * 1. Any owned companion in the same world regardless of distance (so "过来" ALWAYS works even 200 blocks away!);
     * 2. Any owned companion in another loaded dimension;
     * 3. Fallback ONLY to a strictly UNOWNED companion within {@code unownedRadius} (never another player's Elara!).
     */
    public static ElaraEntity forOwnerOrNearest(ServerPlayerEntity player, double unownedRadius) {
        ElaraEntity sameWorldOwned = null;
        double bestOwnedSq = Double.MAX_VALUE;
        ElaraEntity otherWorldOwned = null;
        for (ElaraEntity comp : ElaraEntity.ACTIVE) {
            if (comp.isRemoved() || !comp.isAlive() || !comp.isOwner(player)) continue;
            if (comp.getEntityWorld() == player.getEntityWorld()) {
                double d = comp.squaredDistanceTo(player);
                if (d < bestOwnedSq) {
                    bestOwnedSq = d;
                    sameWorldOwned = comp;
                }
            } else if (otherWorldOwned == null) {
                otherWorldOwned = comp;
            }
        }
        if (sameWorldOwned != null) return sameWorldOwned;
        if (otherWorldOwned != null) return otherWorldOwned;
        return nearestUnowned(player, unownedRadius);
    }
}
