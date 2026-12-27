package xyz.apollodorus.elara.entity.goal;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;
import xyz.apollodorus.elara.combat.AstralAbilities;
import xyz.apollodorus.elara.combat.ElaraCombatEngine;
import xyz.apollodorus.elara.combat.StarlightAbilities;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.ItemAppraiser;
import xyz.apollodorus.elara.item.ModItems;
import xyz.apollodorus.elara.modpack.FakePlayerBridge;
import xyz.apollodorus.elara.modpack.LearnedKnowledgeStore;
import xyz.apollodorus.elara.modpack.ModpackIntrospector;

import java.util.EnumSet;

/**
 * Elara's dual-form Starlight combat controller:
 * <ul>
 *   <li><b>Form 1 (晨星形态 · Dawnstar)</b>: wields 「星铃法杖」 (or a stronger player-gifted weapon),
 *       kites agilely around hostiles, and weaves 1A/2A/3A/4A Starlight combos + Skill E 「星纱庇护」.</li>
 *   <li><b>Form 2 (星穹觉醒 · Astral Sovereign)</b>: floats gracefully in mid-air with open hands,
 *       uses Aerial Star-Step to maintain vantage, and unleashes 1A/2A/3A/4A Constellation combos
 *       + Skill E 「星河审判」 consuming held 星辉印记.</li>
 * </ul>
 */
public class ElaraAttackGoal extends Goal {
    private final ElaraEntity elara;
    private LivingEntity target;
    private int rangedCd;
    private int comboStep;
    private int repathCd;
    private boolean lastFormTwo;
    private int strafeCd;
    private int strafeFlipCd;
    private int strafeDir = 1;
    private int idleAttackTicks;
    private boolean fleeing;
    private int fleeTicks;
    private long standFightUntil;

    public ElaraAttackGoal(ElaraEntity elara) {
        this.elara = elara;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    @Override
    public boolean canStart() {
        LivingEntity t = elara.getTarget();
        if (t == null || !t.isAlive()) return false;
        this.target = t;
        return true;
    }

    @Override
    public boolean shouldContinue() {
        LivingEntity t = elara.getTarget();
        if (t == null || !t.isAlive()) return false;
        this.target = t;
        return true;
    }

    @Override
    public void start() {
        this.rangedCd = 5;
        this.repathCd = 0;
        this.comboStep = 0;
        this.strafeCd = 0;
        this.strafeFlipCd = 4;
        this.fleeing = false;
        this.fleeTicks = 0;
        this.standFightUntil = 0;
        this.lastFormTwo = elara.isFormTwo();
        equipForForm(lastFormTwo);
        if (elara.getEntityWorld() instanceof ServerWorld sw && target != null && target.isAlive()) {
            ElaraCombatEngine.tryIntroStarfall(sw, elara, target);
        }
    }

    @Override
    public void stop() {
        this.target = null;
        elara.getNavigation().stop();
    }

    @Override
    public boolean shouldRunEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (target == null || !(elara.getEntityWorld() instanceof ServerWorld sw)) return;
        // Hold posture and gaze toward the beacon spot while winding up a Form 2 Star-Step teleport!
        if (ElaraCombatEngine.isTeleportWindingUp(elara, sw.getTime())) {
            elara.getNavigation().stop();
            return;
        }
        elara.getLookControl().lookAt(target, 30f, 30f);

        ElaraConfig.Behavior b = ConfigManager.get().behavior;
        boolean formTwo = elara.isFormTwo();
        if (formTwo != lastFormTwo) {
            lastFormTwo = formTwo;
            comboStep = 0;
            equipForForm(formTwo);
        }

        double maxRange = formTwo ? b.form2AttackDistance : b.rangedMaxDistance;
        int nearby = countNearbyHostiles();
        double preferred = Math.max(3.5, formTwo ? maxRange * 0.48 : (nearby >= 3 ? maxRange * 0.78 : maxRange * 0.58));
        double dist = elara.distanceTo(target);
        boolean canSee = elara.canSee(target);

        if (!formTwo) {
            kiteFormOne(target, b, dist, canSee);
        } else {
            double moveSpeed = b.moveSpeed * 1.35;
            boolean mustApproach = dist > preferred + 1.2 || (!canSee && dist > preferred);
            if (mustApproach && ElaraCombatEngine.tryFormTwoStarStep(elara, target)) {
                dist = elara.distanceTo(target);
                canSee = elara.canSee(target);
                idleAttackTicks = 0;
            } else if (mustApproach) {
                if (--repathCd <= 0) { repathCd = 8; elara.getNavigation().startMovingTo(target, moveSpeed); }
            } else if (dist < preferred - 1.5) {
                if (--repathCd <= 0) { repathCd = 10; backAway(target, moveSpeed, preferred); }
            } else if (--strafeCd <= 0) {
                strafeCd = 8 + elara.getRandom().nextInt(8);
                if (--strafeFlipCd <= 0) { strafeFlipCd = 3 + elara.getRandom().nextInt(4); strafeDir = -strafeDir; }
                strafeAround(target, moveSpeed * 0.85, true);
            }
            if (++idleAttackTicks > 35) {
                if (ElaraCombatEngine.tryFormTwoStarStep(elara, target)) {
                    dist = elara.distanceTo(target);
                    canSee = elara.canSee(target);
                    idleAttackTicks = 0;
                } else {
                    elara.getNavigation().startMovingTo(target, moveSpeed);
                }
                if (idleAttackTicks > 55) idleAttackTicks = 0;
            }
        }

        boolean canAttack = formTwo || !fleeing || elara.getNavigation().isIdle();
        if (rangedCd > 0) { rangedCd--; return; }
        if (canAttack && dist <= maxRange && canSee) {
            // If carrying a modded gun/wand in Form 1, prioritize firing it via FakePlayerBridge!
            if (!formTwo) {
                ItemStack moddedGun = ModpackIntrospector.findAndEquipModdedRanged(elara);
                if (!moddedGun.isEmpty()) {
                    String gid = Registries.ITEM.getId(moddedGun.getItem()).toString();
                    var learned = LearnedKnowledgeStore.get(gid);
                    int fireCd = learned != null ? learned.intervalTicks : 12;
                    boolean charge = learned != null && "charge_release".equals(learned.mode);
                    if (FakePlayerBridge.useHeldItem(sw, elara, target, false, charge)) {
                        rangedCd = Math.max(4, fireCd);
                        elara.gainEnergy(b.energyPerHit);
                        elara.gainSkillEnergy(b.skillEnergyPerHit);
                        idleAttackTicks = 0;
                        return;
                    }
                }
            }
            rangedCd = Math.max(10, b.rangedIntervalTicks);
            double accEnergyRate = xyz.apollodorus.elara.modpack.AccessoryBridge.statsOf(elara).skillEnergyRate;
            // Autonomous Skill release powered by dedicated Skill Energy bar (星纱樱舞 / 星河夜樱审判)!
            if (elara.getSkillEnergy() >= b.skillEnergyCost && ElaraCombatEngine.tryCastSkill(sw, elara, target)) {
                elara.gainEnergy((int) Math.round(b.energyPerHit * 1.5 * accEnergyRate));
                idleAttackTicks = 0;
                return;
            }
            elara.swingHand(Hand.MAIN_HAND);
            if (!formTwo) {
                ItemStack held = elara.getEquippedStack(EquipmentSlot.MAINHAND);
                if (held.isOf(ModItems.STARBELL_STAFF)) {
                    elara.equipStack(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                }
            }
            castCombo(sw, formTwo);
            comboStep = (comboStep + 1) % (formTwo ? 6 : 5);
            elara.gainEnergy((int) Math.round(b.energyPerHit * accEnergyRate));
            elara.gainSkillEnergy((int) Math.round(b.skillEnergyPerHit * accEnergyRate));
            idleAttackTicks = 0;
        }
    }

    private void castCombo(ServerWorld sw, boolean formTwo) {
        if (formTwo) {
            switch (comboStep) {
                case 0 -> AstralAbilities.castCombo1(sw, elara, target);
                case 1 -> AstralAbilities.castCombo2(sw, elara, target);
                case 2 -> AstralAbilities.castCombo3(sw, elara, target);
                case 3 -> AstralAbilities.castCombo4(sw, elara, target);
                case 4 -> AstralAbilities.castCombo5(sw, elara, target);
                default -> AstralAbilities.castCombo6(sw, elara, target);
            }
        } else {
            switch (comboStep) {
                case 0 -> StarlightAbilities.castCombo1(sw, elara, target);
                case 1 -> StarlightAbilities.castCombo2(sw, elara, target);
                case 2 -> StarlightAbilities.castCombo3(sw, elara, target);
                case 3 -> StarlightAbilities.castCombo4(sw, elara, target);
                default -> StarlightAbilities.castCombo5(sw, elara, target);
            }
        }
    }

    private void kiteFormOne(LivingEntity target, ElaraConfig.Behavior b, double dist, boolean canSee) {
        double nearestSq = nearestHostileSq();
        double fleeDist = 4.8, safeDist = 7.8;
        long now = elara.getEntityWorld().getTime();
        if (now < standFightUntil) {
            fleeing = false;
            elara.getNavigation().stop();
            faceEntity(target);
            return;
        }
        if (nearestSq < fleeDist * fleeDist) fleeing = true;
        else if (nearestSq > safeDist * safeDist) fleeing = false;

        if (fleeing) {
            if (++fleeTicks > 65) {
                fleeTicks = 0;
                standFightUntil = now + 50;
                fleeing = false;
                elara.getNavigation().stop();
                faceEntity(target);
                return;
            }
            if (--repathCd <= 0) { repathCd = 6; fleeAway(b.moveSpeed * 1.32); }
        } else {
            fleeTicks = 0;
            if (dist > b.rangedMaxDistance || !canSee) {
                if (--repathCd <= 0) { repathCd = 12; elara.getNavigation().startMovingTo(target, b.moveSpeed); }
            } else {
                elara.getNavigation().stop();
                faceEntity(target);
            }
        }
    }

    private void fleeAway(double speed) {
        Vec3d away = Vec3d.ZERO;
        for (Entity e : elara.getEntityWorld().getOtherEntities(elara, elara.getBoundingBox().expand(10.0),
                x -> x instanceof HostileEntity && x.isAlive())) {
            Vec3d d = elara.getEntityPos().subtract(e.getEntityPos());
            double len = d.length();
            if (len > 1e-3) away = away.add(d.multiply(1.0 / (len * len)));
        }
        if (away.lengthSquared() < 1e-6) return;
        away = away.normalize();
        elara.getNavigation().startMovingTo(elara.getX() + away.x * 8.0, elara.getY(), elara.getZ() + away.z * 8.0, speed);
    }

    private void backAway(LivingEntity target, double speed, double preferred) {
        Vec3d toComp = elara.getEntityPos().subtract(target.getEntityPos());
        Vec3d dir = toComp.lengthSquared() < 1e-3 ? new Vec3d(1, 0, 0) : toComp.normalize();
        elara.getNavigation().startMovingTo(elara.getX() + dir.x * (preferred + 1.0), elara.getY(), elara.getZ() + dir.z * (preferred + 1.0), speed);
    }

    private void strafeAround(LivingEntity target, double speed, boolean formTwo) {
        Vec3d toComp = elara.getEntityPos().subtract(target.getEntityPos());
        double r = Math.max(3.0, Math.hypot(toComp.x, toComp.z));
        double ang = Math.atan2(toComp.z, toComp.x) + strafeDir * (formTwo ? 0.9 : 0.7);
        elara.getNavigation().startMovingTo(target.getX() + Math.cos(ang) * r, elara.getY(), target.getZ() + Math.sin(ang) * r, speed);
    }

    private void faceEntity(LivingEntity target) {
        double dx = target.getX() - elara.getX(), dz = target.getZ() - elara.getZ();
        if (dx * dx + dz * dz < 1e-4) return;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        elara.setYaw(yaw);
        elara.setBodyYaw(yaw);
        elara.setHeadYaw(yaw);
        elara.getLookControl().lookAt(target, 30f, 30f);
    }

    private double nearestHostileSq() {
        double best = Double.MAX_VALUE;
        for (Entity e : elara.getEntityWorld().getOtherEntities(elara, elara.getBoundingBox().expand(16.0),
                x -> x instanceof HostileEntity && x.isAlive())) {
            best = Math.min(best, elara.squaredDistanceTo(e));
        }
        return best;
    }

    private int countNearbyHostiles() {
        return elara.getEntityWorld().getOtherEntities(elara, elara.getBoundingBox().expand(8.0),
            e -> e instanceof HostileEntity && e.isAlive()).size();
    }

    private void equipForForm(boolean formTwo) {
        if (formTwo) {
            elara.emptyMainHand();
            return;
        }
        elara.equipBestCombatWeapon();
    }
}
