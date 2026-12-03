package xyz.apollodorus.elara.util;

import net.minecraft.server.network.ServerPlayerEntity;
import xyz.apollodorus.elara.entity.ElaraEntity;

/** Locates the nearest loaded Elara companion entity to a player. */
public final class CompanionFinder {
    private CompanionFinder() {}

    public static ElaraEntity nearest(ServerPlayerEntity player, double radius) {
        double maxSq = radius * radius;
        ElaraEntity best = null;
        double bestSq = Double.MAX_VALUE;
        for (ElaraEntity comp : ElaraEntity.ACTIVE) {
            if (comp.isRemoved() || !comp.isAlive()) continue;
            if (comp.getEntityWorld() != player.getEntityWorld()) continue;
            double d = comp.squaredDistanceTo(player);
            if (d <= maxSq && d < bestSq) {
                bestSq = d;
                best = comp;
            }
        }
        return best;
    }

    /**
     * Locates the player's companion for chat/commands:
     * 1. Any owned companion in the same world regardless of distance (so "过来" ALWAYS works even 200 blocks away!);
     * 2. Any owned companion in another loaded dimension;
     * 3. Fallback to an unowned companion within {@code unownedRadius}.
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
        return nearest(player, unownedRadius);
    }
}
