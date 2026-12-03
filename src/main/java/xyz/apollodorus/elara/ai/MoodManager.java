package xyz.apollodorus.elara.ai;

import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.*;

/**
 * Drives Elara's situational awareness, proactive voice/remarks, silence-awareness,
 * and ticks {@link CompanionPlanner} for fast-model autonomous co-op play.
 */
public final class MoodManager {
    private MoodManager() {}

    private static long tick;
    private static final Map<UUID, State> STATES = new HashMap<>();

    private static final class State {
        long lastSpoke = Long.MIN_VALUE / 2;
        long lastEventSpoke = Long.MIN_VALUE / 2;
        long lastPlayerChatTick = Long.MIN_VALUE / 2;
        String biome;
        boolean night, hostiles, raining, thundering;
        boolean wasInDark, wasHigh, wasUnderwater, wasNearVillage;
        boolean ownerLow, selfLow;
        boolean pMining, pBuilding, pFishing;
        final Set<String> visitedBiomes = new HashSet<>();
    }

    public static void onServerTick(MinecraftServer server) {
        tick++;
        if (tick % 20 != 0) return;

        ElaraConfig cfg = ConfigManager.get();
        if (ElaraMod.BRAIN == null) return;

        long minGap = (long) Math.max(10, cfg.behavior.proactiveMinSeconds) * 20L;
        long ambientPeriod = (long) Math.max(5, cfg.behavior.proactiveCheckSeconds) * 20L;
        boolean ambientWindow = tick % ambientPeriod < 20;

        for (ElaraEntity elara : ElaraEntity.ACTIVE) {
            if (elara.isRemoved() || !elara.isAlive()) continue;
            PlayerEntity owner = elara.getOwner();
            if (!(owner instanceof ServerPlayerEntity sp) || elara.squaredDistanceTo(owner) > 64.0 * 64.0) continue;

            // Tick fast-model autonomous play-together planner!
            CompanionPlanner.maybeThink(server, elara, sp, tick);

            if (!cfg.behavior.proactiveEnabled) continue;

            State s = STATES.computeIfAbsent(elara.getUuid(), k -> {
                State st = new State();
                st.lastPlayerChatTick = tick;
                return st;
            });

            String event = detect(elara, sp, s);
            if (event != null) {
                tryEventProactive(elara, event);
                continue;
            }

            if (countHostiles(elara) > 0 || owner.getHealth() <= 6.0f || elara.isFormTwo()) continue;

            long silence = tick - s.lastPlayerChatTick;
            long engagedTicks = (long) Math.max(20, cfg.behavior.engagedSeconds) * 20L;
            long coolingTicks = (long) Math.max(cfg.behavior.engagedSeconds + 1, cfg.behavior.coolingSeconds) * 20L;
            double chance = cfg.behavior.proactiveChance;
            long gap = minGap;
            if (silence >= coolingTicks) {
                chance *= Math.max(0.0, cfg.behavior.quietAmbientChanceScale);
                gap = minGap * 3;
            } else if (silence >= engagedTicks) {
                chance *= 0.4;
                gap = minGap * 2;
            }

            long longSilenceTicks = (long) Math.max(60, cfg.behavior.longSilenceMinSeconds) * 20L;
            if (ambientWindow && silence >= longSilenceTicks && (tick - s.lastSpoke) >= longSilenceTicks
                    && elara.getRandom().nextDouble() < cfg.behavior.longSilenceChance
                    && tryEventProactive(elara, ElaraConfig.pickOne(cfg.prompts.longSilence))) {
                continue;
            }

            if (tick - s.lastSpoke < gap || !ambientWindow) continue;
            if (elara.getRandom().nextDouble() > chance) continue;
            s.lastSpoke = tick;
            ElaraMod.BRAIN.proactive(elara, ElaraConfig.pickOne(cfg.prompts.ambientTopics));
        }
    }

    public static void notePlayerChatted(ElaraEntity elara) {
        if (elara == null) return;
        State s = STATES.computeIfAbsent(elara.getUuid(), k -> new State());
        s.lastPlayerChatTick = tick;
        s.lastSpoke = tick;
    }

    public static boolean tryEventProactive(ElaraEntity elara, String situation) {
        if (situation == null || situation.isBlank() || ElaraMod.BRAIN == null) return false;
        State s = STATES.computeIfAbsent(elara.getUuid(), k -> new State());
        long eventGap = (long) Math.max(10, ConfigManager.get().behavior.proactiveEventMinSeconds) * 20L;
        if (tick - s.lastEventSpoke < eventGap) return false;
        if (!ElaraMod.BRAIN.proactive(elara, situation)) return false;
        s.lastEventSpoke = tick;
        s.lastSpoke = tick;
        return true;
    }

    private static String detect(ElaraEntity elara, ServerPlayerEntity owner, State s) {
        long tod = elara.getEntityWorld().getTimeOfDay() % 24000L;
        boolean night = tod >= 13000 && tod < 23000;
        boolean hostiles = countHostiles(elara) > 0;
        String biome = elara.getEntityWorld().getBiome(elara.getBlockPos()).getKey().map(k -> k.getValue().getPath()).orElse("unknown");
        boolean raining = elara.getEntityWorld().isRaining();
        boolean thundering = elara.getEntityWorld().isThundering();

        boolean sky = elara.getEntityWorld().isSkyVisible(elara.getBlockPos());
        boolean inDark = elara.getEntityWorld().getLightLevel(elara.getBlockPos()) < 7 && !sky && elara.getBlockY() < 60;
        boolean high = elara.getBlockY() > 115 && sky;
        boolean underwater = elara.isSubmergedInWater();
        boolean nearVillage = !elara.getEntityWorld().getEntitiesByClass(VillagerEntity.class, elara.getBoundingBox().expand(20), e -> e.isAlive()).isEmpty();
        boolean creeperClose = !elara.getEntityWorld().getEntitiesByClass(CreeperEntity.class, elara.getBoundingBox().expand(4.5), e -> e.isAlive()).isEmpty();

        ItemStack held = owner.getMainHandStack();
        boolean pMining = held.isIn(ItemTags.PICKAXES);
        boolean pBuilding = held.getItem() instanceof BlockItem;
        boolean pFishing = held.isOf(Items.FISHING_ROD);

        boolean newBiome = s.biome != null && !biome.equals(s.biome);
        boolean newHostiles = hostiles && !s.hostiles;
        boolean nightfall = night && !s.night;
        boolean enteredVillage = nearVillage && !s.wasNearVillage;
        boolean rainStart = raining && !s.raining;
        boolean thunderStart = thundering && !s.thundering;
        boolean weatherClear = !raining && s.raining;
        boolean enteredDark = inDark && !s.wasInDark;
        boolean enteredHigh = high && !s.wasHigh;
        boolean enteredWater = underwater && !s.wasUnderwater;
        boolean startedMining = pMining && !s.pMining;
        boolean startedBuilding = pBuilding && !s.pBuilding;
        boolean startedFishing = pFishing && !s.pFishing;

        if (newBiome && s.visitedBiomes.add(biome)) MemoryStore.record(elara, "第一次一起来到 " + biome + "。");

        s.biome = biome; s.hostiles = hostiles; s.night = night;
        s.raining = raining; s.thundering = thundering;
        s.wasInDark = inDark; s.wasHigh = high; s.wasUnderwater = underwater; s.wasNearVillage = nearVillage;
        s.pMining = pMining; s.pBuilding = pBuilding; s.pFishing = pFishing;

        ElaraConfig.Prompts p = ConfigManager.get().prompts;

        boolean oLow = owner.getHealth() <= 6.0f;
        if (oLow && !s.ownerLow) { s.ownerLow = true; return ElaraConfig.pickOne(p.lowHealthOwner); }
        if (!oLow) s.ownerLow = false;

        boolean sLow = elara.getHealth() <= 8.0f;
        if (sLow && !s.selfLow) { s.selfLow = true; return ElaraConfig.pickOne(p.lowHealthSelf); }
        if (!sLow) s.selfLow = false;

        if (creeperClose) return ElaraConfig.pickOne(p.creeperClose);
        if (thunderStart) return ElaraConfig.pickOne(p.thunderStorm);
        if (newHostiles)  return ElaraConfig.pickOne(p.newHostiles);
        if (nightfall)    return ElaraConfig.pickOne(p.nightfall);
        if (enteredVillage && elara.getRandom().nextDouble() < 0.65) return ElaraConfig.pickOne(p.nearVillage);
        if (newBiome && elara.getRandom().nextDouble() < ConfigManager.get().behavior.newBiomeChance) {
            return ElaraConfig.pickOne(p.newBiome).replace("{biome}", biome);
        }
        if (enteredDark && !night && elara.getRandom().nextDouble() < 0.35) return ElaraConfig.pickOne(p.inDarkPlace);
        if (enteredHigh && elara.getRandom().nextDouble() < 0.4) return ElaraConfig.pickOne(p.highPlace);
        if (enteredWater && elara.getRandom().nextDouble() < 0.25) return ElaraConfig.pickOne(p.underwaterOrCave);
        if (startedMining && elara.getRandom().nextDouble() < 0.2) return ElaraConfig.pickOne(p.playerMining);
        if (startedBuilding && elara.getRandom().nextDouble() < 0.2) return ElaraConfig.pickOne(p.playerBuilding);
        if (startedFishing && elara.getRandom().nextDouble() < 0.25) return ElaraConfig.pickOne(p.playerFishing);
        if (rainStart) return ElaraConfig.pickOne(p.rainStart);
        if (weatherClear) return ElaraConfig.pickOne(p.weatherClear);
        return null;
    }

    private static int countHostiles(ElaraEntity elara) {
        return elara.getEntityWorld().getOtherEntities(elara, elara.getBoundingBox().expand(16.0), e -> e instanceof HostileEntity && e.isAlive()).size();
    }
}
