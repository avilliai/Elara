package xyz.apollodorus.elara.combat;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.ai.DynamicCompanionLines;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 「妈妈模式」 (Mom Mode) — Protective Co-op Support Suite with Independent Per-Buff Cooldowns!
 * Controlled by {@code behavior.momMode} (default ON, toggleable in Config Screen):
 * <ol>
 *   <li><b>Low-HP Full-Heal + Resistance</b> ({@code 150s} CD): Regeneration III (10s, restores to full HP) + Resistance II (12s) + food gift if hungry.</li>
 *   <li><b>Purify + Extinguish + 3s Negative Immunity</b> ({@code 35s} CD): strips all HARMFUL effects &amp; fire and shields against any new debuff/fire for 3 full seconds!</li>
 *   <li><b>Fall Protection</b> ({@code 25s} CD): catches falling players mid-air with Slow Falling (7s).</li>
 *   <li><b>Sprint Assist</b> ({@code 30s} CD): grants Speed I + Jump Boost I (12s) when sprinting continuously.</li>
 *   <li><b>In-Place Monster-Death Rescue</b> ({@code 180s} CD): cancels lethal monster damage in {@code ALLOW_DEATH} BEFORE drops/respawn,
 *       keeping 100% of items with ZERO conflict with {@code keepInventory} ON or OFF!</li>
 * </ol>
 * All spoken lines use natural, warm, natural daily companion dialogue.
 */
public final class MomModeSupport {
    private MomModeSupport() {}

    private static final Map<UUID, OwnerSupportState> STATES = new ConcurrentHashMap<>();

    private static final class OwnerSupportState {
        long healReadyTick = Long.MIN_VALUE / 2;
        long purifyReadyTick = Long.MIN_VALUE / 2;
        long purifyImmuneUntilTick = Long.MIN_VALUE / 2;
        long slowFallReadyTick = Long.MIN_VALUE / 2;
        long sprintReadyTick = Long.MIN_VALUE / 2;
        long reviveReadyTick = Long.MIN_VALUE / 2;
        long lastBuffSpeechTick = Long.MIN_VALUE / 2;
        int continuousSprintTicks = 0;
    }

    private static final String[] HEAL_LINES = {
        "喂！你血都快见底了，别硬扛啦，先缓口气慢慢回满~",
        "笨蛋怎么又残血了…慢点打，我帮你把血稳住，快吃口东西！",
        "吓死我了，血条都红啦！先往后退两步缓一缓~"
    };

    private static final String[] PURIFY_FIRE_LINES = {
        "着火啦别乱跑，我帮你扑灭！",
        "快停一下，身上烧起来了！好啦灭掉咯~"
    };

    private static final String[] PURIFY_DEBUFF_LINES = {
        "这负面状态看着就难受，帮你清干净啦，这几秒放心打~",
        "中招了吧，帮你把身上的坏状态清掉咯，小心点嘛~"
    };

    private static final String[] FALL_LINES = {
        "小心脚下！稳住啦，慢慢落下来，吓死我了…",
        "喂！怎么掉下去了呀，赶紧帮你托住~"
    };

    private static final String[] SPRINT_LINES = {
        "跑这么快，我也帮你加把劲~",
        "赶路辛苦啦，让你跑得轻快点~"
    };

    private static final String[] REVIVE_LINES = {
        "笨蛋！差点就来不及了…抓紧我，我把你拉回来啦，不许再这么逞强！",
        "吓死我了！不许就这么倒下啊…站稳点，我在这儿呢！"
    };

    /** Called every server tick from {@link ElaraEntity#tick()} when owner is alive in the same world. */
    public static void tick(ServerWorld sw, ElaraEntity elara) {
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        if (!b.momMode || elara == null || !elara.isAlive() || elara.isRemoved()) return;
        PlayerEntity ownerObj = elara.getOwner();
        if (!(ownerObj instanceof ServerPlayerEntity owner) || !owner.isAlive() || owner.isSpectator()) return;
        if (owner.getEntityWorld() != sw) return;

        long now = sw.getTime();
        OwnerSupportState st = STATES.computeIfAbsent(owner.getUuid(), k -> new OwnerSupportState());

        // 0. Active 3-second Purify Immunity Window (runs every tick so newly applied debuffs / fire vanish immediately!)
        if (now <= st.purifyImmuneUntilTick) {
            stripHarmfulEffects(owner);
            if (owner.isOnFire()) owner.extinguish();
            if ((now & 3L) == 0L) {
                sw.spawnParticles(new DustParticleEffect(0xA8F0FF, 0.85f),
                    owner.getX(), owner.getY() + 1.0, owner.getZ(), 2, 0.45, 0.45, 0.45, 0.01);
            }
        }

        double distSq = elara.squaredDistanceTo(owner);
        if (distSq > 36.0 * 36.0) {
            st.continuousSprintTicks = 0;
            return;
        }

        // 1. Fall Safety — Slow Falling (checked every tick for instant zero-latency catch!)
        if (!owner.isCreative() && !owner.getAbilities().flying && !owner.isOnGround()
                && !owner.isGliding() && !owner.isTouchingWater()
                && owner.fallDistance >= 4.0f && owner.getVelocity().y < -0.42
                && !owner.hasStatusEffect(StatusEffects.SLOW_FALLING)
                && now >= st.slowFallReadyTick) {
            st.slowFallReadyTick = now + Math.max(3, b.momSlowFallCooldownSeconds) * 20L;
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 140, 0, false, false, true));
            sw.spawnParticles(ParticleTypes.CLOUD, owner.getX(), owner.getY() + 0.1, owner.getZ(), 10, 0.45, 0.1, 0.45, 0.04);
            sw.spawnParticles(ParticleTypes.END_ROD, owner.getX(), owner.getY() + 0.3, owner.getZ(), 6, 0.4, 0.15, 0.4, 0.02);
            ElaraCombatEngine.playSfx(sw, owner.getX(), owner.getY(), owner.getZ(),
                SoundEvents.ENTITY_PHANTOM_FLAP, SoundCategory.PLAYERS, 0.75f, 1.55f);
            speakThrottled(elara, st, now, "mom_fall", "玩家从高处坠落，你瞬间给他套上缓降托住他");
        }

        // 2. Sprint Assist — Speed + Jump Boost after ~1s of real sprinting (duration slightly exceeds CD for seamless zero-bounce FOV!)
        if (owner.isSprinting() && !owner.isSubmergedInWater()) {
            st.continuousSprintTicks++;
            if (st.continuousSprintTicks >= 20 && now >= st.sprintReadyTick) {
                int cdTicks = Math.max(3, b.momSprintBuffCooldownSeconds) * 20;
                int durTicks = Math.max(240, cdTicks + 40);
                st.sprintReadyTick = now + cdTicks;
                st.continuousSprintTicks = 0;
                owner.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, durTicks, 0, false, false, true));
                owner.addStatusEffect(new StatusEffectInstance(StatusEffects.JUMP_BOOST, durTicks, 0, false, false, true));
                sw.spawnParticles(ParticleTypes.CLOUD, owner.getX(), owner.getY() + 0.2, owner.getZ(), 6, 0.35, 0.1, 0.35, 0.03);
                ElaraCombatEngine.playSfx(sw, owner.getX(), owner.getY(), owner.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.55f, 1.75f);
                if (now - st.lastBuffSpeechTick >= 600L) {
                    speakThrottled(elara, st, now, "mom_sprint", "玩家正在全力奔跑赶路，你顺手给他加了速度与跳跃提升");
                }
            }
        } else {
            st.continuousSprintTicks = 0;
        }

        // Check Health & Purify every 5 ticks
        if ((now % 5L) != 0L) return;

        // 3. Purify + Extinguish + 3s Negative-Effect Immunity (independent 35s CD)
        if (now >= st.purifyReadyTick) {
            boolean burning = owner.isOnFire();
            boolean hasHarmful = hasAnyHarmfulEffect(owner);
            if (burning || hasHarmful) {
                st.purifyReadyTick = now + Math.max(5, b.momPurifyCooldownSeconds) * 20L;
                st.purifyImmuneUntilTick = now + 60L; // 3 full seconds immunity!
                stripHarmfulEffects(owner);
                if (burning) {
                    owner.extinguish();
                    owner.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, 70, 0, false, false, true));
                }
                sw.spawnParticles(new DustParticleEffect(0x88E8FF, 1.3f), owner.getX(), owner.getY() + 1.0, owner.getZ(), 18, 0.55, 0.65, 0.55, 0.04);
                sw.spawnParticles(ParticleTypes.SPLASH, owner.getX(), owner.getY() + 1.0, owner.getZ(), 14, 0.45, 0.5, 0.45, 0.08);
                ElaraCombatEngine.playSfx(sw, owner.getX(), owner.getY(), owner.getZ(),
                    burning ? SoundEvents.BLOCK_FIRE_EXTINGUISH : SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE,
                    SoundCategory.PLAYERS, 0.85f, 1.55f);
                speakThrottled(elara, st, now,
                    burning ? "mom_purify_fire" : "mom_purify_debuff",
                    burning ? "玩家身上着火了，你帮他迅速扑灭" : "玩家中了负面状态，你帮他净化清除并护住3秒");
            }
        }

        // 4. Low-HP Full-Heal Regeneration + Resistance (independent 150s CD!)
        float lowThreshold = Math.max(8.0f, owner.getMaxHealth() * 0.42f);
        if (!owner.isCreative() && owner.getHealth() <= lowThreshold && now >= st.healReadyTick) {
            st.healReadyTick = now + Math.max(10, b.momHealCooldownSeconds) * 20L;
            // Regeneration III (amp=2) heals 1 HP every 12 ticks -> 240 ticks (12s) = 20 HP full heal!
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 240, 2, false, false, true));
            owner.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 240, 1, false, false, true));
            // Also pass best edible food from backpack if player is hungry
            if (owner.getHungerManager().getFoodLevel() <= 14) {
                giveEmergencyFood(elara, owner);
            }
            sw.spawnParticles(ParticleTypes.HEART, owner.getX(), owner.getY() + 1.5, owner.getZ(), 6, 0.45, 0.35, 0.45, 0.03);
            sw.spawnParticles(new DustParticleEffect(0xFFE082, 1.25f), owner.getX(), owner.getY() + 1.0, owner.getZ(), 18, 0.55, 0.5, 0.55, 0.03);
            ElaraCombatEngine.playSfx(sw, owner.getX(), owner.getY(), owner.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.9f, 1.5f);
            speakThrottled(elara, st, now, "mom_heal", "玩家血量很低快见底了，你心疼又着急地帮他套上满血回复和抗性");
        }
    }

    /**
     * Hooked into {@link net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents#ALLOW_DEATH}.
     * Returns {@code true} if the lethal monster attack was intercepted and the player was revived in-place
     * (caller should then return {@code false} from {@code ALLOW_DEATH} to cancel death cleanly with ZERO item loss
     * and ZERO conflict with {@code keepInventory}!).
     */
    public static boolean tryRescueFromMonsterDeath(ServerPlayerEntity player, DamageSource source) {
        if (player == null || player.isSpectator() || player.isCreative()) return false;
        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        if (!b.momMode) return false;
        if (source == null || source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        if (!isMonsterAttack(source)) return false;
        if (!(player.getEntityWorld() instanceof ServerWorld sw)) return false;

        // Locate an alive Elara owned by this player in the same world
        ElaraEntity savior = null;
        double bestSq = Double.MAX_VALUE;
        for (ElaraEntity comp : ElaraEntity.ACTIVE) {
            if (comp.isRemoved() || !comp.isAlive() || !comp.isOwner(player)) continue;
            if (comp.getEntityWorld() != sw) continue;
            double d = comp.squaredDistanceTo(player);
            if (d < bestSq) { bestSq = d; savior = comp; }
        }
        if (savior == null || bestSq > 64.0 * 64.0) return false;

        long now = sw.getTime();
        OwnerSupportState st = STATES.computeIfAbsent(player.getUuid(), k -> new OwnerSupportState());
        if (now < st.reviveReadyTick) return false;
        st.reviveReadyTick = now + Math.max(15, b.momReviveCooldownSeconds) * 20L;

        // Cancel death cleanly in-place — items, armor, trinkets, XP remain 100% untouched regardless of keepInventory!
        player.setHealth(Math.max(10.0f, player.getMaxHealth() * 0.65f));
        player.extinguish();
        stripHarmfulEffects(player);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 160, 2, false, false, true));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 80, 3, false, false, true));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.ABSORPTION, 180, 1, false, false, true));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, 160, 0, false, false, true));

        // Push surrounding monsters safely back so they can't immediately double-tap the player
        Vec3d pPos = player.getEntityPos();
        for (Entity e : sw.getOtherEntities(player, player.getBoundingBox().expand(5.5),
                x -> x instanceof HostileEntity && x.isAlive())) {
            Vec3d push = e.getEntityPos().subtract(pPos).multiply(1.0, 0.0, 1.0);
            if (push.lengthSquared() < 1e-4) push = new Vec3d(1, 0, 0);
            e.setVelocity(push.normalize().multiply(1.35).add(0, 0.42, 0));
            e.velocityDirty = true;
        }

        // Bring Elara cleanly right in front of the player's eyes so the cinematic rescue shot frames her catching you!
        Vec3d look = player.getRotationVector().multiply(1.0, 0.0, 1.0);
        if (look.lengthSquared() < 1e-4) look = new Vec3d(0, 0, 1);
        look = look.normalize();
        Vec3d rescuePos = pPos.add(look.multiply(1.55));
        if (!sw.isSpaceEmpty(savior, savior.getDimensions(savior.getPose()).getBoxAt(rescuePos))) {
            rescuePos = pPos.add(look.multiply(1.10));
        }
        savior.getNavigation().stop();
        savior.setVelocity(Vec3d.ZERO);
        savior.requestTeleport(rescuePos.x, pPos.y, rescuePos.z);
        ElaraCombatEngine.facePoint(savior, player.getEyePos());
        savior.playAnim(ElaraEntity.ANIM_RESCUE_CATCH, 34);

        // Dramatic Golden-Starlight Cinematic Letterbox Rescue Shot (1.7s, full resistance & knockback shield active!)
        xyz.apollodorus.elara.platform.ElaraPlatform.sendToPlayer(player, new xyz.apollodorus.elara.net.CinematicPayload(
            savior.getId(), xyz.apollodorus.elara.net.CinematicPayload.SCENE_DEATH_REVIVE, 34, 1.46f, -9.5f, 2.4f, true));

        sw.spawnParticles(ParticleTypes.TOTEM_OF_UNDYING, pPos.x, pPos.y + 1.0, pPos.z, 40, 0.6, 0.8, 0.6, 0.35);
        sw.spawnParticles(new DustParticleEffect(0xFFE082, 1.5f), pPos.x, pPos.y + 1.0, pPos.z, 24, 0.8, 0.6, 0.8, 0.05);
        ElaraCombatEngine.playSfx(sw, pPos.x, pPos.y, pPos.z,
            SoundEvents.ITEM_TOTEM_USE, SoundCategory.PLAYERS, 0.85f, 1.15f);
        DynamicCompanionLines.speak(savior, "mom_revive", "玩家被怪物打到濒死，你冲上前接住并把怪物震开原地救回了他，又后怕又心疼");
        return true;
    }

    private static boolean isMonsterAttack(DamageSource source) {
        Entity attacker = source.getAttacker();
        if (attacker instanceof LivingEntity le && !(le instanceof PlayerEntity) && !(le instanceof ElaraEntity)) {
            return true;
        }
        Entity direct = source.getSource();
        if (direct instanceof LivingEntity le && !(le instanceof PlayerEntity) && !(le instanceof ElaraEntity)) {
            return true;
        }
        if (direct instanceof ProjectileEntity proj) {
            Entity owner = proj.getOwner();
            if (owner instanceof LivingEntity le && !(le instanceof PlayerEntity) && !(le instanceof ElaraEntity)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAnyHarmfulEffect(ServerPlayerEntity player) {
        for (StatusEffectInstance inst : player.getStatusEffects()) {
            if (inst.getEffectType().value().getCategory() == StatusEffectCategory.HARMFUL) {
                return true;
            }
        }
        return false;
    }

    private static void stripHarmfulEffects(ServerPlayerEntity player) {
        List<RegistryEntry<StatusEffect>> toRemove = null;
        for (StatusEffectInstance inst : player.getStatusEffects()) {
            if (inst.getEffectType().value().getCategory() == StatusEffectCategory.HARMFUL) {
                if (toRemove == null) toRemove = new ArrayList<>();
                toRemove.add(inst.getEffectType());
            }
        }
        if (toRemove != null) {
            for (RegistryEntry<StatusEffect> eff : toRemove) {
                player.removeStatusEffect(eff);
            }
        }
    }

    private static void giveEmergencyFood(ElaraEntity elara, ServerPlayerEntity sp) {
        var inv = elara.getInventory();
        int bestSlot = -1;
        double bestScore = -1.0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (st.isEmpty()) continue;
            FoodComponent f = st.get(DataComponentTypes.FOOD);
            if (f == null || st.isOf(Items.ROTTEN_FLESH) || st.isOf(Items.SPIDER_EYE) || st.isOf(Items.PUFFERFISH)) continue;
            double sc = (st.isOf(Items.ENCHANTED_GOLDEN_APPLE) || st.isOf(Items.GOLDEN_APPLE))
                ? 200.0 : (f.nutrition() + f.saturation());
            if (sc > bestScore) { bestScore = sc; bestSlot = i; }
        }
        if (bestSlot >= 0) {
            ItemStack gift = inv.removeStack(bestSlot, 1);
            sp.giveItemStack(gift);
        }
    }

    private static void speakThrottled(ElaraEntity elara, OwnerSupportState st, long now, String eventKey, String hint) {
        if (now - st.lastBuffSpeechTick < 140L) return;
        st.lastBuffSpeechTick = now;
        DynamicCompanionLines.speak(elara, eventKey, hint);
    }
}
