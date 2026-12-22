package xyz.apollodorus.elara.combat;

import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.entity.ElaraEntities;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.modpack.AccessoryBridge;

import java.util.*;
import java.util.function.Consumer;

/**
 * Live In-Game Boss Performance Benchmark Harness ({@code /elara bench_boss}):
 * spawns a clean open-air arena, equips Elara with selectable gear/Relics/Curios tiers,
 * pits her against real vanilla or modded bosses (such as L_Ender's Cataclysm bosses),
 * and reports real tick-accurate DPS, damage-cap clipping, survival, dodge count, and Form 2 uptime.
 */
public final class BossBenchmarkRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/bench");

    private static final List<String> CATACLYSM_GAUNTLET = List.of(
        "cataclysm:ignis",
        "cataclysm:netherite_monstrosity",
        "cataclysm:ender_guardian",
        "cataclysm:the_harbinger",
        "cataclysm:ancient_remnant",
        "cataclysm:maledictus",
        "cataclysm:scylla",
        "cataclysm:amethyst_crab"
    );

    private static final List<String> PREFERRED_RELIC_ACCESSORIES = List.of(
        "relics:scarab_talisman",
        "majruszsaccessories:ancient_scarab",
        "relics:ring_of_the_seven_deadly_sins",
        "relics:reflective_necklace",
        "relics:midnight_mantle",
        "relics:clot_of_time",
        "relics:shield_of_retaliation",
        "relics:sphere_of_self_sacrifice",
        "cataclysm:blazing_grips",
        "cataclysm:unbreakable_skull",
        "cataclysm:chitin_claw",
        "cataclysm:sturdy_boots",
        "cataclysm:sandstorm_in_a_bottle",
        "artifacts:vampiric_glove",
        "artifacts:power_glove",
        "artifacts:crystal_heart",
        "artifacts:cross_necklace"
    );

    private static final Deque<BenchJob> QUEUE = new ArrayDeque<>();
    private static ActiveRun current;

    private record BenchJob(String bossId, int durationSeconds, String gearTier, Consumer<String> reporter) {}

    private static final class ActiveRun implements ElaraCombatEngine.CombatTelemetry {
        final BenchJob job;
        final ServerWorld world;
        final BlockPos arenaCenter;
        final ElaraEntity elara;
        final LivingEntity boss;
        final float bossMaxHp;
        final float elaraMaxHp;
        final int maxTicks;
        final String accSummary;

        int elapsedTicks;
        int form2Ticks;
        float minElaraHp;
        float lastBossHp;
        double observedBossDamage;
        double rawAttemptedDamage;
        double actualAbilityDamage;
        int hitsLanded;
        int crits;
        int dodges;
        int skillsCast;
        int clippedHits;

        ActiveRun(BenchJob job, ServerWorld world, BlockPos center, ElaraEntity elara, LivingEntity boss, String accSummary) {
            this.job = job;
            this.world = world;
            this.arenaCenter = center;
            this.elara = elara;
            this.boss = boss;
            this.bossMaxHp = boss.getMaxHealth();
            this.elaraMaxHp = elara.getMaxHealth();
            this.maxTicks = Math.max(200, job.durationSeconds() * 20);
            this.accSummary = accSummary;
            this.minElaraHp = elara.getHealth();
            this.lastBossHp = boss.getHealth();
        }

        @Override
        public void onHit(double rawDamage, double actualDamage, boolean isCrit) {
            hitsLanded++;
            if (isCrit) crits++;
            rawAttemptedDamage += rawDamage;
            actualAbilityDamage += actualDamage;
            if (rawDamage > 1.0 && actualDamage > 0.01 && actualDamage < rawDamage * 0.65) {
                clippedHits++;
            }
        }

        @Override
        public void onDodge() { dodges++; }

        @Override
        public void onSkillCast() { skillsCast++; }
    }

    private BossBenchmarkRunner() {}

    public static String enqueue(MinecraftServer server, String bossId, int durationSeconds, String gearTier, Consumer<String> reporter) {
        String tier = (gearTier == null || gearTier.isBlank()) ? "relics" : gearTier.trim().toLowerCase(Locale.ROOT);
        int secs = Math.max(15, Math.min(240, durationSeconds));

        if ("all_cataclysm".equalsIgnoreCase(bossId)) {
            int added = 0;
            for (String cid : CATACLYSM_GAUNTLET) {
                Identifier id = Identifier.tryParse(cid);
                if (id != null && Registries.ENTITY_TYPE.containsId(id)) {
                    QUEUE.add(new BenchJob(cid, secs, tier, reporter));
                    added++;
                }
            }
            if (added == 0) return "[ELARA-BENCH] 未检测到任何灾变 (cataclysm) Boss 实体，请确认已安装 L_Ender's Cataclysm。";
            return "[ELARA-BENCH] 已将 " + added + " 个灾变 Boss 压测任务加入队列（装备档位: " + tier + "，每场上限 " + secs + "s）。";
        }

        Identifier id = Identifier.tryParse(bossId);
        if (id == null || !Registries.ENTITY_TYPE.containsId(id)) {
            return "[ELARA-BENCH] 未找到实体 ID: " + bossId;
        }
        QUEUE.add(new BenchJob(id.toString(), secs, tier, reporter));
        return "[ELARA-BENCH] 已排队压测 Boss: " + id + "（装备档位: " + tier + "，上限 " + secs + "s）。";
    }

    public static void stopAll() {
        QUEUE.clear();
        if (current != null) {
            cleanupRun(current);
            current = null;
        }
    }

    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        if (current == null) {
            if (QUEUE.isEmpty()) return;
            startNext(server, QUEUE.poll());
            return;
        }

        ActiveRun run = current;
        run.elapsedTicks++;
        if (run.elara.isFormTwo()) run.form2Ticks++;
        if (run.elara.isAlive()) {
            run.minElaraHp = Math.min(run.minElaraHp, run.elara.getHealth());
            if (run.boss.isAlive()) {
                run.elara.setTarget(run.boss);
            }
        }
        if (run.boss.isAlive()) {
            float curBossHp = run.boss.getHealth();
            if (curBossHp < run.lastBossHp) {
                run.observedBossDamage += (run.lastBossHp - curBossHp);
            }
            run.lastBossHp = curBossHp;
            if (run.boss instanceof MobEntity mob && run.elara.isAlive() && mob.getTarget() != run.elara) {
                mob.setTarget(run.elara);
            }
        }

        // Keep arena cleanly bounded so boss/Elara don't drift miles away
        if (run.elapsedTicks % 40 == 0 && run.elara.isAlive() && run.boss.isAlive()) {
            if (run.boss.squaredDistanceTo(run.arenaCenter.getX(), run.arenaCenter.getY(), run.arenaCenter.getZ()) > 48.0 * 48.0) {
                run.boss.requestTeleport(run.arenaCenter.getX() + 6.0, run.arenaCenter.getY() + 1.0, run.arenaCenter.getZ());
            }
            if (run.elara.squaredDistanceTo(run.arenaCenter.getX(), run.arenaCenter.getY(), run.arenaCenter.getZ()) > 48.0 * 48.0) {
                run.elara.requestTeleport(run.arenaCenter.getX() - 6.0, run.arenaCenter.getY() + 1.0, run.arenaCenter.getZ());
            }
        }

        boolean bossDead = !run.boss.isAlive() || run.boss.isRemoved();
        boolean elaraDead = !run.elara.isAlive() || run.elara.isRemoved();
        boolean timedOut = run.elapsedTicks >= run.maxTicks;

        if (bossDead || elaraDead || timedOut) {
            String outcome = bossDead ? "VICTORY" : (elaraDead ? "ELARA_DOWN" : "TIMEOUT");
            finishRun(run, outcome);
            current = null;
        }
    }

    private static void startNext(MinecraftServer server, BenchJob job) {
        ServerWorld sw = server.getWorld(World.OVERWORLD);
        if (sw == null) return;
        BlockPos center = new BlockPos(0, 140, 0);
        buildArenaPlatform(sw, center, 22);

        // Clear lingering entities around arena
        for (Entity e : sw.getOtherEntities(null, new net.minecraft.util.math.Box(center).expand(36.0, 24.0, 36.0))) {
            if (!(e instanceof net.minecraft.entity.player.PlayerEntity)) {
                e.discard();
            }
        }

        ElaraEntity elara = ElaraEntities.COMPANION.spawn(sw, center.add(-8, 1, 0), SpawnReason.COMMAND);
        if (elara == null) {
            report(job, "[ELARA-BENCH] 无法生成 Elara 实体。");
            return;
        }
        elara.setFollowing(false);
        elara.setCombatEnabled(true);
        elara.setGatherEnabled(false);
        elara.setPersistent();
        equipForTier(elara, job.gearTier());
        AccessoryBridge.syncAndTick(elara);
        elara.setHealth(elara.getMaxHealth());
        String accSummary = AccessoryBridge.activeSummary(elara);

        Identifier bossId = Identifier.tryParse(job.bossId());
        EntityType<?> bossType = bossId != null ? Registries.ENTITY_TYPE.get(bossId) : null;
        Entity spawned = bossType != null ? bossType.spawn(sw, center.add(8, 1, 0), SpawnReason.COMMAND) : null;
        if (!(spawned instanceof LivingEntity boss)) {
            elara.discard();
            if (spawned != null) spawned.discard();
            report(job, "[ELARA-BENCH] 生成 Boss 失败: " + job.bossId());
            return;
        }
        if (boss instanceof MobEntity mob) {
            mob.setPersistent();
            mob.setTarget(elara);
        }
        elara.setTarget(boss);

        ActiveRun run = new ActiveRun(job, sw, center, elara, boss, accSummary);
        ElaraCombatEngine.setTelemetry(elara.getUuid(), run);
        current = run;
        report(job, String.format("[ELARA-BENCH] START boss=%s maxHp=%.0f tier=%s elaraMaxHp=%.0f %s",
            job.bossId(), boss.getMaxHealth(), job.gearTier(), elara.getMaxHealth(),
            accSummary.isBlank() ? "(无饰品)" : accSummary));
    }

    private static void equipForTier(ElaraEntity elara, String tier) {
        if ("base".equals(tier)) return;
        // Netherite armor + sword for "netherite" and "relics" tiers
        elara.equipStack(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
        elara.equipStack(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
        elara.equipStack(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
        elara.equipStack(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
        elara.equipStack(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));

        if ("relics".equals(tier) || "full".equals(tier)) {
            int slot = 0;
            for (String itemIdStr : PREFERRED_RELIC_ACCESSORIES) {
                if (slot >= AccessoryBridge.MAX_ACTIVE_ACCESSORIES) break;
                Identifier id = Identifier.tryParse(itemIdStr);
                if (id != null && Registries.ITEM.containsId(id)) {
                    Item it = Registries.ITEM.get(id);
                    ItemStack st = new ItemStack(it);
                    if (AccessoryBridge.isAccessory(st)) {
                        elara.getAccessoryInventory().setStack(slot++, st);
                    }
                }
            }
        }
    }

    private static void finishRun(ActiveRun run, String outcome) {
        double secs = Math.max(0.05, run.elapsedTicks / 20.0);
        float endBossHp = run.boss.isAlive() ? run.boss.getHealth() : 0.0f;
        float bossDmgNet = Math.max(0.0f, run.bossMaxHp - endBossHp);
        double effectiveDps = run.observedBossDamage / secs;
        double form2Pct = (run.form2Ticks * 100.0) / Math.max(1, run.elapsedTicks);
        double clipRatio = run.hitsLanded > 0 ? (run.clippedHits * 100.0 / run.hitsLanded) : 0.0;
        String line = String.format(
            "[ELARA-BENCH] RESULT boss=%s tier=%s outcome=%s time=%.1fs bossHp=%.0f/%.0f(%.0f%%) totalDmg=%.0f netDmg=%.0f effDPS=%.1f elaraHp=%.1f/%.0f(min=%.1f) form2=%.0f%% dodges=%d skills=%d hits=%d crits=%d capClipped=%d(%.0f%%)",
            run.job.bossId(), run.job.gearTier(), outcome, secs,
            endBossHp, run.bossMaxHp, (endBossHp * 100.0 / Math.max(1.0f, run.bossMaxHp)),
            run.observedBossDamage, bossDmgNet, effectiveDps,
            run.elara.isAlive() ? run.elara.getHealth() : 0.0f, run.elaraMaxHp, run.minElaraHp,
            form2Pct, run.dodges, run.skillsCast, run.hitsLanded, run.crits, run.clippedHits, clipRatio
        );
        report(run.job, line);
        cleanupRun(run);
    }

    private static void cleanupRun(ActiveRun run) {
        ElaraCombatEngine.setTelemetry(run.elara.getUuid(), null);
        if (!run.elara.isRemoved()) run.elara.discard();
        if (!run.boss.isRemoved()) run.boss.discard();
    }

    private static void buildArenaPlatform(ServerWorld sw, BlockPos center, int radius) {
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                m.set(center.getX() + dx, center.getY(), center.getZ() + dz);
                sw.setBlockState(m, Blocks.SMOOTH_STONE.getDefaultState(), 2);
                for (int dy = 1; dy <= 12; dy++) {
                    m.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (!sw.getBlockState(m).isAir()) {
                        sw.setBlockState(m, Blocks.AIR.getDefaultState(), 2);
                    }
                }
            }
        }
    }

    private static void report(BenchJob job, String msg) {
        LOGGER.info(msg);
        if (job.reporter() != null) {
            try { job.reporter().accept(msg); } catch (Throwable ignored) {}
        }
    }
}
