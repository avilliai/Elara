package xyz.apollodorus.elara.modpack;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.AxeItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ShieldItem;
import net.minecraft.item.SwordItem;
import net.minecraft.item.TridentItem;
import net.minecraft.nbt.AbstractNbtNumber;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.ItemAppraiser;
import xyz.apollodorus.elara.item.ModItems;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.20.1 Universal Modded Accessory Bridge (Fabric Trinkets, Curios API, Relics + Scarab Talisman,
 * Majrusz's Accessories + Ancient Scarab, L_Ender's Cataclysm Curios, Artifacts, Reliquary, Enigmatic Legacy).
 */
public final class AccessoryBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/accessories");
    public static final int MAX_ACTIVE_ACCESSORIES = 6;

    private static final Set<String> ACCESSORY_NAMESPACES = Set.of(
        "trinkets", "accessories", "artifacts", "relics", "curios", "things", "botania",
        "nameless_trinkets", "fancytrinkets", "lost_trinkets", "jewelry", "jewelcraft",
        "irons_jewelry", "rpg_series", "spell_power", "enigmaticlegacy", "enigmaticaddons",
        "l2hostility", "l2complements", "apotheosis", "apothic_attributes", "zenith",
        "majruszsaccessories", "bountifulbaubles", "charm", "baubles", "enhanced_accessories",
        "tiered", "forged", "aether", "malum", "simplyskills", "puffish_attributes",
        "reliquary", "raccompat", "rarcompat", "relics_compat", "celestisynth", "irons_spellbooks"
    );

    private static final Set<String> CATACLYSM_CURIO_PATHS = Set.of(
        "blazing_grips", "chitin_claw", "sticky_gloves", "sturdy_boots",
        "unbreakable_skull", "sandstorm_in_a_bottle", "necklace_of_the_desert"
    );

    private static final String[] ACCESSORY_PATH_KEYWORDS = {
        "ring", "amulet", "necklace", "pendant", "charm", "talisman", "trinket", "accessory",
        "bracelet", "bangle", "earring", "brooch", "badge", "emblem", "medallion", "relic",
        "artifact", "belt", "glove", "gauntlet", "cloak", "cape", "mantle", "scarf", "anklet",
        "tiara", "locket", "clover", "horseshoe", "scarab", "goggles", "snorkel", "flippers",
        "crystal_heart", "running_shoes", "cloud_in_a_bottle", "sandstorm_in_a_bottle",
        "obsidian_skull", "unbreakable_skull", "flame_pendant", "thorn_pendant", "shock_pendant",
        "panic_necklace", "cross_necklace", "vampiric_glove", "power_glove", "rage_glove",
        "feral_claws", "fire_gauntlet", "blazing_grips", "chitin_claw", "sticky_gloves",
        "sturdy_boots", "pocket_piston", "digging_claws", "charm_of", "band_of", "ancient_scarab",
        "scarab_talisman", "reflective_necklace", "reflection_necklace", "jellyfish_necklace",
        "shield_of_retaliation", "clot_of_time", "sphere_of_self_sacrifice", "roller_skate",
        "springy_boot", "cut_glass_boot", "amphibian_boot", "magma_walker", "aqua_walker",
        "shadow_glaive", "soul_devourer", "stellar_catalyst", "delay_ring", "bastion_ring",
        "slimy_heart", "phoenix_down", "angelic_feather", "kraken_shell", "salamander_eye",
        "witherless_rose", "mercy_cross", "idol_of", "lucky_rock", "adventurer_kit",
        "secret_ingredient", "golden_dice", "swimmer_guide", "miner_guide", "white_flag"
    };

    private static final Pattern PLUS_LEVEL_PATTERN = Pattern.compile("(?:\\+|Lv\\.?|Tier\\s*|阶|级|★)(\\d{1,2})", Pattern.CASE_INSENSITIVE);
    private static final Pattern STAT_LINE_PATTERN = Pattern.compile(
        "([+\\-]?\\d+(?:\\.\\d+)?)\\s*(%?)\\s*(攻击力?|伤害|暴击率?|暴击伤害|爆伤|吸血|生命偷取|护甲|防御|韧性|减伤|免伤|反伤|荆棘|闪避|移速|速度|最大生命|生命值?|血量|法术强度|法强|技能冷却|充能|attack(?:\\s*damage)?|damage|crit(?:ical)?\\s*chance|crit(?:ical)?\\s*damage|lifesteal|life\\s*steal|armor|toughness|damage\\s*reduction|thorns|dodge|evasion|speed|health|spell\\s*power|haste|cooldown)",
        Pattern.CASE_INSENSITIVE
    );

    public record AppliedAttr(EntityAttribute attr, UUID modUuid) {}

    public static final class AccessoryCombatStats {
        public static final AccessoryCombatStats EMPTY = new AccessoryCombatStats();

        public double bonusFlatDamage = 0.0;
        public double damageMultiplier = 0.0;
        public double critChance = 0.0;
        public double critDamageBonus = 0.0;
        public double lifestealRatio = 0.0;
        public double damageReduction = 0.0;
        public double thornsRatio = 0.0;
        public double dodgeBonus = 0.0;
        public double skillEnergyRate = 1.0;
        public boolean cureHarmfulEffects = false;
        public boolean fireAttack = false;
        public boolean panicSpeedOnHurt = false;
        public final Map<StatusEffect, Integer> passiveEffectAmps = new LinkedHashMap<>();
        public final Set<StatusEffect> passiveEffects = new LinkedHashSet<>();
        public final List<OnHitEffectSpec> onHitEffects = new ArrayList<>();
        public final List<String> activeNames = new ArrayList<>();

        public record OnHitEffectSpec(StatusEffect effect, int duration, int amplifier, double chance) {}

        void clampAll() {
            bonusFlatDamage = Math.max(0.0, Math.min(40.0, bonusFlatDamage));
            damageMultiplier = Math.max(0.0, Math.min(1.50, damageMultiplier));
            critChance = Math.max(0.0, Math.min(0.65, critChance));
            critDamageBonus = Math.max(0.0, Math.min(1.50, critDamageBonus));
            lifestealRatio = Math.max(0.0, Math.min(0.30, lifestealRatio));
            damageReduction = Math.max(0.0, Math.min(0.45, damageReduction));
            thornsRatio = Math.max(0.0, Math.min(0.55, thornsRatio));
            dodgeBonus = Math.max(0.0, Math.min(0.20, dodgeBonus));
            skillEnergyRate = Math.max(1.0, Math.min(1.75, skillEnergyRate));
        }

        public String compactSummary() {
            if (activeNames.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            sb.append("饰品[").append(activeNames.size()).append("/").append(MAX_ACTIVE_ACCESSORIES).append("]: ");
            int shown = Math.min(3, activeNames.size());
            for (int i = 0; i < shown; i++) {
                if (i > 0) sb.append("、");
                sb.append(activeNames.get(i));
            }
            if (activeNames.size() > shown) sb.append("等");
            List<String> perks = new ArrayList<>();
            if (bonusFlatDamage >= 0.5) perks.add(String.format("+%.1f攻", bonusFlatDamage));
            if (damageMultiplier >= 0.02) perks.add(String.format("+%d%%伤", (int) Math.round(damageMultiplier * 100)));
            if (critChance >= 0.02) perks.add(String.format("暴击%d%%", (int) Math.round(critChance * 100)));
            if (lifestealRatio >= 0.02) perks.add(String.format("吸血%d%%", (int) Math.round(lifestealRatio * 100)));
            if (damageReduction >= 0.02) perks.add(String.format("减伤%d%%", (int) Math.round(damageReduction * 100)));
            if (dodgeBonus >= 0.02) perks.add(String.format("闪避+%d%%", (int) Math.round(dodgeBonus * 100)));
            if (thornsRatio >= 0.05) perks.add(String.format("反伤%d%%", (int) Math.round(thornsRatio * 100)));
            if (!perks.isEmpty()) sb.append(" (").append(String.join(" ", perks)).append(")");
            return sb.toString();
        }
    }

    private static final Map<UUID, Set<AppliedAttr>> APPLIED_ATTRS = new ConcurrentHashMap<>();
    private static final Map<UUID, AccessoryCombatStats> CACHED_STATS = new ConcurrentHashMap<>();

    private static volatile boolean reflectionInit = false;
    private static Class<?> trinketInterface;
    private static Method trinketsApiGetTrinket;
    private static Class<?> curioItemInterface;
    private static Class<?> curioSlotContextClass;
    private static Constructor<?> curioSlotContextCtor;
    private static Class<?> relicItemInterface;

    private AccessoryBridge() {}

    private static void ensureReflectionInit() {
        if (reflectionInit) return;
        reflectionInit = true;
        try {
            Class<?> api = Class.forName("dev.emi.trinkets.api.TrinketsApi");
            trinketInterface = Class.forName("dev.emi.trinkets.api.Trinket");
            trinketsApiGetTrinket = api.getMethod("getTrinket", net.minecraft.item.Item.class);
        } catch (Throwable ignored) {}
        try {
            curioItemInterface = Class.forName("top.theillusivec4.curios.api.type.capability.ICurioItem");
            curioSlotContextClass = Class.forName("top.theillusivec4.curios.api.SlotContext");
            curioSlotContextCtor = curioSlotContextClass.getConstructor(String.class, LivingEntity.class, int.class, boolean.class, boolean.class);
        } catch (Throwable ignored) {}
        try {
            relicItemInterface = Class.forName("it.hurts.sskirillss.relics.api.relics.IRelicItem");
        } catch (Throwable ignored) {}
    }

    public static AccessoryCombatStats statsOf(ElaraEntity elara) {
        return elara == null ? AccessoryCombatStats.EMPTY : CACHED_STATS.getOrDefault(elara.getUuid(), AccessoryCombatStats.EMPTY);
    }

    public static String activeSummary(ElaraEntity elara) { return statsOf(elara).compactSummary(); }

    public static void cleanup(UUID entityUuid) {
        APPLIED_ATTRS.remove(entityUuid);
        CACHED_STATS.remove(entityUuid);
    }

    public static boolean isAccessory(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (stack.isOf(ModItems.STARBELL_STAFF) || stack.isOf(ModItems.ASTRAL_LOCKET) || stack.isOf(ModItems.STAR_BEACON)) return false;
        if (stack.getItem() instanceof BlockItem || stack.isFood()) return false;
        if (stack.getItem() instanceof ArmorItem || stack.getItem() instanceof SwordItem || stack.getItem() instanceof AxeItem
                || stack.getItem() instanceof TridentItem || stack.getItem() instanceof ShieldItem) return false;

        Identifier id = Registries.ITEM.getId(stack.getItem());
        String ns = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        if (ItemAppraiser.isWeaponLike(stack, path) || path.contains("pickaxe") || path.contains("shovel") || path.contains("hoe")) return false;

        LearnedKnowledgeStore.SkillEntry learned = LearnedKnowledgeStore.get(id.toString());
        if (learned != null && "accessory".equals(learned.category)) return true;

        ensureReflectionInit();
        if (trinketInterface != null && trinketInterface.isInstance(stack.getItem())) return true;
        if (curioItemInterface != null && curioItemInterface.isInstance(stack.getItem())) return true;
        if (relicItemInterface != null && relicItemInterface.isInstance(stack.getItem())) return true;
        if ("cataclysm".equals(ns) && CATACLYSM_CURIO_PATHS.contains(path)) return true;

        boolean tagMatch = stack.streamTags().anyMatch(t -> {
            String tns = t.id().getNamespace().toLowerCase(Locale.ROOT);
            String tp = t.id().getPath().toLowerCase(Locale.ROOT);
            return tns.equals("trinkets") || tns.equals("accessories") || tns.equals("curios")
                || tp.contains("trinket") || tp.contains("accessory") || tp.contains("curio")
                || tp.contains("ring") || tp.contains("necklace") || tp.contains("amulet")
                || tp.contains("charm") || tp.contains("belt") || tp.contains("bracelet")
                || tp.contains("relic") || tp.contains("artifact") || tp.contains("jewelry")
                || tp.contains("cloak") || tp.contains("glove");
        });
        if (tagMatch) return true;

        if (ACCESSORY_NAMESPACES.contains(ns)) {
            return !path.contains("ingot") && !path.contains("nugget") && !path.contains("ore")
                && !path.contains("shard") && !path.contains("dust") && !path.contains("essence")
                && !path.contains("scroll") && !path.contains("book") && !path.contains("key")
                && !path.contains("spawn_egg") && !path.contains("meatball") && !path.contains("experience_bottle")
                && !path.contains("tooth") && !path.contains("bone") && !path.contains("flute");
        }

        boolean nonVanilla = !"minecraft".equals(ns);
        if (nonVanilla || stack.hasEnchantments()) {
            for (String kw : ACCESSORY_PATH_KEYWORDS) if (path.contains(kw)) return true;
        }
        return false;
    }

    public static void syncAndTick(ElaraEntity elara) {
        if (elara == null || !elara.isAlive() || !(elara.getWorld() instanceof ServerWorld sw)) return;
        ensureReflectionInit();

        List<ItemStack> activeStacks = collectActiveAccessories(elara);
        Set<AppliedAttr> nextApplied = new LinkedHashSet<>();
        AccessoryCombatStats stats = new AccessoryCombatStats();
        Map<AppliedAttr, EntityAttributeModifier> desiredMods = new LinkedHashMap<>();

        for (int slotIdx = 0; slotIdx < activeStacks.size(); slotIdx++) {
            ItemStack stack = activeStacks.get(slotIdx);
            Identifier itemId = Registries.ITEM.getId(stack.getItem());
            String itemName = stack.getName().getString();
            int enhanceLevel = detectEnhancementLevel(stack, itemName);
            String label = enhanceLevel > 0 && !itemName.contains("+" + enhanceLevel) ? (itemName + "+" + enhanceLevel) : itemName;
            stats.activeNames.add(label);

            boolean hadExplicitAttr = false;
            var mainMods = stack.getAttributeModifiers(EquipmentSlot.MAINHAND);
            if (mainMods != null && !mainMods.isEmpty()) {
                hadExplicitAttr = true;
                int idx = 0;
                for (var e : mainMods.entries()) {
                    applyOrMirrorAttribute(elara, slotIdx, "dc_" + (idx++), e.getKey(), e.getValue().getValue(), e.getValue().getOperation(), desiredMods, stats);
                }
            }
            if (collectReflectiveRelics(elara, stack, slotIdx, desiredMods, stats)) hadExplicitAttr = true;
            if (collectReflectiveCurios(elara, stack, slotIdx, desiredMods, stats)) hadExplicitAttr = true;
            if (collectReflectiveTrinket(elara, stack, slotIdx, desiredMods, stats)) hadExplicitAttr = true;
            if (collectCustomNbtStats(elara, stack, slotIdx, desiredMods, stats)) hadExplicitAttr = true;
            collectAccessoryEnchantments(elara, stack, slotIdx, desiredMods, stats);
            boolean parsedLore = collectLoreStatHints(elara, stack, slotIdx, hadExplicitAttr, desiredMods, stats);
            collectKeywordPassiveEffects(itemId, itemName, enhanceLevel, hadExplicitAttr || parsedLore, elara, slotIdx, desiredMods, stats);
        }

        Set<AppliedAttr> prev = APPLIED_ATTRS.getOrDefault(elara.getUuid(), Set.of());
        for (AppliedAttr old : prev) {
            if (!desiredMods.containsKey(old)) {
                EntityAttributeInstance inst = elara.getAttributeInstance(old.attr());
                if (inst != null) inst.removeModifier(old.modUuid());
            }
        }
        for (var e : desiredMods.entrySet()) {
            AppliedAttr key = e.getKey();
            EntityAttributeModifier want = e.getValue();
            EntityAttributeInstance inst = elara.getAttributeInstance(key.attr());
            if (inst == null) continue;
            EntityAttributeModifier cur = inst.getModifier(key.modUuid());
            if (cur == null || Math.abs(cur.getValue() - want.getValue()) > 1e-4 || cur.getOperation() != want.getOperation()) {
                if (cur != null) inst.removeModifier(key.modUuid());
                inst.addTemporaryModifier(want);
            }
            nextApplied.add(key);
        }

        if (elara.getHealth() > elara.getMaxHealth()) elara.setHealth(elara.getMaxHealth());
        stats.clampAll();
        APPLIED_ATTRS.put(elara.getUuid(), nextApplied);
        CACHED_STATS.put(elara.getUuid(), stats);

        for (StatusEffect eff : stats.passiveEffects) {
            int amp = stats.passiveEffectAmps.getOrDefault(eff, (eff == StatusEffects.REGENERATION && activeStacks.size() >= 4) ? 1 : 0);
            elara.addStatusEffect(new StatusEffectInstance(eff, 70, Math.max(0, Math.min(3, amp)), true, false, false));
        }
        if (stats.cureHarmfulEffects) {
            List<StatusEffect> toClear = new ArrayList<>();
            for (StatusEffectInstance inst : elara.getStatusEffects()) {
                if (!inst.getEffectType().isBeneficial()) toClear.add(inst.getEffectType());
            }
            for (StatusEffect bad : toClear) elara.removeStatusEffect(bad);
        }
        if (!activeStacks.isEmpty() && sw.getTime() % 120 == 0 && stats.critChance + stats.damageMultiplier >= 0.15) {
            sw.spawnParticles(net.minecraft.particle.ParticleTypes.ENCHANT, elara.getX(), elara.getY() + 1.2, elara.getZ(), 2, 0.35, 0.35, 0.35, 0.02);
        }
    }

    public static void triggerRetaliationHooks(ElaraEntity elara, net.minecraft.entity.damage.DamageSource source) {
        if (statsOf(elara).panicSpeedOnHurt) {
            elara.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 120, 1, false, false, true));
        }
    }

    private static List<ItemStack> collectActiveAccessories(ElaraEntity elara) {
        List<ItemStack> out = new ArrayList<>();
        Set<Identifier> seenIds = new HashSet<>();
        SimpleInventory accInv = elara.getAccessoryInventory();
        for (int i = 0; i < accInv.size() && out.size() < MAX_ACTIVE_ACCESSORIES; i++) {
            ItemStack s = accInv.getStack(i);
            if (isAccessory(s) && seenIds.add(Registries.ITEM.getId(s.getItem()))) out.add(s);
        }
        if (out.size() < MAX_ACTIVE_ACCESSORIES) {
            ItemStack off = elara.getEquippedStack(EquipmentSlot.OFFHAND);
            if (isAccessory(off) && seenIds.add(Registries.ITEM.getId(off.getItem()))) out.add(off);
        }
        SimpleInventory inv = elara.getInventory();
        for (int i = 0; i < inv.size() && out.size() < MAX_ACTIVE_ACCESSORIES; i++) {
            ItemStack s = inv.getStack(i);
            if (isAccessory(s) && seenIds.add(Registries.ITEM.getId(s.getItem()))) out.add(s);
        }
        return out;
    }

    private static void applyOrMirrorAttribute(
            ElaraEntity elara, int slotIdx, String tag,
            EntityAttribute attr, double value, EntityAttributeModifier.Operation op,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        if (attr == null || Math.abs(value) < 1e-6) return;
        EntityAttributeInstance inst = elara.getAttributeInstance(attr);
        if (inst != null) {
            Identifier aid = Registries.ATTRIBUTE.getId(attr);
            String keyStr = "elara_acc_" + slotIdx + "_" + tag + "_" + (aid == null ? "attr" : aid.getPath());
            UUID modUuid = UUID.nameUUIDFromBytes(keyStr.getBytes(StandardCharsets.UTF_8));
            desiredMods.put(new AppliedAttr(attr, modUuid), new EntityAttributeModifier(modUuid, keyStr, value, op));
            return;
        }
        Identifier aid = Registries.ATTRIBUTE.getId(attr);
        String path = aid == null ? "" : aid.toString().toLowerCase(Locale.ROOT);
        boolean pct = (op == EntityAttributeModifier.Operation.MULTIPLY_BASE || op == EntityAttributeModifier.Operation.MULTIPLY_TOTAL);
        if (path.contains("crit_chance") || path.contains("critical_chance")) stats.critChance += value > 1.0 ? value / 100.0 : value;
        else if (path.contains("crit_damage") || path.contains("critical_damage")) stats.critDamageBonus += value > 2.0 ? value / 100.0 : value;
        else if (path.contains("lifesteal") || path.contains("vampir")) stats.lifestealRatio += value > 1.0 ? value / 100.0 : value;
        else if (path.contains("dodge") || path.contains("evasion")) stats.dodgeBonus += value > 1.0 ? value / 100.0 : value;
        else if (path.contains("damage_reduction") || path.contains("resistance")) stats.damageReduction += value > 1.0 ? value / 100.0 : value;
        else if (path.contains("thorns") || path.contains("reflect")) stats.thornsRatio += value > 1.0 ? value / 100.0 : value;
        else if (path.contains("spell_power") || path.contains("magic_damage") || path.contains("attack") || path.contains("damage")) {
            if (pct) stats.damageMultiplier += value;
            else stats.bonusFlatDamage += value * 0.65;
        } else if (path.contains("haste") || path.contains("cooldown") || path.contains("mana")) {
            stats.skillEnergyRate += Math.min(0.35, Math.abs(value) * (pct ? 1.0 : 0.05));
        }
    }

    private static boolean collectReflectiveRelics(ElaraEntity elara, ItemStack stack, int slotIdx,
                                                   Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        if (relicItemInterface == null || !relicItemInterface.isInstance(stack.getItem())) return false;
        boolean foundAny = false;
        try {
            Object item = stack.getItem();
            for (Method m : item.getClass().getMethods()) {
                if ("getRelicAttributeModifiers".equals(m.getName()) && (m.getParameterCount() == 1 || m.getParameterCount() == 2)) {
                    Object ram = m.getParameterCount() == 1 ? m.invoke(item, stack) : m.invoke(item, elara, stack);
                    if (ram != null) {
                        Object listObj = ram.getClass().getMethod("getAttributes").invoke(ram);
                        if (listObj instanceof Collection<?> mods) {
                            int idx = 0;
                            for (Object modObj : mods) {
                                Object attrObj = modObj.getClass().getMethod("getAttribute").invoke(modObj);
                                Object multObj = modObj.getClass().getMethod("getMultiplier").invoke(modObj);
                                Object opObj = modObj.getClass().getMethod("getOperation").invoke(modObj);
                                if (attrObj instanceof EntityAttribute ea && multObj instanceof Number n && opObj instanceof EntityAttributeModifier.Operation op) {
                                    applyOrMirrorAttribute(elara, slotIdx, "rel_" + (idx++), ea, n.doubleValue(), op, desiredMods, stats);
                                    foundAny = true;
                                }
                            }
                        }
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {}
        return foundAny;
    }

    private static boolean collectReflectiveCurios(ElaraEntity elara, ItemStack stack, int slotIdx,
                                                   Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        if (curioItemInterface == null || curioSlotContextCtor == null || !curioItemInterface.isInstance(stack.getItem())) return false;
        boolean foundAny = false;
        Object item = stack.getItem();
        UUID uuid = UUID.nameUUIDFromBytes(("elara_curio_" + slotIdx + "_" + Registries.ITEM.getId(stack.getItem())).getBytes(StandardCharsets.UTF_8));
        Object primaryCtx = null;
        for (String slotName : inferCurioSlots(stack)) {
            try {
                Object ctx = curioSlotContextCtor.newInstance(slotName, elara, slotIdx, false, true);
                if (primaryCtx == null) primaryCtx = ctx;
                for (Method m : item.getClass().getMethods()) {
                    if ("getAttributeModifiers".equals(m.getName()) && m.getParameterCount() == 3 && UUID.class.isAssignableFrom(m.getParameterTypes()[1])) {
                        Object res = m.invoke(item, ctx, uuid, stack);
                        if (res != null && extractMultimapModifiers(elara, slotIdx, "cur", res, desiredMods, stats)) {
                            foundAny = true;
                            break;
                        }
                    }
                }
                if (foundAny) break;
            } catch (Throwable ignored) {}
        }
        if (primaryCtx != null) {
            try {
                item.getClass().getMethod("curioTick", curioSlotContextClass, ItemStack.class).invoke(item, primaryCtx, stack);
            } catch (Throwable ignored) {}
        }
        return foundAny;
    }

    private static boolean collectReflectiveTrinket(ElaraEntity elara, ItemStack stack, int slotIdx,
                                                    Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        if (trinketsApiGetTrinket == null) return false;
        boolean foundAny = false;
        try {
            Object trinket = trinketsApiGetTrinket.invoke(null, stack.getItem());
            if (trinket != null) {
                UUID uuid = UUID.nameUUIDFromBytes(("elara_trinket_" + slotIdx).getBytes(StandardCharsets.UTF_8));
                for (Method m : trinket.getClass().getMethods()) {
                    if ("getModifiers".equals(m.getName()) && m.getParameterCount() == 4) {
                        Object res = m.invoke(trinket, stack, null, elara, uuid);
                        if (res != null) foundAny |= extractMultimapModifiers(elara, slotIdx, "tk", res, desiredMods, stats);
                        break;
                    }
                }
                for (Method m : trinket.getClass().getMethods()) {
                    if ("tick".equals(m.getName()) && m.getParameterCount() == 3 && m.getParameterTypes()[2].isAssignableFrom(LivingEntity.class)) {
                        try { m.invoke(trinket, stack, null, elara); } catch (Throwable ignored) {}
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return foundAny;
    }

    private static List<String> inferCurioSlots(ItemStack stack) {
        LinkedHashSet<String> slots = new LinkedHashSet<>();
        stack.streamTags().forEach(tag -> {
            if ("curios".equals(tag.id().getNamespace())) {
                String p = tag.id().getPath();
                int slash = p.lastIndexOf('/');
                slots.add(slash >= 0 ? p.substring(slash + 1) : p);
            }
        });
        try {
            Class<?> c = stack.getItem().getClass();
            while (c != null && c != Object.class) {
                try {
                    Field f = c.getDeclaredField("attributeSlot");
                    f.setAccessible(true);
                    if (f.get(stack.getItem()) instanceof String s && !s.isBlank()) slots.add(s);
                    break;
                } catch (NoSuchFieldException ignored) { c = c.getSuperclass(); }
            }
        } catch (Throwable ignored) {}
        slots.addAll(List.of("charm", "curio", "hands", "necklace", "ring", "feet", "head", "belt", "back", "body"));
        return new ArrayList<>(slots);
    }

    private static boolean extractMultimapModifiers(ElaraEntity elara, int slotIdx, String prefix, Object multimapObj,
                                                    Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        boolean any = false;
        try {
            Collection<?> entries = (Collection<?>) multimapObj.getClass().getMethod("entries").invoke(multimapObj);
            int idx = 0;
            for (Object obj : entries) {
                if (obj instanceof Map.Entry<?, ?> entry && entry.getKey() instanceof EntityAttribute attr && entry.getValue() instanceof EntityAttributeModifier mod) {
                    applyOrMirrorAttribute(elara, slotIdx, prefix + "_" + (idx++), attr, mod.getValue(), mod.getOperation(), desiredMods, stats);
                    any = true;
                }
            }
        } catch (Throwable ignored) {}
        return any;
    }

    private static boolean collectCustomNbtStats(ElaraEntity elara, ItemStack stack, int slotIdx,
                                                 Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        NbtCompound root = stack.getNbt();
        if (root == null || root.isEmpty()) return false;
        return parseNbtCompoundStats(elara, slotIdx, "nbt", root, desiredMods, stats);
    }

    private static boolean parseNbtCompoundStats(ElaraEntity elara, int slotIdx, String prefix, NbtCompound nbt,
                                                 Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        boolean any = false;
        int idx = 0;
        for (String key : nbt.getKeys()) {
            String lk = key.toLowerCase(Locale.ROOT);
            NbtElement el = nbt.get(key);
            if (el instanceof NbtCompound sub && (lk.contains("stat") || lk.contains("bonus") || lk.contains("attr") || lk.contains("affix") || lk.contains("enhance") || lk.contains("relic"))) {
                any |= parseNbtCompoundStats(elara, slotIdx, prefix + "_" + (idx++), sub, desiredMods, stats);
            } else if (el instanceof AbstractNbtNumber num) {
                double val = num.doubleValue();
                if (val <= 0 || val > 500) continue;
                if (lk.contains("crit_chance")) { stats.critChance += val > 1.0 ? val / 100.0 : val; any = true; }
                else if (lk.contains("crit_damage")) { stats.critDamageBonus += val > 2.0 ? val / 100.0 : val; any = true; }
                else if (lk.contains("lifesteal")) { stats.lifestealRatio += val > 1.0 ? val / 100.0 : val; any = true; }
                else if (lk.contains("damage_reduction")) { stats.damageReduction += val > 1.0 ? val / 100.0 : val; any = true; }
                else if (lk.contains("dodge") || lk.contains("evasion")) { stats.dodgeBonus += val > 1.0 ? val / 100.0 : val; any = true; }
                else if (lk.contains("thorns")) { stats.thornsRatio += val > 1.0 ? val / 100.0 : val; any = true; }
            }
        }
        return any;
    }

    private static void collectAccessoryEnchantments(ElaraEntity elara, ItemStack stack, int slotIdx,
                                                     Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        Map<Enchantment, Integer> ench = EnchantmentHelper.get(stack);
        if (ench.isEmpty()) return;
        for (var e : ench.entrySet()) {
            int lvl = e.getValue();
            if (lvl <= 0) continue;
            Identifier id = Registries.ENCHANTMENT.getId(e.getKey());
            String eid = id == null ? "" : id.getPath().toLowerCase(Locale.ROOT);
            if (eid.contains("sharpness") || eid.contains("power")) applyOrMirrorAttribute(elara, slotIdx, "e_atk", EntityAttributes.GENERIC_ATTACK_DAMAGE, 0.5 + lvl * 0.5, EntityAttributeModifier.Operation.ADDITION, desiredMods, stats);
            else if (eid.contains("protection")) { applyOrMirrorAttribute(elara, slotIdx, "e_arm", EntityAttributes.GENERIC_ARMOR, lvl * 1.0, EntityAttributeModifier.Operation.ADDITION, desiredMods, stats); stats.damageReduction += lvl * 0.02; }
            else if (eid.contains("thorns")) stats.thornsRatio += lvl * 0.08;
            else if (eid.contains("swift") || eid.contains("agility")) { applyOrMirrorAttribute(elara, slotIdx, "e_spd", EntityAttributes.GENERIC_MOVEMENT_SPEED, lvl * 0.04, EntityAttributeModifier.Operation.MULTIPLY_BASE, desiredMods, stats); stats.dodgeBonus += lvl * 0.02; }
            else if (eid.contains("fire_protection")) stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
            else if (eid.contains("respiration") || eid.contains("aqua")) stats.passiveEffects.add(StatusEffects.WATER_BREATHING);
        }
    }

    private static boolean collectLoreStatHints(ElaraEntity elara, ItemStack stack, int slotIdx, boolean skipBasicAttrs,
                                                Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        NbtCompound nbt = stack.getNbt();
        if (nbt == null || !nbt.contains("display", NbtElement.COMPOUND_TYPE)) return false;
        NbtCompound disp = nbt.getCompound("display");
        if (!disp.contains("Lore", NbtElement.LIST_TYPE)) return false;
        NbtList list = disp.getList("Lore", NbtElement.STRING_TYPE);
        boolean matched = false;
        for (int i = 0; i < list.size(); i++) {
            String raw = list.getString(i);
            try { Text t = Text.Serializer.fromJson(raw); if (t != null) raw = t.getString(); } catch (Throwable ignored) {}
            if (raw == null || raw.isBlank()) continue;
            if (skipBasicAttrs && (raw.contains("护甲") || raw.contains("攻击伤害") || raw.contains("Armor") || raw.contains("Attack Damage"))) continue;
            if (parseStatTextLine(elara, slotIdx, "lr" + i, raw, desiredMods, stats)) matched = true;
        }
        return matched;
    }

    private static boolean parseStatTextLine(ElaraEntity elara, int slotIdx, String prefix, String raw,
                                             Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        Matcher m = STAT_LINE_PATTERN.matcher(raw);
        boolean matched = false;
        int n = 0;
        while (m.find()) {
            double val;
            try { val = Double.parseDouble(m.group(1)); } catch (NumberFormatException e) { continue; }
            if (val <= 0) continue;
            boolean pct = "%".equals(m.group(2));
            String stat = m.group(3).toLowerCase(Locale.ROOT);
            String tag = prefix + "_" + (n++);
            if (stat.contains("暴击伤害") || stat.contains("爆伤") || (stat.contains("crit") && stat.contains("damage"))) { stats.critDamageBonus += pct ? val / 100.0 : (val > 2.0 ? val / 100.0 : val); matched = true; }
            else if (stat.contains("暴击") || stat.contains("crit")) { stats.critChance += pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val); matched = true; }
            else if (stat.contains("吸血") || stat.contains("steal")) { stats.lifestealRatio += pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val); matched = true; }
            else if (stat.contains("减伤") || stat.contains("reduction")) { stats.damageReduction += pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val); matched = true; }
            else if (stat.contains("反伤") || stat.contains("thorns")) { stats.thornsRatio += pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val); matched = true; }
            else if (stat.contains("闪避") || stat.contains("dodge")) { stats.dodgeBonus += pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val); matched = true; }
            else if (stat.contains("攻击") || stat.contains("伤害") || stat.contains("attack") || stat.contains("damage")) {
                if (pct) stats.damageMultiplier += val / 100.0;
                else applyOrMirrorAttribute(elara, slotIdx, tag, EntityAttributes.GENERIC_ATTACK_DAMAGE, Math.min(20.0, val), EntityAttributeModifier.Operation.ADDITION, desiredMods, stats);
                matched = true;
            } else if (stat.contains("护甲") || stat.contains("armor")) {
                applyOrMirrorAttribute(elara, slotIdx, tag, EntityAttributes.GENERIC_ARMOR, Math.min(20.0, val), EntityAttributeModifier.Operation.ADDITION, desiredMods, stats);
                matched = true;
            } else if (stat.contains("生命") || stat.contains("health")) {
                applyOrMirrorAttribute(elara, slotIdx, tag, EntityAttributes.GENERIC_MAX_HEALTH, Math.min(40.0, pct ? val * 0.24 : val), EntityAttributeModifier.Operation.ADDITION, desiredMods, stats);
                matched = true;
            }
        }
        return matched;
    }

    private static void collectKeywordPassiveEffects(Identifier id, String displayName, int enhanceLevel, boolean alreadyHadStats,
                                                     ElaraEntity elara, int slotIdx,
                                                     Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        String ns = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        String combined = (path + " " + displayName).toLowerCase(Locale.ROOT);
        double scale = 1.0 + Math.min(15, enhanceLevel) * 0.14;

        if (combined.contains("scarab") || combined.contains("圣甲虫")) {
            stats.damageReduction += 0.12 * scale;
            stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
            stats.passiveEffects.add(StatusEffects.SPEED);
            if (!alreadyHadStats) {
                applyOrMirrorAttribute(elara, slotIdx, "sc_arm", EntityAttributes.GENERIC_ARMOR, 4.0 * scale, EntityAttributeModifier.Operation.ADDITION, desiredMods, stats);
                applyOrMirrorAttribute(elara, slotIdx, "sc_kb", EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 0.25, EntityAttributeModifier.Operation.ADDITION, desiredMods, stats);
                applyOrMirrorAttribute(elara, slotIdx, "sc_luck", EntityAttributes.GENERIC_LUCK, 1.5 * scale, EntityAttributeModifier.Operation.ADDITION, desiredMods, stats);
            }
        }
        if ("relics".equals(ns) || "raccompat".equals(ns) || "rarcompat".equals(ns)) {
            if (path.contains("seven_deadly_sins")) { stats.damageMultiplier += 0.22 * scale; stats.critChance += 0.15 * scale; stats.lifestealRatio += 0.08 * scale; stats.damageReduction += 0.10 * scale; stats.thornsRatio += 0.15 * scale; }
            else if (path.contains("reflective_necklace") || path.contains("reflection_necklace") || path.contains("shield_of_retaliation")) { stats.thornsRatio += 0.28 * scale; stats.damageReduction += 0.14 * scale; }
            else if (path.contains("midnight_mantle") || path.contains("midnight_robe") || path.contains("ghostly_mantle")) { stats.dodgeBonus += 0.12 * scale; stats.critChance += 0.10 * scale; stats.passiveEffects.add(StatusEffects.SPEED); }
            else if (path.contains("rage_glove")) { stats.damageMultiplier += 0.15 * scale; stats.critChance += 0.10 * scale; stats.fireAttack = true; if (!alreadyHadStats) applyOrMirrorAttribute(elara, slotIdx, "rel_atk", EntityAttributes.GENERIC_ATTACK_DAMAGE, 3.0 * scale, EntityAttributeModifier.Operation.ADDITION, desiredMods, stats); }
            else if (path.contains("holy_locket")) { stats.passiveEffects.add(StatusEffects.REGENERATION); stats.cureHarmfulEffects = true; stats.damageMultiplier += 0.10 * scale; }
            else if (path.contains("shadow_glaive")) { stats.critChance += 0.14 * scale; stats.critDamageBonus += 0.25 * scale; }
            else if (path.contains("bastion_ring") || path.contains("magma_walker") || path.contains("blazing_flask")) { stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE); stats.damageReduction += 0.10 * scale; }
            else if (path.contains("jellyfish_necklace") || path.contains("aqua_walker") || path.contains("amphibian_boot") || path.contains("drowned_belt")) { stats.passiveEffects.add(StatusEffects.WATER_BREATHING); stats.thornsRatio += 0.16 * scale; stats.passiveEffects.add(StatusEffects.SPEED); }
            else if (path.contains("clot_of_time") || path.contains("delay_ring")) { stats.damageReduction += 0.14 * scale; stats.skillEnergyRate += 0.22 * scale; }
            else if (path.contains("sphere_of_self_sacrifice") || path.contains("soul_devourer")) { stats.lifestealRatio += 0.12 * scale; stats.damageMultiplier += 0.12 * scale; stats.passiveEffects.add(StatusEffects.REGENERATION); }
            else if (path.contains("stellar_catalyst")) { stats.critChance += 0.12 * scale; stats.skillEnergyRate += 0.20 * scale; }
        }
        if ("cataclysm".equals(ns)) {
            if (path.contains("blazing_grips")) { stats.fireAttack = true; stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE); stats.damageMultiplier += 0.10 * scale; }
            else if (path.contains("chitin_claw")) { stats.critChance += 0.12 * scale; stats.critDamageBonus += 0.22 * scale; }
            else if (path.contains("sticky_gloves")) { stats.skillEnergyRate += 0.15 * scale; stats.damageMultiplier += 0.08 * scale; }
            else if (path.contains("sturdy_boots")) { stats.damageReduction += 0.10 * scale; }
            else if (path.contains("unbreakable_skull")) { stats.damageReduction += 0.16 * scale; if (!alreadyHadStats) applyOrMirrorAttribute(elara, slotIdx, "cat_hp", EntityAttributes.GENERIC_MAX_HEALTH, 6.0 * scale, EntityAttributeModifier.Operation.ADDITION, desiredMods, stats); }
            else if (path.contains("sandstorm_in_a_bottle")) { stats.dodgeBonus += 0.10 * scale; stats.passiveEffects.add(StatusEffects.SPEED); stats.passiveEffects.add(StatusEffects.JUMP_BOOST); }
            else if (path.contains("necklace_of_the_desert")) { stats.damageReduction += 0.10 * scale; stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE); }
        }
        if ("reliquary".equals(ns)) {
            if (path.contains("phoenix_down")) { stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE); stats.passiveEffects.add(StatusEffects.REGENERATION); stats.damageReduction += 0.15 * scale; }
            else if (path.contains("angelic_feather")) { stats.passiveEffects.add(StatusEffects.SPEED); stats.passiveEffects.add(StatusEffects.JUMP_BOOST); stats.dodgeBonus += 0.08 * scale; }
            else if (path.contains("kraken_shell")) { stats.passiveEffects.add(StatusEffects.WATER_BREATHING); stats.damageReduction += 0.10 * scale; }
            else if (path.contains("witherless_rose") || path.contains("salamander_eye")) { stats.cureHarmfulEffects = true; stats.passiveEffects.add(StatusEffects.REGENERATION); }
            else if (path.contains("mercy_cross")) { stats.damageMultiplier += 0.15 * scale; stats.critChance += 0.10 * scale; }
        }
        if (combined.contains("vampir") || combined.contains("blood") || combined.contains("吸血")) stats.lifestealRatio += 0.08 * scale;
        if (combined.contains("power_glove") || combined.contains("feral_claw") || combined.contains("strength") || combined.contains("力量")) {
            if (!alreadyHadStats) applyOrMirrorAttribute(elara, slotIdx, "kw_atk", EntityAttributes.GENERIC_ATTACK_DAMAGE, 2.5 * scale, EntityAttributeModifier.Operation.ADDITION, desiredMods, stats);
            stats.damageMultiplier += 0.08 * scale;
        }
        if (combined.contains("crystal_heart") || combined.contains("vitality") || combined.contains("生命")) {
            if (!alreadyHadStats) applyOrMirrorAttribute(elara, slotIdx, "kw_hp", EntityAttributes.GENERIC_MAX_HEALTH, 6.0 * scale, EntityAttributeModifier.Operation.ADDITION, desiredMods, stats);
        }
        if (combined.contains("cross_necklace") || combined.contains("aegis") || combined.contains("守护")) stats.damageReduction += 0.10 * scale;
        if (combined.contains("thorn") || combined.contains("shock_pendant") || combined.contains("flame_pendant") || combined.contains("反伤")) stats.thornsRatio += 0.18 * scale;
        if (combined.contains("obsidian_skull") || combined.contains("fire_gauntlet") || combined.contains("抗火")) stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
        if (combined.contains("snorkel") || combined.contains("flippers") || combined.contains("aqua")) stats.passiveEffects.add(StatusEffects.WATER_BREATHING);
        if (combined.contains("running_shoes") || combined.contains("hermes") || combined.contains("疾风")) { stats.passiveEffects.add(StatusEffects.SPEED); stats.dodgeBonus += 0.06 * scale; }
        if (combined.contains("cloud_in_a_bottle") || combined.contains("spring")) stats.passiveEffects.add(StatusEffects.JUMP_BOOST);
        if (combined.contains("regen") || combined.contains("healing")) stats.passiveEffects.add(StatusEffects.REGENERATION);
    }

    private static int detectEnhancementLevel(ItemStack stack, String displayName) {
        int lvl = 0;
        NbtCompound nbt = stack.getNbt();
        if (nbt != null) {
            for (String k : new String[]{"enhance", "enhance_level", "enhancement", "level", "upgrade", "tier", "rank", "stars", "star", "quality"}) {
                if (nbt.contains(k, NbtElement.NUMBER_TYPE)) {
                    int v = nbt.getInt(k);
                    if (v > lvl && v <= 30) lvl = v;
                }
            }
        }
        if (lvl == 0 && displayName != null) {
            Matcher m = PLUS_LEVEL_PATTERN.matcher(displayName);
            if (m.find()) {
                try { lvl = Math.min(30, Integer.parseInt(m.group(1))); } catch (NumberFormatException ignored) {}
            }
        }
        return lvl;
    }
}
