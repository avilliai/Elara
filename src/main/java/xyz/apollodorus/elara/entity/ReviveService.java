package xyz.apollodorus.elara.entity;

import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.combat.AbilityManager;
import xyz.apollodorus.elara.combat.ElaraCombatEngine;
import xyz.apollodorus.elara.item.ModItems;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Handles summon / capture / release / revive for 「同行怀表」 (Pocket Watch). */
public final class ReviveService {
    private ReviveService() {}

    private static final Map<UUID, Long> LAST_CAPTURE = new HashMap<>();
    private static final Map<UUID, Long> LAST_RELEASE = new HashMap<>();
    private static final long VOICE_COOLDOWN = 200L;

    public static ElaraEntity revive(ServerWorld world, ServerPlayerEntity owner) {
        DownedManager.Snapshot snap = DownedManager.getDowned(owner.getUuid());
        if (snap == null) return null;
        ElaraEntity elara = spawn(world, owner);
        if (elara == null) return null;
        restore(elara, owner, snap, false);
        DownedManager.clearDowned(owner.getUuid());
        starBurst(world, elara.getX(), elara.getY() + 1.0, elara.getZ(), false);
        speak(elara, "你刚刚不小心倒下，被对方叫回来了，带点庆幸和俏皮地打个招呼");
        return elara;
    }

    public static ElaraEntity release(ServerWorld world, ServerPlayerEntity owner) {
        DownedManager.Snapshot snap = DownedManager.getStored(owner.getUuid());
        if (snap == null) return null;
        ElaraEntity elara = spawn(world, owner);
        if (elara == null) return null;
        restore(elara, owner, snap, true);
        DownedManager.clearStored(owner.getUuid());
        starBurst(world, elara.getX(), elara.getY() + 1.0, elara.getZ(), false);

        long now = world.getTime();
        Long last = LAST_RELEASE.get(owner.getUuid());
        if (last == null || now - last > VOICE_COOLDOWN) {
            speak(elara, "你休息完回到他身边了，随性轻快地打个招呼");
            LAST_RELEASE.put(owner.getUuid(), now);
        }
        return elara;
    }

    public static ElaraEntity summonNew(ServerWorld world, ServerPlayerEntity owner) {
        ElaraEntity elara = spawn(world, owner);
        if (elara == null) return null;
        elara.setOwnerUuid(owner.getUuid());
        elara.setFollowing(true);
        elara.getInventory().addStack(new ItemStack(ModItems.STARBELL_STAFF));
        elara.equipSignatureWeapon();
        starBurst(world, elara.getX(), elara.getY() + 1.0, elara.getZ(), false);
        speak(elara, "你第一次来到这片方块世界见到他，用自然轻快又有点小机灵的语气打个招呼");
        return elara;
    }

    public static boolean capture(ServerPlayerEntity owner, ElaraEntity elara) {
        AbilityManager.endDomainFor(elara);
        elara.setFormTwo(false);
        elara.setNoGravity(false);
        DownedManager.setStored(owner.getUuid(), snapshotOf(elara));
        if (elara.getEntityWorld() instanceof ServerWorld sw) {
            starBurst(sw, elara.getX(), elara.getY() + 1.0, elara.getZ(), true);
        }
        long now = elara.getEntityWorld().getTime();
        Long last = LAST_CAPTURE.get(owner.getUuid());
        if (last == null || now - last > VOICE_COOLDOWN) {
            speak(elara, "对方让你先回去歇会儿啦，随口丢一句轻快的话（比如'行吧那我先去眯会儿~'）");
            LAST_CAPTURE.put(owner.getUuid(), now);
        }
        elara.discard();
        return true;
    }

    private static void starBurst(ServerWorld sw, double x, double y, double z, boolean fold) {
        sw.spawnParticles(new DustParticleEffect(0x82D4FF, 1.3f), x, y, z, 22, 0.45, 0.7, 0.45, 0.08);
        sw.spawnParticles(new DustParticleEffect(0xFFE082, 1.1f), x, y, z, 14, 0.4, 0.6, 0.4, 0.06);
        sw.spawnParticles(ParticleTypes.END_ROD, x, y, z, 12, 0.35, 0.6, 0.35, 0.05);
        ElaraCombatEngine.playSfx(sw, x, y, z,
            fold ? SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME : SoundEvents.BLOCK_BEACON_ACTIVATE,
            SoundCategory.PLAYERS, 0.75f, fold ? 1.45f : 1.25f);
    }

    private static ElaraEntity spawn(ServerWorld world, ServerPlayerEntity owner) {
        ElaraEntity elara = ElaraEntities.COMPANION.spawn(world, owner.getBlockPos(), SpawnReason.COMMAND);
        if (elara != null) {
            AbilityManager.endDomainFor(elara);
            elara.setFormTwo(false);
            elara.setNoGravity(false);
        }
        return elara;
    }

    private static DownedManager.Snapshot snapshotOf(ElaraEntity elara) {
        DownedManager.Snapshot snap = new DownedManager.Snapshot();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack worn = elara.getEquippedStack(slot);
            if (!worn.isEmpty()) snap.equipment.put(slot.getName(), Registries.ITEM.getId(worn.getItem()) + " " + worn.getCount());
        }
        snap.inventory = elara.exportInventory();
        snap.accessories = elara.exportAccessories();
        snap.affection = elara.getAffection();
        snap.energy = elara.getEnergy();
        snap.skillEnergy = elara.getSkillEnergy();
        snap.starSigils = elara.getStarSigils();
        snap.customDisplayName = elara.getCustomDisplayName();
        snap.skinF1 = elara.getSyncedSkinF1();
        snap.skinF2 = elara.getSyncedSkinF2();
        snap.health = elara.getHealth();
        snap.x = elara.getX(); snap.y = elara.getY(); snap.z = elara.getZ();
        BlockPos home = elara.getHomePos();
        if (home != null) { snap.hasHome = true; snap.homeX = home.getX(); snap.homeY = home.getY(); snap.homeZ = home.getZ(); }
        return snap;
    }

    private static void restore(ElaraEntity elara, ServerPlayerEntity owner, DownedManager.Snapshot snap, boolean restoreHealth) {
        elara.setOwnerUuid(owner.getUuid());
        elara.setFollowing(true);
        elara.setFormTwo(false);
        elara.setNoGravity(false);
        elara.setEnergy(snap.energy);
        elara.setSkillEnergy(snap.skillEnergy);
        elara.setStarSigils(snap.starSigils);
        if (snap.customDisplayName != null && !snap.customDisplayName.isBlank()) elara.setCustomDisplayName(snap.customDisplayName);
        if (snap.skinF1 != null && !snap.skinF1.isBlank()) elara.setSyncedSkinF1(snap.skinF1);
        if (snap.skinF2 != null && !snap.skinF2.isBlank()) elara.setSyncedSkinF2(snap.skinF2);
        elara.importInventory(snap.inventory);
        elara.importAccessories(snap.accessories);
        xyz.apollodorus.elara.modpack.AccessoryBridge.syncAndTick(elara);
        elara.setAffection(snap.affection);
        if (snap.hasHome) elara.setHomePos(new BlockPos(snap.homeX, snap.homeY, snap.homeZ));
        if (restoreHealth && snap.health > 0.0) elara.setHealth((float) Math.min(snap.health, elara.getMaxHealth()));
        if (snap.equipment != null) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                String data = snap.equipment.get(slot.getName());
                if (data != null) {
                    String[] kv = data.split(" ");
                    if (kv.length == 2) {
                        Item it = Registries.ITEM.get(Identifier.tryParse(kv[0]));
                        if (it != Items.AIR) {
                            try { elara.equipStack(slot, new ItemStack(it, Integer.parseInt(kv[1]))); } catch (NumberFormatException ignored) {}
                        }
                    }
                }
            }
        }
    }

    private static void speak(ElaraEntity elara, String situation) {
        if (ElaraMod.BRAIN != null) ElaraMod.BRAIN.proactive(elara, situation);
    }
}
