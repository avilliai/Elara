package xyz.apollodorus.elara.entity.goal;

import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.util.math.BlockPos;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.EnumSet;

/**
 * 驻守：当她被明确命令留守某区域（{@link ElaraEntity#isGarrisoned()}）时，把她拉回锚点 {@code garrisonRadius}
 * 半径内——优先于跟随（{@link FollowOwnerGoal} 在驻守时让位）。战斗/冲向受击主人等更高优先级目标仍会临时把她带走，
 * 打完后她自己走回驻守区。靠近内圈才松手，避免在边界来回抖动。
 */
public class GarrisonGoal extends Goal {
    private final ElaraEntity elara;
    private int repathCd;

    public GarrisonGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (!elara.isGarrisoned() || elara.getTarget() != null) return false;
        return outside(radius());
    }

    @Override
    public boolean shouldContinue() {
        if (!elara.isGarrisoned() || elara.getTarget() != null) return false;
        return outside(radius() * 0.6);   // 回到内圈再松手，免得在边界反复横跳
    }

    @Override
    public void start() {
        this.repathCd = 0;
        elara.setActivity("驻守");
    }

    @Override
    public void stop() {
        elara.getNavigation().stop();
        if (elara.getTask() == null && !elara.isSleeping()) elara.setActivity("闲着");
    }

    @Override
    public void tick() {
        BlockPos g = elara.getGarrisonPos();
        if (g == null) return;
        elara.getLookControl().lookAt(g.getX() + 0.5, g.getY(), g.getZ() + 0.5);
        if (--repathCd <= 0) {
            repathCd = 10;
            elara.getNavigation().startMovingTo(g.getX() + 0.5, g.getY(), g.getZ() + 0.5,
                ConfigManager.get().behavior.moveSpeed);
        }
    }

    private double radius() {
        return Math.max(2.0, ConfigManager.get().behavior.garrisonRadius);
    }

    private boolean outside(double r) {
        BlockPos g = elara.getGarrisonPos();
        return g != null && elara.getBlockPos().getSquaredDistance(g) > r * r;
    }
}
