package xyz.apollodorus.elara.entity.goal;

import net.minecraft.block.BlockState;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ai.SpeechBus;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.modpack.FakePlayerBridge;

import java.util.EnumSet;

/**
 * Stationary Block Operation / Duty Goal ("守在机械动力摇杆旁边摇曲柄 / 看守并操作任意模组机关"):
 * Walks beside {@code duty.pos()}, stays stationed there (follow/wander yield automatically),
 * faces the target block, and invokes {@link FakePlayerBridge#interactBlock} or {@code attackBlock}
 * at the configured tick cadence!
 */
public class OperateStationGoal extends Goal {
    private static final double STATION_REACH_SQ = 3.8 * 3.8;

    public record StationDuty(BlockPos pos, String blockName, String mode, int intervalTicks, long endTick) {}

    private final ElaraEntity elara;
    private int actionCd = 0;
    private int repathCd = 0;

    public OperateStationGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        return elara.getTarget() == null && elara.getStationDuty() != null;
    }

    @Override
    public boolean shouldContinue() {
        StationDuty duty = elara.getStationDuty();
        if (duty == null || elara.getTarget() != null) return false;
        if (!(elara.getEntityWorld() instanceof ServerWorld sw)) return false;
        if (duty.endTick() > 0 && sw.getTime() >= duty.endTick()) {
            elara.setStationDuty(null);
            SpeechBus.speak(elara, duty.blockName() + "这边的活到点啦，需要继续再叫我~");
            return false;
        }
        if (sw.getBlockState(duty.pos()).isAir()) {
            elara.setStationDuty(null);
            SpeechBus.speak(elara, "咦，" + duty.blockName() + "好像被拆掉了，那我先停手啦~");
            return false;
        }
        return true;
    }

    @Override
    public void start() {
        this.actionCd = 0;
        this.repathCd = 0;
        StationDuty d = elara.getStationDuty();
        if (d != null) {
            elara.setActivity("看守操作「" + d.blockName() + "」");
        }
    }

    @Override
    public void stop() {
        elara.getNavigation().stop();
        if (elara.getStationDuty() == null && elara.getTask() == null) {
            elara.setActivity("闲着");
        }
    }

    @Override
    public void tick() {
        StationDuty duty = elara.getStationDuty();
        if (duty == null || !(elara.getEntityWorld() instanceof ServerWorld sw)) return;

        Vec3d center = Vec3d.ofCenter(duty.pos());
        elara.getLookControl().lookAt(center);

        if (elara.getEyePos().squaredDistanceTo(center) > STATION_REACH_SQ) {
            if (--repathCd <= 0) {
                repathCd = 10;
                elara.getNavigation().startMovingTo(center.x, center.y, center.z, ConfigManager.get().behavior.moveSpeed);
            }
            return;
        }

        elara.getNavigation().stop();
        if (--actionCd > 0) return;
        actionCd = Math.max(1, duty.intervalTicks());

        BlockState st = sw.getBlockState(duty.pos());
        if (st.isAir()) return;

        String m = duty.mode() == null ? "hold_use" : duty.mode().toLowerCase();
        if ("attack".equals(m) || "left_click".equals(m)) {
            FakePlayerBridge.attackBlock(sw, elara, duty.pos(), Direction.UP);
        } else {
            boolean sneak = m.contains("sneak");
            FakePlayerBridge.interactBlock(sw, elara, duty.pos(), Direction.UP, sneak);
        }
    }
}
