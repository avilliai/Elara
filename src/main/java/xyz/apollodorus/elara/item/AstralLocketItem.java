package xyz.apollodorus.elara.item;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.world.World;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.entity.DownedManager;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.ReviveService;

import java.util.UUID;

/**
 * 「星契棱晶」 (Astral Locket) — reusable personal bond crystal. Right-click:
 * <ol>
 *   <li>Live companion nearby -> fold into the locket;</li>
 *   <li>Stored in locket -> release back to your side (free);</li>
 *   <li>Downed -> revive with escalating XP cost (capped at 30 levels);</li>
 *   <li>No companion yet -> summon + bind Elara!</li>
 * </ol>
 */
public class AstralLocketItem extends Item {
    public AstralLocketItem(Settings settings) {
        super(settings);
    }

    @Override
    public ActionResult use(World world, PlayerEntity player, Hand hand) {
        if (world.isClient() || !(player instanceof ServerPlayerEntity sp)) return ActionResult.SUCCESS;
        ServerWorld sw = (ServerWorld) world;
        UUID id = sp.getUuid();
        String name = ConfigManager.get().persona.displayName;

        ElaraEntity live = findOwned(sp);
        if (live != null) {
            ReviveService.capture(sp, live);
            sp.sendMessage(Text.literal("已把 " + name + " 收进星契棱晶里暂歇，路上当心~"), true);
            return ActionResult.SUCCESS;
        }

        if (DownedManager.isStored(id)) {
            ElaraEntity elara = ReviveService.release(sw, sp);
            if (elara == null) return ActionResult.FAIL;
            sp.sendMessage(Text.literal("星契棱晶亮起——" + name + " 回到了你身边~"), true);
            return ActionResult.SUCCESS;
        }

        if (DownedManager.isDowned(id)) {
            int baseCost = ConfigManager.get().behavior.reviveBaseCost;
            int cost = Math.min(baseCost + DownedManager.getReviveCount(id), 30);
            if (sp.experienceLevel < cost) {
                sp.sendMessage(Text.literal("星契能量还不够呢，唤回需要 " + cost + " 级经验。"), true);
                return ActionResult.FAIL;
            }
            sp.addExperienceLevels(-cost);
            ElaraEntity elara = ReviveService.revive(sw, sp);
            if (elara == null) {
                sp.addExperienceLevels(cost);
                return ActionResult.FAIL;
            }
            DownedManager.incrementReviveCount(id);
            sp.sendMessage(Text.literal("星辉重聚——" + name + " 平安回来了~"), true);
            return ActionResult.SUCCESS;
        }

        ElaraEntity elara = ReviveService.summonNew(sw, sp);
        if (elara == null) return ActionResult.FAIL;
        sp.sendMessage(Text.literal("星契缔结成功——" + name + " 从此陪你一起玩啦~"), true);
        return ActionResult.SUCCESS;
    }

    private static ElaraEntity findOwned(ServerPlayerEntity sp) {
        ElaraEntity best = null;
        double bestSq = Double.MAX_VALUE;
        for (ElaraEntity elara : ElaraEntity.ACTIVE) {
            if (elara.isRemoved() || !elara.isAlive()) continue;
            if (!elara.isOwner(sp) || elara.getEntityWorld() != sp.getEntityWorld()) continue;
            double d = elara.squaredDistanceTo(sp);
            if (d < bestSq) { bestSq = d; best = elara; }
        }
        return best;
    }
}
