package xyz.apollodorus.elara.entity.work;

import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.util.math.Box;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.List;

/** Boarding / leaving boats — shared by the command and the LLM tool. */
public final class BoatUtil {
    private BoatUtil() {}

    /** Board the nearest boat within {@code radius} blocks. Returns true if she's now riding one. */
    public static boolean boardNearest(ElaraEntity elara, double radius) {
        if (elara.hasVehicle()) return true; // already aboard something
        Box box = elara.getBoundingBox().expand(radius);
        List<AbstractBoatEntity> boats = elara.getEntityWorld()
            .getEntitiesByClass(AbstractBoatEntity.class, box, b -> b.isAlive());
        AbstractBoatEntity best = null;
        double bestSq = Double.MAX_VALUE;
        for (AbstractBoatEntity b : boats) {
            double d = b.squaredDistanceTo(elara);
            if (d < bestSq) { bestSq = d; best = b; }
        }
        if (best == null) return false;
        elara.getNavigation().stop();
        return elara.startRiding(best);
    }

    /** Get off whatever she's riding. Returns true if she actually was riding something. */
    public static boolean disembark(ElaraEntity elara) {
        if (!elara.hasVehicle()) return false;
        elara.stopRiding();
        return true;
    }
}
