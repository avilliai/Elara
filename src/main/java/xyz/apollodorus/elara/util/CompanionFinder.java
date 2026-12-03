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
}
