package xyz.apollodorus.elara.modpack;

import net.minecraft.component.Component;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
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
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.AbstractNbtNumber;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.entity.work.ItemAppraiser;
import xyz.apollodorus.elara.item.ModItems;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Universal Modded Accessory / Trinket / Curio / Enhanced-Accessory Compatibility Bridge:
 * <ul>
 *   <li>Supports up to {@value #MAX_ACTIVE_ACCESSORIES} active accessories carried in Elara's backpack/offhand;</li>
 *   <li>Cleanly diffs and removes stale {@link EntityAttributeModifier}s the moment an accessory is unequipped;</li>
 *   <li>Extracts buffs from 5 layers:
 *     <ol>
 *       <li>Vanilla &amp; modded {@link DataComponentTypes#ATTRIBUTE_MODIFIERS} across ALL attributes;</li>
 *       <li>Safe reflective <b>Fabric Trinkets</b> ({@code dev.emi.trinkets.api.*}) &amp; <b>Wispforest Accessories</b> ({@code io.wispforest.accessories.api.*}) modifier &amp; tick hooks;</li>
 *       <li>Modded enhancement/reforge/affix {@link DataComponentTypes#CUSTOM_DATA} &amp; custom DataComponents (e.g., {@code +1..+20} enhanced accessories, gems, spell power, crit, lifesteal, DR);</li>
 *       <li>Enchantments &amp; tooltip/lore stat parsing on rings/amulets/charms/relics;</li>
 *       <li>Combat &amp; passive stat routing into {@link AccessoryCombatStats} — even for third-party attributes registered ONLY on {@code PlayerEntity}!</li>
 *     </ol>
 *   </li>
 * </ul>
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

    public record AppliedAttr(RegistryEntry<EntityAttribute> attr, Identifier modId) {}

    /** Aggregated active combat & passive bonuses granted by all equipped accessories. */
    public static final class AccessoryCombatStats {
        public static final AccessoryCombatStats EMPTY = new AccessoryCombatStats();

        public double bonusFlatDamage = 0.0;
        public double damageMultiplier = 0.0;     // +0.25 => +25% ability & attack damage
        public double critChance = 0.0;           // 0.0..0.65
        public double critDamageBonus = 0.0;      // added on top of base 1.5x crit
        public double lifestealRatio = 0.0;       // 0.0..0.30
        public double damageReduction = 0.0;      // 0.0..0.45
        public double thornsRatio = 0.0;          // 0.0..0.55
        public double dodgeBonus = 0.0;           // 0.0..0.20
        public double skillEnergyRate = 1.0;      // 1.0..1.75
        public double flatArmorMirror = 0.0;
        public double flatHealthMirror = 0.0;
        public boolean cureHarmfulEffects = false;
        public boolean fireAttack = false;
        public boolean panicSpeedOnHurt = false;
        public final Map<RegistryEntry<StatusEffect>, Integer> passiveEffectAmps = new LinkedHashMap<>();
        public final Set<RegistryEntry<StatusEffect>> passiveEffects = new LinkedHashSet<>();
        public final List<OnHitEffectSpec> onHitEffects = new ArrayList<>();
        public final List<RetaliationHook> retaliationHooks = new ArrayList<>();
        public final List<String> activeNames = new ArrayList<>();

        public record OnHitEffectSpec(RegistryEntry<StatusEffect> effect, int duration, int amplifier, double chance) {}
        public record RetaliationHook(Object retaliationObj, ItemStack sourceStack) {}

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

    // Cached optional mod API reflection handles (zero compile dependency!)
    private static volatile boolean reflectionInit = false;
    private static Class<?> trinketInterface;
    private static Method trinketsApiGetTrinket;
    private static Class<?> accessoryInterface;
    private static Method accessoriesApiGetAccessory;
    private static Class<?> curioItemInterface;
    private static Class<?> curioSlotContextClass;
    private static java.lang.reflect.Constructor<?> curioSlotContextCtor;
    private static Class<?> relicItemInterface;
    private static Class<?> wearableRelicClass;

    private AccessoryBridge() {}

    private static void ensureReflectionInit() {
        if (reflectionInit) return;
        reflectionInit = true;
        try {
            Class<?> api = Class.forName("dev.emi.trinkets.api.TrinketsApi");
            trinketInterface = Class.forName("dev.emi.trinkets.api.Trinket");
            trinketsApiGetTrinket = api.getMethod("getTrinket", net.minecraft.item.Item.class);
            LOGGER.info("[elara/accessories] Detected Fabric Trinkets API — reflective trinket bridge active!");
        } catch (Throwable ignored) {}
        try {
            Class<?> api = Class.forName("io.wispforest.accessories.api.AccessoriesAPI");
            accessoryInterface = Class.forName("io.wispforest.accessories.api.Accessory");
            accessoriesApiGetAccessory = api.getMethod("getAccessory", net.minecraft.item.Item.class);
            LOGGER.info("[elara/accessories] Detected Wispforest Accessories API — reflective accessory bridge active!");
        } catch (Throwable ignored) {}
        try {
            curioItemInterface = Class.forName("top.theillusivec4.curios.api.type.capability.ICurioItem");
            curioSlotContextClass = Class.forName("top.theillusivec4.curios.api.SlotContext");
            curioSlotContextCtor = curioSlotContextClass.getConstructor(
                String.class, LivingEntity.class, int.class, boolean.class, boolean.class);
            LOGGER.info("[elara/accessories] Detected Curios API — reflective Curios bridge active!");
        } catch (Throwable ignored) {}
        try {
            relicItemInterface = Class.forName("it.hurts.sskirillss.relics.api.relics.IRelicItem");
            try {
                wearableRelicClass = Class.forName("it.hurts.sskirillss.relics.items.relics.base.WearableRelicItem");
            } catch (Throwable ignored2) {}
            LOGGER.info("[elara/accessories] Detected Relics API — reflective Relics bridge active!");
        } catch (Throwable ignored) {}
    }

    /** Returns the latest active accessory combat/passive bonuses for {@code elara}. */
    public static AccessoryCombatStats statsOf(ElaraEntity elara) {
        if (elara == null) return AccessoryCombatStats.EMPTY;
        return CACHED_STATS.getOrDefault(elara.getUuid(), AccessoryCombatStats.EMPTY);
    }

    /** Returns concise human-readable summary of active accessories & buffs (empty string if none). */
    public static String activeSummary(ElaraEntity elara) {
        return statsOf(elara).compactSummary();
    }

    /** Clears tracked maps when an entity is removed. */
    public static void cleanup(UUID entityUuid) {
        APPLIED_ATTRS.remove(entityUuid);
        CACHED_STATS.remove(entityUuid);
    }

    /**
     * Universal Accessory Detector: returns true for Fabric Trinkets, Wispforest Accessories,
     * Artifacts, Relics, Curios, RPG Jewelry, Enhanced Accessories, and enchanted charms —
     * excluding regular armor pieces, weapons, tools, food, and placeable blocks.
     */
    public static boolean isAccessory(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (stack.isOf(ModItems.STARBELL_STAFF) || stack.isOf(ModItems.ASTRAL_LOCKET) || stack.isOf(ModItems.STAR_BEACON)) {
            return false;
        }
        if (stack.getItem() instanceof BlockItem) return false;
        if (stack.contains(DataComponentTypes.FOOD)) return false;

        // Exclude normal armor pieces (those already go in armor slots!)
        EquippableComponent eq = stack.get(DataComponentTypes.EQUIPPABLE);
        if (eq != null && eq.slot().getType() == EquipmentSlot.Type.HUMANOID_ARMOR) {
            return false;
        }

        Identifier id = Registries.ITEM.getId(stack.getItem());
        String ns = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);

        // Exclude standard tools/weapons/shields
        if (stack.contains(DataComponentTypes.WEAPON) || stack.contains(DataComponentTypes.BLOCKS_ATTACKS)) {
            return false;
        }
        if (ItemAppraiser.isWeaponLike(stack, path) || path.contains("pickaxe") || path.contains("shovel") || path.contains("hoe")) {
            return false;
        }

        // 1. Explicitly learned via Knowledge Store
        LearnedKnowledgeStore.SkillEntry learned = LearnedKnowledgeStore.get(id.toString());
        if (learned != null && "accessory".equals(learned.category)) return true;

        // 2. Runtime Trinkets / Wispforest Accessories / Curios / Relics API check
        ensureReflectionInit();
        if (trinketInterface != null && trinketInterface.isInstance(stack.getItem())) return true;
        if (accessoryInterface != null && accessoryInterface.isInstance(stack.getItem())) return true;
        if (curioItemInterface != null && curioItemInterface.isInstance(stack.getItem())) return true;
        if (relicItemInterface != null && relicItemInterface.isInstance(stack.getItem())) return true;
        if ("cataclysm".equals(ns) && CATACLYSM_CURIO_PATHS.contains(path)) return true;

        // 3. Item Tags (trinkets / accessories / curios / common c:* jewelry tags)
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

        // 4. Known accessory mod namespaces (excluding materials, food, spawn eggs, weapons, and utility bottles)
        if (ACCESSORY_NAMESPACES.contains(ns)) {
            return !path.contains("ingot") && !path.contains("nugget") && !path.contains("ore")
                && !path.contains("shard") && !path.contains("dust") && !path.contains("essence")
                && !path.contains("scroll") && !path.contains("book") && !path.contains("key")
                && !path.contains("spawn_egg") && !path.contains("meatball") && !path.contains("experience_bottle")
                && !path.contains("tooth") && !path.contains("bone") && !path.contains("flute");
        }

        // 5. Path keyword match (non-vanilla or custom-named enchanted jewelry/charms)
        boolean nonVanilla = !"minecraft".equals(ns);
        if (nonVanilla || stack.hasEnchantments() || stack.contains(DataComponentTypes.ATTRIBUTE_MODIFIERS)) {
            for (String kw : ACCESSORY_PATH_KEYWORDS) {
                if (path.contains(kw)) return true;
            }
        }

        // 6. Modded enhancement/affix DataComponent markers (e.g. 强化饰品 storing custom accessory/stat components)
        if (nonVanilla) {
            for (Component<?> c : stack.getComponents()) {
                Identifier cid = Registries.DATA_COMPONENT_TYPE.getId(c.type());
                if (cid == null || "minecraft".equals(cid.getNamespace())) continue;
                String cp = cid.getPath().toLowerCase(Locale.ROOT);
                if (cp.contains("accessory") || cp.contains("trinket") || cp.contains("curio")
                        || cp.contains("relic") || cp.contains("artifact") || cp.contains("enhance")
                        || cp.contains("affix") || cp.contains("jewelry") || cp.contains("bonus_stat")) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Full periodic synchronization (called every ~2s from {@link ElaraEntity#tick()} and on gear evaluation):
     * diffs attributes (removing stale ones!), ticks safe reflective mod hooks, updates {@link AccessoryCombatStats},
     * and refreshes passive status effects.
     */
    public static void syncAndTick(ElaraEntity elara) {
        if (elara == null || !elara.isAlive() || !(elara.getEntityWorld() instanceof ServerWorld sw)) return;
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
            String label = enhanceLevel > 0 && !itemName.contains("+" + enhanceLevel)
                ? (itemName + "+" + enhanceLevel) : itemName;
            stats.activeNames.add(label);

            double enhanceScale = 1.0 + Math.min(20, enhanceLevel) * 0.12;
            boolean hadExplicitAttr = false;

            // Layer 1: Vanilla & Modded ATTRIBUTE_MODIFIERS DataComponent (ignores slot restrictions!)
            AttributeModifiersComponent attrComp = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
            if (attrComp != null && !attrComp.modifiers().isEmpty()) {
                hadExplicitAttr = true;
                int idx = 0;
                for (var entry : attrComp.modifiers()) {
                    double val = entry.modifier().value();
                    applyOrMirrorAttribute(elara, slotIdx, "dc_" + (idx++),
                        entry.attribute(), val, entry.modifier().operation(), desiredMods, stats);
                }
            }

            // Layer 2: Reflective Fabric Trinkets / Wispforest Accessories / Artifacts 14.x / Curios / Relics hooks
            if (collectArtifactsDataComponents(elara, stack, slotIdx, desiredMods, stats)) {
                hadExplicitAttr = true;
            }
            if (collectReflectiveRelics(elara, stack, slotIdx, desiredMods, stats)) {
                hadExplicitAttr = true;
            }
            if (collectReflectiveCurios(elara, stack, slotIdx, desiredMods, stats)) {
                hadExplicitAttr = true;
            }
            if (collectReflectiveTrinketOrAccessory(elara, stack, slotIdx, desiredMods, stats)) {
                hadExplicitAttr = true;
            }

            // Layer 3: Custom NBT (CUSTOM_DATA) + Modded DataComponents (enhancement/reforge/affix mods!)
            if (collectCustomNbtAndComponents(elara, stack, slotIdx, enhanceScale, desiredMods, stats)) {
                hadExplicitAttr = true;
            }

            // Layer 4: Enchantments on the accessory item
            collectAccessoryEnchantments(elara, stack, slotIdx, desiredMods, stats);

            // Layer 5: Tooltip / Lore stat lines & Known Artifacts / Relics / Jewelry passive effects
            boolean parsedLore = collectLoreStatHints(elara, stack, slotIdx, hadExplicitAttr, desiredMods, stats);
            collectKeywordPassiveEffects(itemId, itemName, enhanceLevel, hadExplicitAttr || parsedLore, elara, slotIdx, desiredMods, stats);
        }

        // Diff & remove stale attribute modifiers from unequipped/swapped accessories!
        Set<AppliedAttr> prev = APPLIED_ATTRS.getOrDefault(elara.getUuid(), Set.of());
        for (AppliedAttr old : prev) {
            if (!desiredMods.containsKey(old)) {
                EntityAttributeInstance inst = elara.getAttributeInstance(old.attr());
                if (inst != null) inst.removeModifier(old.modId());
            }
        }

        // Apply or update all current attribute modifiers
        for (Map.Entry<AppliedAttr, EntityAttributeModifier> e : desiredMods.entrySet()) {
            AppliedAttr key = e.getKey();
            EntityAttributeModifier want = e.getValue();
            EntityAttributeInstance inst = elara.getAttributeInstance(key.attr());
            if (inst == null) continue;
            EntityAttributeModifier cur = inst.getModifier(key.modId());
            if (cur == null || Math.abs(cur.value() - want.value()) > 1e-4 || cur.operation() != want.operation()) {
                if (cur != null) inst.removeModifier(key.modId());
                inst.addTemporaryModifier(want);
            }
            nextApplied.add(key);
        }

        // Clamp current health cleanly if Max Health dropped after removing a heart ring
        if (elara.getHealth() > elara.getMaxHealth()) {
            elara.setHealth(elara.getMaxHealth());
        }

        stats.clampAll();
        APPLIED_ATTRS.put(elara.getUuid(), nextApplied);
        CACHED_STATS.put(elara.getUuid(), stats);

        // Apply gentle passive status effects granted by relics/charms/Artifacts (70 ticks duration, ambient & clean)
        for (RegistryEntry<StatusEffect> eff : stats.passiveEffects) {
            int amp = stats.passiveEffectAmps.getOrDefault(eff,
                (eff.equals(StatusEffects.REGENERATION) && activeStacks.size() >= 4) ? 1 : 0);
            elara.addStatusEffect(new StatusEffectInstance(eff, 70, Math.max(0, Math.min(3, amp)), true, false, false));
        }

        // Antidote Vessel (artifacts:cure_effects): automatically cleanse harmful debuffs on Elara!
        if (stats.cureHarmfulEffects) {
            List<RegistryEntry<StatusEffect>> toClear = new ArrayList<>();
            for (StatusEffectInstance inst : elara.getStatusEffects()) {
                if (!inst.getEffectType().value().isBeneficial()) {
                    toClear.add(inst.getEffectType());
                }
            }
            for (var bad : toClear) elara.removeStatusEffect(bad);
        }

        // Subtle periodic sakura-gold sparkle if wearing enhanced relics (very light, unobtrusive)
        if (!activeStacks.isEmpty() && sw.getTime() % 120 == 0 && stats.critChance + stats.damageMultiplier >= 0.15) {
            sw.spawnParticles(net.minecraft.particle.ParticleTypes.ENCHANT,
                elara.getX(), elara.getY() + 1.2, elara.getZ(), 2, 0.35, 0.35, 0.35, 0.02);
        }
    }

    private static List<ItemStack> collectActiveAccessories(ElaraEntity elara) {
        List<ItemStack> out = new ArrayList<>();
        Set<Identifier> seenIds = new HashSet<>();

        // 1. Dedicated 6-slot Accessory Column (highest priority!)
        SimpleInventory accInv = elara.getAccessoryInventory();
        for (int i = 0; i < accInv.size() && out.size() < MAX_ACTIVE_ACCESSORIES; i++) {
            ItemStack s = accInv.getStack(i);
            if (!isAccessory(s)) continue;
            Identifier id = Registries.ITEM.getId(s.getItem());
            if (seenIds.add(id)) out.add(s);
        }

        // 2. Offhand (if holding a charm/relic and slots remain)
        if (out.size() < MAX_ACTIVE_ACCESSORIES) {
            ItemStack off = elara.getEquippedStack(EquipmentSlot.OFFHAND);
            if (isAccessory(off)) {
                Identifier id = Registries.ITEM.getId(off.getItem());
                if (seenIds.add(id)) out.add(off);
            }
        }

        // 3. Fallback scan of 54-slot backpack for any remaining active accessory slots
        SimpleInventory inv = elara.getInventory();
        for (int i = 0; i < inv.size() && out.size() < MAX_ACTIVE_ACCESSORIES; i++) {
            ItemStack s = inv.getStack(i);
            if (!isAccessory(s)) continue;
            Identifier id = Registries.ITEM.getId(s.getItem());
            if (seenIds.add(id)) {
                out.add(s);
            }
        }
        return out;
    }

    private static void applyOrMirrorAttribute(
            ElaraEntity elara, int slotIdx, String tag,
            RegistryEntry<EntityAttribute> attr, double value, EntityAttributeModifier.Operation op,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        if (attr == null || Math.abs(value) < 1e-6) return;

        // If Elara actually owns this EntityAttributeInstance, apply it directly via vanilla Attribute system!
        EntityAttributeInstance inst = elara.getAttributeInstance(attr);
        if (inst != null) {
            String attrPath = attr.getKey().map(k -> k.getValue().getPath()).orElse("attr").replaceAll("[^a-z0-9_]", "_");
            Identifier modId = Identifier.of(ElaraMod.MOD_ID, "acc_" + slotIdx + "_" + tag + "_" + attrPath);
            desiredMods.put(new AppliedAttr(attr, modId), new EntityAttributeModifier(modId, value, op));
            return;
        }

        // Otherwise, the modded attribute is probably registered ONLY on PlayerEntity (very common in Fabric RPG/Spell/Trinket mods!)
        // Mirror its real effect directly into AccessoryCombatStats so Elara NEVER loses modded accessory power!
        String path = attr.getKey().map(k -> k.getValue().toString().toLowerCase(Locale.ROOT)).orElse("");
        boolean pct = (op == EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE
            || op == EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        if (path.contains("crit_chance") || path.contains("critical_chance")) {
            stats.critChance += value > 1.0 ? value / 100.0 : value;
        } else if (path.contains("crit_damage") || path.contains("critical_damage")) {
            stats.critDamageBonus += value > 2.0 ? value / 100.0 : value;
        } else if (path.contains("lifesteal") || path.contains("life_steal") || path.contains("vampir")) {
            stats.lifestealRatio += value > 1.0 ? value / 100.0 : value;
        } else if (path.contains("dodge") || path.contains("evasion")) {
            stats.dodgeBonus += value > 1.0 ? value / 100.0 : value;
        } else if (path.contains("damage_reduction") || path.contains("resistance") || path.contains("mitigation")) {
            stats.damageReduction += value > 1.0 ? value / 100.0 : value;
        } else if (path.contains("thorns") || path.contains("reflect")) {
            stats.thornsRatio += value > 1.0 ? value / 100.0 : value;
        } else if (path.contains("spell_power") || path.contains("magic_damage") || path.contains("ranged_damage")
                || path.contains("fire_damage") || path.contains("frost") || path.contains("arcane")
                || path.contains("soul") || path.contains("attack") || path.contains("damage")) {
            if (pct) stats.damageMultiplier += value;
            else stats.bonusFlatDamage += value * 0.65;
        } else if (path.contains("haste") || path.contains("cooldown") || path.contains("mana") || path.contains("energy")) {
            stats.skillEnergyRate += Math.min(0.35, Math.abs(value) * (pct ? 1.0 : 0.05));
        } else if (path.contains("healing") || path.contains("regen")) {
            stats.passiveEffects.add(StatusEffects.REGENERATION);
        }
    }

    /**
     * Native Reflective Reader for <b>Artifacts 14.x (1.21.11 Fabric)</b> DataComponents:
     * reads {@code artifacts:attribute_modifiers}, {@code artifacts:mob_effects}, {@code artifacts:damage_absorption},
     * {@code artifacts:retaliation_effects}, {@code artifacts:attack_effects}, {@code artifacts:cure_effects},
     * {@code artifacts:post_damage_cooldown}, {@code artifacts:post_damage_effects}, and {@code artifacts:damage_immunity}
     * with 100% exact mod-configured numbers and zero compile dependency!
     */
    @SuppressWarnings("unchecked")
    private static boolean collectArtifactsDataComponents(
            ElaraEntity elara, ItemStack stack, int slotIdx,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        boolean found = false;
        int idx = 0;
        for (Component<?> c : stack.getComponents()) {
            Identifier cid = Registries.DATA_COMPONENT_TYPE.getId(c.type());
            if (cid == null || !"artifacts".equals(cid.getNamespace())) continue;
            String path = cid.getPath();
            Object val = c.value();
            if (val == null) continue;

            try {
                switch (path) {
                    case "attribute_modifiers" -> {
                        // CompositeAbility<EquipmentAttributeModifier> -> entries()
                        Collection<?> entries = invokeEntries(val);
                        for (Object e : entries) {
                            Object attrObj = e.getClass().getMethod("attribute").invoke(e);
                            Object amtSup  = e.getClass().getMethod("amount").invoke(e);
                            Object opObj   = e.getClass().getMethod("operation").invoke(e);
                            if (attrObj instanceof RegistryEntry<?> re
                                    && amtSup instanceof java.util.function.Supplier<?> sup
                                    && opObj instanceof EntityAttributeModifier.Operation op) {
                                Object num = sup.get();
                                if (num instanceof Number n) {
                                    applyOrMirrorAttribute(elara, slotIdx, "art_" + (idx++),
                                        (RegistryEntry<EntityAttribute>) re, n.doubleValue(), op, desiredMods, stats);
                                    found = true;
                                }
                            }
                        }
                    }
                    case "mob_effects" -> {
                        // CompositeAbility<EquipmentMobEffect> -> entries() -> provider()
                        for (Object e : invokeEntries(val)) {
                            Object prov = e.getClass().getMethod("provider").invoke(e);
                            if (prov != null) {
                                Object effObj = prov.getClass().getMethod("mobEffect").invoke(prov);
                                int amp = (int) prov.getClass().getMethod("getAmplifier").invoke(prov);
                                if (effObj instanceof RegistryEntry<?> re) {
                                    RegistryEntry<StatusEffect> eff = (RegistryEntry<StatusEffect>) re;
                                    stats.passiveEffects.add(eff);
                                    stats.passiveEffectAmps.merge(eff, Math.max(0, amp), Math::max);
                                    found = true;
                                }
                            }
                        }
                    }
                    case "damage_absorption" -> {
                        // Vampiric Glove: absorptionRatio() * absorptionChance()
                        Object ratioSup  = val.getClass().getMethod("absorptionRatio").invoke(val);
                        Object chanceSup = val.getClass().getMethod("absorptionChance").invoke(val);
                        double ratio  = (ratioSup instanceof java.util.function.Supplier<?> s && s.get() instanceof Number n) ? n.doubleValue() : 0.2;
                        double chance = (chanceSup instanceof java.util.function.Supplier<?> s && s.get() instanceof Number n) ? n.doubleValue() : 1.0;
                        if (ratio > 0 && chance > 0) {
                            stats.lifestealRatio += ratio * chance;
                            found = true;
                        }
                    }
                    case "retaliation_effects" -> {
                        // Thorn Pendant / Flame Pendant / Shock Pendant: save hook to fire real onLivingHurt()!
                        stats.retaliationHooks.add(new AccessoryCombatStats.RetaliationHook(val, stack));
                        Object thornsOpt = val.getClass().getMethod("thorns").invoke(val);
                        if (thornsOpt instanceof Optional<?> opt && opt.isPresent()) {
                            stats.thornsRatio += 0.15;
                        }
                        found = true;
                    }
                    case "attack_effects" -> {
                        // Withered Bracelet / etc.
                        for (Object e : invokeEntries(val)) {
                            Object prov = e.getClass().getMethod("provider").invoke(e);
                            Object chSup = e.getClass().getMethod("chance").invoke(e);
                            double ch = (chSup instanceof java.util.function.Supplier<?> s && s.get() instanceof Number n) ? n.doubleValue() : 1.0;
                            if (prov != null) {
                                Object effObj = prov.getClass().getMethod("mobEffect").invoke(prov);
                                int amp = (int) prov.getClass().getMethod("getAmplifier").invoke(prov);
                                Object durSup = prov.getClass().getMethod("duration").invoke(prov);
                                int durSec = (durSup instanceof java.util.function.Supplier<?> s && s.get() instanceof Number n) ? n.intValue() : 5;
                                if (effObj instanceof RegistryEntry<?> re) {
                                    stats.onHitEffects.add(new AccessoryCombatStats.OnHitEffectSpec(
                                        (RegistryEntry<StatusEffect>) re, Math.max(40, durSec * 20), Math.max(0, amp), ch));
                                    found = true;
                                }
                            }
                        }
                    }
                    case "cure_effects" -> {
                        stats.cureHarmfulEffects = true;
                        found = true;
                    }
                    case "post_damage_cooldown" -> {
                        // Cross Necklace: stronger defensive invulnerability / mitigation
                        stats.damageReduction += 0.12;
                        found = true;
                    }
                    case "post_damage_effects" -> {
                        // Panic Necklace: speed burst when hit
                        stats.panicSpeedOnHurt = true;
                        found = true;
                    }
                    case "damage_immunity" -> {
                        stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
                        found = true;
                    }
                    default -> {}
                }
            } catch (Throwable ignored) {}
        }

        // Fire Gauntlet ignites targets on hit
        Identifier id = Registries.ITEM.getId(stack.getItem());
        if ("artifacts".equals(id.getNamespace()) && id.getPath().contains("fire_gauntlet")) {
            stats.fireAttack = true;
            found = true;
        }
        return found;
    }

    private static Collection<?> invokeEntries(Object compositeAbility) throws Exception {
        Object res = compositeAbility.getClass().getMethod("entries").invoke(compositeAbility);
        return res instanceof Collection<?> col ? col : List.of();
    }

    /** Fires native Artifacts 14.x retaliation hooks (Thorns / Flame / Lightning Shock!) when Elara takes damage. */
    public static void triggerRetaliationHooks(ElaraEntity elara, net.minecraft.entity.damage.DamageSource source) {
        AccessoryCombatStats stats = statsOf(elara);
        if (stats.panicSpeedOnHurt) {
            elara.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 120, 1, false, false, true));
        }
        for (AccessoryCombatStats.RetaliationHook hook : stats.retaliationHooks) {
            try {
                Method m = hook.retaliationObj().getClass().getMethod(
                    "onLivingHurt", LivingEntity.class, ItemStack.class, net.minecraft.entity.damage.DamageSource.class);
                m.invoke(hook.retaliationObj(), elara, hook.sourceStack(), source);
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Native Reflective Reader for <b>Relics</b> ({@code it.hurts.sskirillss.relics.api.relics.IRelicItem} /
     * {@code WearableRelicItem#getRelicAttributeModifiers}): reads exact Relic attribute modifiers directly
     * and scales passive relic bonuses with the item's live quality/level when available.
     */
    @SuppressWarnings("unchecked")
    private static boolean collectReflectiveRelics(
            ElaraEntity elara, ItemStack stack, int slotIdx,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        if (relicItemInterface == null || !relicItemInterface.isInstance(stack.getItem())) return false;
        boolean foundAny = false;
        Object item = stack.getItem();
        try {
            Method m = null;
            for (Method cand : item.getClass().getMethods()) {
                if ("getRelicAttributeModifiers".equals(cand.getName()) && cand.getParameterCount() == 2) {
                    m = cand;
                    break;
                }
            }
            if (m != null) {
                Object ram = m.invoke(item, elara, stack);
                if (ram != null) {
                    Object listObj = ram.getClass().getMethod("getAttributes").invoke(ram);
                    if (listObj instanceof Collection<?> mods) {
                        int idx = 0;
                        for (Object modObj : mods) {
                            if (modObj == null) continue;
                            Object attrObj = modObj.getClass().getMethod("getAttribute").invoke(modObj);
                            Object multObj = modObj.getClass().getMethod("getMultiplier").invoke(modObj);
                            Object opObj = modObj.getClass().getMethod("getOperation").invoke(modObj);
                            if (multObj instanceof Number n && opObj instanceof EntityAttributeModifier.Operation op) {
                                RegistryEntry<EntityAttribute> attrEntry = resolveAttributeEntry(attrObj);
                                if (attrEntry != null) {
                                    applyOrMirrorAttribute(elara, slotIdx, "rel_" + (idx++),
                                        attrEntry, n.doubleValue(), op, desiredMods, stats);
                                    foundAny = true;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return foundAny;
    }

    /**
     * Native Reflective Reader for <b>Curios API</b> ({@code top.theillusivec4.curios.api.type.capability.ICurioItem}):
     * automatically detects the item's true Curios slot identifier from its {@code curios:*} tags (so slot-strict
     * items like L_Ender's Cataclysm Curios, Enigmatic Legacy, Relics, Artifacts NeoForge, and Bountiful Baubles
     * all return their real attribute modifiers!), supports both 1.21+ {@link Identifier} and 1.20.1 {@link UUID}
     * overloads, and safely executes guarded {@code curioTick}.
     */
    private static boolean collectReflectiveCurios(
            ElaraEntity elara, ItemStack stack, int slotIdx,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        if (curioItemInterface == null || curioSlotContextCtor == null) return false;
        Object item = stack.getItem();
        if (!curioItemInterface.isInstance(item)) return false;

        boolean foundAny = false;
        List<String> candidateSlots = inferCurioSlots(stack);
        Identifier modId = Identifier.of(ElaraMod.MOD_ID, "curio_" + slotIdx);
        UUID legacyUuid = UUID.nameUUIDFromBytes(("elara_curio_" + slotIdx + "_" + Registries.ITEM.getId(stack.getItem())).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        Object primarySlotCtx = null;
        for (String slotName : candidateSlots) {
            try {
                Object slotCtx = curioSlotContextCtor.newInstance(slotName, elara, slotIdx, false, true);
                if (primarySlotCtx == null) primarySlotCtx = slotCtx;

                // 1.21+ Curios signature: getAttributeModifiers(SlotContext, ResourceLocation/Identifier, ItemStack)
                for (Method m : item.getClass().getMethods()) {
                    if (!"getAttributeModifiers".equals(m.getName()) || m.getParameterCount() != 3) continue;
                    Class<?> p1 = m.getParameterTypes()[1];
                    Object result = null;
                    if (Identifier.class.isAssignableFrom(p1)) {
                        result = m.invoke(item, slotCtx, modId, stack);
                    } else if (UUID.class.isAssignableFrom(p1)) {
                        result = m.invoke(item, slotCtx, legacyUuid, stack);
                    }
                    if (result != null && extractMultimapModifiers(elara, slotIdx, "cur", result, desiredMods, stats)) {
                        foundAny = true;
                        break;
                    }
                }
                if (foundAny) break;
            } catch (Throwable ignored) {}
        }

        // Guarded curioTick(SlotContext, ItemStack) for passive ticking curios
        if (primarySlotCtx != null) {
            try {
                Method tickM = item.getClass().getMethod("curioTick", curioSlotContextClass, ItemStack.class);
                tickM.invoke(item, primarySlotCtx, stack);
            } catch (Throwable ignored) {}
        }
        return foundAny;
    }

    private static List<String> inferCurioSlots(ItemStack stack) {
        LinkedHashSet<String> slots = new LinkedHashSet<>();
        // 1. Exact Curios item tags (curios:hands, curios:necklace, curios:feet, curios:head, curios:ring, etc.)
        stack.streamTags().forEach(tag -> {
            if ("curios".equals(tag.id().getNamespace())) {
                String p = tag.id().getPath();
                int slash = p.lastIndexOf('/');
                slots.add(slash >= 0 ? p.substring(slash + 1) : p);
            }
        });
        // 2. Fallback read of Cataclysm-style `attributeSlot` field if present on item class
        try {
            Class<?> c = stack.getItem().getClass();
            while (c != null && c != Object.class) {
                try {
                    java.lang.reflect.Field f = c.getDeclaredField("attributeSlot");
                    f.setAccessible(true);
                    Object v = f.get(stack.getItem());
                    if (v instanceof String s && !s.isBlank()) slots.add(s);
                    break;
                } catch (NoSuchFieldException ignored) {
                    c = c.getSuperclass();
                }
            }
        } catch (Throwable ignored) {}
        // 3. Standard Curios slot fallbacks in priority order
        String path = Registries.ITEM.getId(stack.getItem()).getPath().toLowerCase(Locale.ROOT);
        if (path.contains("glove") || path.contains("grip") || path.contains("claw") || path.contains("gauntlet")) slots.add("hands");
        if (path.contains("boot") || path.contains("shoe") || path.contains("skate") || path.contains("walker")) slots.add("feet");
        if (path.contains("necklace") || path.contains("amulet") || path.contains("pendant") || path.contains("locket")) slots.add("necklace");
        if (path.contains("ring")) slots.add("ring");
        if (path.contains("belt")) slots.add("belt");
        if (path.contains("head") || path.contains("hat") || path.contains("mask") || path.contains("skull") || path.contains("goggles")) slots.add("head");
        if (path.contains("cloak") || path.contains("cape") || path.contains("mantle") || path.contains("back")) slots.add("back");
        slots.add("charm");
        slots.add("curio");
        slots.add("hands");
        slots.add("necklace");
        slots.add("ring");
        slots.add("feet");
        slots.add("head");
        slots.add("belt");
        slots.add("body");
        return new ArrayList<>(slots);
    }

    @SuppressWarnings("unchecked")
    private static RegistryEntry<EntityAttribute> resolveAttributeEntry(Object attrObj) {
        if (attrObj instanceof RegistryEntry<?> re) {
            return (RegistryEntry<EntityAttribute>) re;
        }
        if (attrObj instanceof EntityAttribute ea) {
            return Registries.ATTRIBUTE.getEntry(ea);
        }
        return null;
    }

    /** Safe reflection bridge for Fabric Trinkets & Wispforest Accessories dynamic modifiers. */
    private static boolean collectReflectiveTrinketOrAccessory(
            ElaraEntity elara, ItemStack stack, int slotIdx,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        boolean foundAny = false;
        // 1. Fabric Trinkets: Trinket.getModifiers(ItemStack, SlotReference, LivingEntity, Identifier) -> Multimap<RegistryEntry<EntityAttribute>, EntityAttributeModifier>
        if (trinketsApiGetTrinket != null) {
            try {
                Object trinket = trinketsApiGetTrinket.invoke(null, stack.getItem());
                if (trinket != null) {
                    Identifier baseId = Identifier.of(ElaraMod.MOD_ID, "trinket_" + slotIdx);
                    for (Method m : trinket.getClass().getMethods()) {
                        if ("getModifiers".equals(m.getName()) && m.getParameterCount() == 4) {
                            Object result = m.invoke(trinket, stack, null, elara, baseId);
                            if (result != null) {
                                foundAny |= extractMultimapModifiers(elara, slotIdx, "tk", result, desiredMods, stats);
                            }
                            break;
                        }
                    }
                    // Safe optional tick(ItemStack, SlotReference, LivingEntity) — wrapped in Throwable guard in case mod dereferences SlotReference
                    for (Method m : trinket.getClass().getMethods()) {
                        if ("tick".equals(m.getName()) && m.getParameterCount() == 3
                                && m.getParameterTypes()[2].isAssignableFrom(LivingEntity.class)) {
                            try { m.invoke(trinket, stack, null, elara); } catch (Throwable ignored) {}
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 2. Wispforest Accessories: Accessory.getStaticModifiers / getDynamicModifiers
        if (accessoriesApiGetAccessory != null) {
            try {
                Object acc = accessoriesApiGetAccessory.invoke(null, stack.getItem());
                if (acc != null) {
                    for (Method m : acc.getClass().getMethods()) {
                        if ("getStaticModifiers".equals(m.getName()) && m.getParameterCount() == 2) {
                            Object result = m.invoke(acc, stack, null);
                            if (result != null) {
                                foundAny |= extractMultimapModifiers(elara, slotIdx, "ac", result, desiredMods, stats);
                            }
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return foundAny;
    }

    @SuppressWarnings("unchecked")
    private static boolean extractMultimapModifiers(
            ElaraEntity elara, int slotIdx, String prefix, Object multimapObj,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        boolean any = false;
        try {
            Method entriesMethod = multimapObj.getClass().getMethod("entries");
            Collection<?> entries = (Collection<?>) entriesMethod.invoke(multimapObj);
            int idx = 0;
            for (Object entryObj : entries) {
                if (!(entryObj instanceof Map.Entry<?, ?> entry)) continue;
                Object k = entry.getKey();
                Object v = entry.getValue();
                if (v instanceof EntityAttributeModifier mod) {
                    RegistryEntry<EntityAttribute> attr = resolveAttributeEntry(k);
                    if (attr != null) {
                        try {
                            applyOrMirrorAttribute(elara, slotIdx, prefix + "_" + (idx++),
                                attr, mod.value(), mod.operation(), desiredMods, stats);
                            any = true;
                        } catch (ClassCastException ignored) {}
                    }
                }
            }
        } catch (Throwable ignored) {}
        return any;
    }

    /** Parses CUSTOM_DATA NBT & modded DataComponents used by enhancement/reforge/affix/jewelry mods. */
    private static boolean collectCustomNbtAndComponents(
            ElaraEntity elara, ItemStack stack, int slotIdx, double enhanceScale,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        boolean any = false;
        NbtComponent customData = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (customData != null && !customData.isEmpty()) {
            NbtCompound root = customData.copyNbt();
            any |= parseNbtCompoundStats(elara, slotIdx, "nbt", root, enhanceScale, desiredMods, stats);
        }

        // Inspect any non-vanilla DataComponent value string (many 1.21+ mods store custom stat records in DataComponents!)
        int compIdx = 0;
        for (Component<?> c : stack.getComponents()) {
            Identifier cid = Registries.DATA_COMPONENT_TYPE.getId(c.type());
            if (cid == null || "minecraft".equals(cid.getNamespace())) continue;
            String valStr = String.valueOf(c.value());
            if (valStr.length() > 8 && valStr.length() < 600) {
                if (parseStatTextLine(elara, slotIdx, "mc" + (compIdx++), valStr, desiredMods, stats)) {
                    any = true;
                }
            }
        }
        return any;
    }

    private static boolean parseNbtCompoundStats(
            ElaraEntity elara, int slotIdx, String prefix, NbtCompound nbt, double enhanceScale,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        boolean any = false;
        int idx = 0;
        for (String key : nbt.getKeys()) {
            String lk = key.toLowerCase(Locale.ROOT);
            NbtElement el = nbt.get(key);
            if (el instanceof NbtCompound sub) {
                if (lk.contains("stat") || lk.contains("bonus") || lk.contains("attr") || lk.contains("affix")
                        || lk.contains("enhance") || lk.contains("modifier") || lk.contains("gem") || lk.contains("relic")) {
                    any |= parseNbtCompoundStats(elara, slotIdx, prefix + "_" + (idx++), sub, enhanceScale, desiredMods, stats);
                }
            } else if (el instanceof NbtList list) {
                if (lk.contains("modifier") || lk.contains("attr") || lk.contains("affix") || lk.contains("bonus")) {
                    for (int i = 0; i < list.size(); i++) {
                        if (list.get(i) instanceof NbtCompound entry) {
                            String attrIdStr = entry.getString("type", entry.getString("AttributeName", entry.getString("attribute", "")));
                            double amt = entry.getDouble("amount", entry.getDouble("Amount", entry.getDouble("value", 0.0)));
                            if (!attrIdStr.isBlank() && Math.abs(amt) > 1e-6) {
                                Identifier aid = Identifier.tryParse(attrIdStr.contains(":") ? attrIdStr : "minecraft:" + attrIdStr);
                                if (aid != null && Registries.ATTRIBUTE.containsId(aid)) {
                                    var attrEntry = Registries.ATTRIBUTE.getEntry(aid).orElse(null);
                                    if (attrEntry != null) {
                                        String opStr = entry.getString("operation", "add_value").toLowerCase(Locale.ROOT);
                                        var op = opStr.contains("multiplied_total")
                                            ? EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                                            : (opStr.contains("multiplied") ? EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE
                                                : EntityAttributeModifier.Operation.ADD_VALUE);
                                        applyOrMirrorAttribute(elara, slotIdx, prefix + "l_" + i, attrEntry, amt, op, desiredMods, stats);
                                        any = true;
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (el instanceof AbstractNbtNumber num) {
                double val = num.doubleValue();
                if (Math.abs(val) < 1e-6) continue;
                if (lk.contains("attack") || lk.contains("damage_bonus") || lk.equals("atk") || lk.equals("dmg")) {
                    applyOrMirrorAttribute(elara, slotIdx, prefix + "atk", EntityAttributes.ATTACK_DAMAGE, Math.min(25.0, val),
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                    any = true;
                } else if (lk.contains("max_health") || lk.equals("health_bonus") || lk.equals("hp")) {
                    applyOrMirrorAttribute(elara, slotIdx, prefix + "hp", EntityAttributes.MAX_HEALTH, Math.min(40.0, val),
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                    any = true;
                } else if (lk.contains("armor_toughness") || lk.contains("toughness")) {
                    applyOrMirrorAttribute(elara, slotIdx, prefix + "tgh", EntityAttributes.ARMOR_TOUGHNESS, Math.min(12.0, val),
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                    any = true;
                } else if (lk.contains("armor") || lk.contains("defense") || lk.equals("def")) {
                    applyOrMirrorAttribute(elara, slotIdx, prefix + "arm", EntityAttributes.ARMOR, Math.min(20.0, val),
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                    any = true;
                } else if (lk.contains("speed") || lk.equals("spd")) {
                    double sp = val > 1.0 ? val / 100.0 : val;
                    applyOrMirrorAttribute(elara, slotIdx, prefix + "spd", EntityAttributes.MOVEMENT_SPEED, Math.min(0.45, sp),
                        EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE, desiredMods, stats);
                    any = true;
                } else if (lk.contains("crit_chance") || lk.equals("crit")) {
                    stats.critChance += val > 1.0 ? val / 100.0 : val;
                    any = true;
                } else if (lk.contains("crit_damage") || lk.contains("crit_dmg")) {
                    stats.critDamageBonus += val > 2.0 ? val / 100.0 : val;
                    any = true;
                } else if (lk.contains("lifesteal") || lk.contains("life_steal") || lk.contains("leech")) {
                    stats.lifestealRatio += val > 1.0 ? val / 100.0 : val;
                    any = true;
                } else if (lk.contains("damage_reduction") || lk.contains("dr")) {
                    stats.damageReduction += val > 1.0 ? val / 100.0 : val;
                    any = true;
                } else if (lk.contains("dodge") || lk.contains("evasion")) {
                    stats.dodgeBonus += val > 1.0 ? val / 100.0 : val;
                    any = true;
                } else if (lk.contains("thorns")) {
                    stats.thornsRatio += val > 1.0 ? val / 100.0 : val;
                    any = true;
                } else if (lk.contains("spell_power") || lk.contains("magic_power")) {
                    stats.bonusFlatDamage += Math.min(18.0, val * 0.65);
                    any = true;
                }
            }
        }
        return any;
    }

    private static void collectAccessoryEnchantments(
            ElaraEntity elara, ItemStack stack, int slotIdx,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        ItemEnchantmentsComponent ench = stack.getEnchantments();
        if (ench == null || ench.isEmpty()) return;
        for (var entry : ench.getEnchantmentEntries()) {
            int lvl = entry.getIntValue();
            if (lvl <= 0) continue;
            String eid = entry.getKey().getKey().map(k -> k.getValue().getPath().toLowerCase(Locale.ROOT)).orElse("");
            if (eid.contains("sharpness") || eid.contains("power") || eid.contains("strength")) {
                applyOrMirrorAttribute(elara, slotIdx, "e_atk", EntityAttributes.ATTACK_DAMAGE, 0.5 + lvl * 0.5,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            } else if (eid.contains("protection") || eid.contains("defense")) {
                applyOrMirrorAttribute(elara, slotIdx, "e_arm", EntityAttributes.ARMOR, lvl * 1.0,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                stats.damageReduction += lvl * 0.02;
            } else if (eid.contains("thorns")) {
                stats.thornsRatio += lvl * 0.08;
            } else if (eid.contains("swift") || eid.contains("soul_speed") || eid.contains("agility")) {
                applyOrMirrorAttribute(elara, slotIdx, "e_spd", EntityAttributes.MOVEMENT_SPEED, lvl * 0.04,
                    EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE, desiredMods, stats);
                stats.dodgeBonus += lvl * 0.02;
            } else if (eid.contains("crit")) {
                stats.critChance += lvl * 0.05;
                stats.critDamageBonus += lvl * 0.12;
            } else if (eid.contains("vampir") || eid.contains("leech") || eid.contains("lifesteal")) {
                stats.lifestealRatio += lvl * 0.04;
            } else if (eid.contains("vitality") || eid.contains("health")) {
                applyOrMirrorAttribute(elara, slotIdx, "e_hp", EntityAttributes.MAX_HEALTH, lvl * 2.0,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            } else if (eid.contains("fire_protection")) {
                stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
            } else if (eid.contains("respiration") || eid.contains("aqua")) {
                stats.passiveEffects.add(StatusEffects.WATER_BREATHING);
            } else if (eid.contains("feather_falling")) {
                applyOrMirrorAttribute(elara, slotIdx, "e_fall", EntityAttributes.SAFE_FALL_DISTANCE, lvl * 1.5,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            } else if (eid.contains("luck") || eid.contains("looting") || eid.contains("fortune")) {
                applyOrMirrorAttribute(elara, slotIdx, "e_luck", EntityAttributes.LUCK, lvl * 0.75,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            }
        }
    }

    private static boolean collectLoreStatHints(
            ElaraEntity elara, ItemStack stack, int slotIdx, boolean skipBasicAttrs,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore == null || lore.lines().isEmpty()) return false;
        boolean matched = false;
        int lineIdx = 0;
        for (Text line : lore.lines()) {
            String raw = line.getString();
            if (raw == null || raw.isBlank()) continue;
            if (skipBasicAttrs && (raw.contains("护甲") || raw.contains("攻击伤害") || raw.contains("Armor") || raw.contains("Attack Damage"))) {
                continue; // already covered by ATTRIBUTE_MODIFIERS
            }
            if (parseStatTextLine(elara, slotIdx, "lr" + (lineIdx++), raw, desiredMods, stats)) {
                matched = true;
            }
        }
        return matched;
    }

    private static boolean parseStatTextLine(
            ElaraEntity elara, int slotIdx, String prefix, String raw,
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
            if (stat.contains("暴击伤害") || stat.contains("爆伤") || (stat.contains("crit") && stat.contains("damage"))) {
                stats.critDamageBonus += pct ? val / 100.0 : (val > 2.0 ? val / 100.0 : val);
                matched = true;
            } else if (stat.contains("暴击") || stat.contains("crit")) {
                stats.critChance += pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val);
                matched = true;
            } else if (stat.contains("吸血") || stat.contains("偷取") || stat.contains("steal")) {
                stats.lifestealRatio += pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val);
                matched = true;
            } else if (stat.contains("减伤") || stat.contains("免伤") || stat.contains("reduction")) {
                stats.damageReduction += pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val);
                matched = true;
            } else if (stat.contains("反伤") || stat.contains("荆棘") || stat.contains("thorns")) {
                stats.thornsRatio += pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val);
                matched = true;
            } else if (stat.contains("闪避") || stat.contains("dodge") || stat.contains("evasion")) {
                stats.dodgeBonus += pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val);
                matched = true;
            } else if (stat.contains("法强") || stat.contains("法术") || stat.contains("spell")) {
                if (pct) stats.damageMultiplier += val / 100.0;
                else stats.bonusFlatDamage += Math.min(18.0, val * 0.65);
                matched = true;
            } else if (stat.contains("冷却") || stat.contains("充能") || stat.contains("haste") || stat.contains("cooldown")) {
                stats.skillEnergyRate += Math.min(0.4, (pct ? val / 100.0 : val * 0.05));
                matched = true;
            } else if (stat.contains("攻击") || stat.contains("伤害") || stat.contains("attack") || stat.contains("damage")) {
                if (pct) stats.damageMultiplier += val / 100.0;
                else applyOrMirrorAttribute(elara, slotIdx, tag, EntityAttributes.ATTACK_DAMAGE, Math.min(20.0, val),
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                matched = true;
            } else if (stat.contains("韧性") || stat.contains("toughness")) {
                applyOrMirrorAttribute(elara, slotIdx, tag, EntityAttributes.ARMOR_TOUGHNESS, Math.min(12.0, val),
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                matched = true;
            } else if (stat.contains("护甲") || stat.contains("防御") || stat.contains("armor")) {
                applyOrMirrorAttribute(elara, slotIdx, tag, EntityAttributes.ARMOR, Math.min(20.0, val),
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                matched = true;
            } else if (stat.contains("生命") || stat.contains("血量") || stat.contains("health")) {
                applyOrMirrorAttribute(elara, slotIdx, tag, EntityAttributes.MAX_HEALTH, Math.min(40.0, pct ? val * 0.24 : val),
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                matched = true;
            } else if (stat.contains("速") || stat.contains("speed")) {
                double s = pct ? val / 100.0 : (val > 1.0 ? val / 100.0 : val);
                applyOrMirrorAttribute(elara, slotIdx, tag, EntityAttributes.MOVEMENT_SPEED, Math.min(0.4, s),
                    EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE, desiredMods, stats);
                matched = true;
            }
        }
        return matched;
    }

    /** Grants authentic passive bonuses for well-known Artifacts, Relics, Jewelry, and enhanced charms whose logic lives in player-only event handlers. */
    private static void collectKeywordPassiveEffects(
            Identifier id, String displayName, int enhanceLevel, boolean alreadyHadStats,
            ElaraEntity elara, int slotIdx,
            Map<AppliedAttr, EntityAttributeModifier> desiredMods, AccessoryCombatStats stats) {
        // Artifacts 14.x already exposes exact native DataComponents via collectArtifactsDataComponents() — avoid double-counting!
        if (alreadyHadStats && "artifacts".equals(id.getNamespace())) return;

        String ns = id.getNamespace().toLowerCase(Locale.ROOT);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        String combined = (path + " " + displayName).toLowerCase(Locale.ROOT);
        double scale = 1.0 + Math.min(15, enhanceLevel) * 0.14;

        // === Relics (relics:*) & Majrusz's Accessories (majruszsaccessories:*) — including Scarab Talisman (圣甲虫护符) & Ancient Scarab (远古圣甲虫)! ===
        if (combined.contains("scarab") || combined.contains("圣甲虫")) {
            // Iconic Desert / Scarab Talisman & Ancient Scarab buffs (even stronger on sand / in desert!)
            boolean desertBonus = false;
            try {
                var below = elara.getEntityWorld().getBlockState(elara.getBlockPos().down());
                String bPath = Registries.BLOCK.getId(below.getBlock()).getPath();
                desertBonus = bPath.contains("sand") || bPath.contains("terracotta")
                    || elara.getEntityWorld().getBiome(elara.getBlockPos()).getIdAsString().contains("desert")
                    || elara.getEntityWorld().getBiome(elara.getBlockPos()).getIdAsString().contains("badlands");
            } catch (Throwable ignored) {}
            double desertMult = desertBonus ? 1.35 : 1.0;
            stats.damageReduction += 0.12 * scale * desertMult;
            stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
            stats.passiveEffects.add(StatusEffects.SPEED);
            if (!alreadyHadStats) {
                applyOrMirrorAttribute(elara, slotIdx, "sc_arm", EntityAttributes.ARMOR, 4.0 * scale,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                applyOrMirrorAttribute(elara, slotIdx, "sc_kb", EntityAttributes.KNOCKBACK_RESISTANCE, 0.25,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                applyOrMirrorAttribute(elara, slotIdx, "sc_luck", EntityAttributes.LUCK, 1.5 * scale,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            }
        }

        if ("relics".equals(ns) || "raccompat".equals(ns) || "rarcompat".equals(ns)) {
            if (path.contains("seven_deadly_sins")) {
                stats.damageMultiplier += 0.22 * scale;
                stats.critChance += 0.15 * scale;
                stats.lifestealRatio += 0.08 * scale;
                stats.damageReduction += 0.10 * scale;
                stats.thornsRatio += 0.15 * scale;
            } else if (path.contains("reflective_necklace") || path.contains("reflection_necklace") || path.contains("shield_of_retaliation")) {
                stats.thornsRatio += 0.28 * scale;
                stats.damageReduction += 0.14 * scale;
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "rel_arm", EntityAttributes.ARMOR, 3.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            } else if (path.contains("midnight_mantle") || path.contains("midnight_robe") || path.contains("ghostly_mantle") || path.contains("glitchy_mantle")) {
                stats.dodgeBonus += 0.12 * scale;
                stats.critChance += 0.10 * scale;
                stats.passiveEffects.add(StatusEffects.SPEED);
            } else if (path.contains("leafy_mantle")) {
                stats.passiveEffects.add(StatusEffects.REGENERATION);
                stats.damageReduction += 0.08 * scale;
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "rel_hp", EntityAttributes.MAX_HEALTH, 4.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            } else if (path.contains("rage_glove")) {
                stats.damageMultiplier += 0.15 * scale;
                stats.critChance += 0.10 * scale;
                stats.fireAttack = true;
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "rel_atk", EntityAttributes.ATTACK_DAMAGE, 3.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            } else if (path.contains("holy_locket")) {
                stats.passiveEffects.add(StatusEffects.REGENERATION);
                stats.cureHarmfulEffects = true;
                stats.damageMultiplier += 0.10 * scale;
            } else if (path.contains("shadow_glaive")) {
                stats.critChance += 0.14 * scale;
                stats.critDamageBonus += 0.25 * scale;
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "rel_atk", EntityAttributes.ATTACK_DAMAGE, 3.5 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            } else if (path.contains("bastion_ring") || path.contains("magma_walker") || path.contains("blazing_flask")) {
                stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
                stats.damageReduction += 0.10 * scale;
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "rel_arm", EntityAttributes.ARMOR, 4.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            } else if (path.contains("jellyfish_necklace") || path.contains("aqua_walker") || path.contains("amphibian_boot") || path.contains("drowned_belt")) {
                stats.passiveEffects.add(StatusEffects.WATER_BREATHING);
                stats.thornsRatio += 0.16 * scale;
                stats.passiveEffects.add(StatusEffects.SPEED);
            } else if (path.contains("kinetic_belt") || path.contains("roller_skate") || path.contains("springy_boot") || path.contains("cut_glass_boot")) {
                stats.passiveEffects.add(StatusEffects.SPEED);
                stats.passiveEffects.add(StatusEffects.JUMP_BOOST);
                stats.dodgeBonus += 0.08 * scale;
                applyOrMirrorAttribute(elara, slotIdx, "rel_fall", EntityAttributes.SAFE_FALL_DISTANCE, 6.0,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            } else if (path.contains("hunting_belt")) {
                stats.critChance += 0.08 * scale;
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "rel_atk", EntityAttributes.ATTACK_DAMAGE, 2.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                    applyOrMirrorAttribute(elara, slotIdx, "rel_luck", EntityAttributes.LUCK, 2.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            } else if (path.contains("clot_of_time") || path.contains("delay_ring")) {
                stats.damageReduction += 0.14 * scale;
                stats.skillEnergyRate += 0.22 * scale;
            } else if (path.contains("sphere_of_self_sacrifice") || path.contains("soul_devourer")) {
                stats.lifestealRatio += 0.12 * scale;
                stats.damageMultiplier += 0.12 * scale;
                stats.passiveEffects.add(StatusEffects.REGENERATION);
            } else if (path.contains("stellar_catalyst")) {
                stats.critChance += 0.12 * scale;
                stats.skillEnergyRate += 0.20 * scale;
            } else if (path.contains("slimy_heart")) {
                stats.passiveEffects.add(StatusEffects.REGENERATION);
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "rel_hp", EntityAttributes.MAX_HEALTH, 6.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            }
        }

        // === L_Ender's Cataclysm Curios (cataclysm:*) ===
        if ("cataclysm".equals(ns)) {
            if (path.contains("blazing_grips")) {
                stats.fireAttack = true;
                stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
                stats.damageMultiplier += 0.10 * scale;
            } else if (path.contains("chitin_claw")) {
                stats.critChance += 0.12 * scale;
                stats.critDamageBonus += 0.22 * scale;
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "cat_atk", EntityAttributes.ATTACK_DAMAGE, 2.5 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            } else if (path.contains("sticky_gloves")) {
                stats.skillEnergyRate += 0.15 * scale;
                stats.damageMultiplier += 0.08 * scale;
            } else if (path.contains("sturdy_boots")) {
                stats.damageReduction += 0.10 * scale;
                applyOrMirrorAttribute(elara, slotIdx, "cat_fall", EntityAttributes.SAFE_FALL_DISTANCE, 5.0,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "cat_kb", EntityAttributes.KNOCKBACK_RESISTANCE, 0.4,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            } else if (path.contains("unbreakable_skull")) {
                stats.damageReduction += 0.16 * scale;
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "cat_hp", EntityAttributes.MAX_HEALTH, 6.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                    applyOrMirrorAttribute(elara, slotIdx, "cat_tgh", EntityAttributes.ARMOR_TOUGHNESS, 3.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            } else if (path.contains("sandstorm_in_a_bottle")) {
                stats.dodgeBonus += 0.10 * scale;
                stats.passiveEffects.add(StatusEffects.SPEED);
                stats.passiveEffects.add(StatusEffects.JUMP_BOOST);
                applyOrMirrorAttribute(elara, slotIdx, "cat_fall", EntityAttributes.SAFE_FALL_DISTANCE, 6.0,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            } else if (path.contains("necklace_of_the_desert")) {
                stats.damageReduction += 0.10 * scale;
                stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "cat_arm", EntityAttributes.ARMOR, 4.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            }
        }

        // === Reliquary (reliquary:*) & Enigmatic Legacy (enigmaticlegacy:*) ===
        if ("reliquary".equals(ns)) {
            if (path.contains("phoenix_down")) {
                stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
                stats.passiveEffects.add(StatusEffects.REGENERATION);
                stats.damageReduction += 0.15 * scale;
            } else if (path.contains("angelic_feather")) {
                stats.passiveEffects.add(StatusEffects.SPEED);
                stats.passiveEffects.add(StatusEffects.JUMP_BOOST);
                stats.dodgeBonus += 0.08 * scale;
                applyOrMirrorAttribute(elara, slotIdx, "rq_fall", EntityAttributes.SAFE_FALL_DISTANCE, 12.0,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            } else if (path.contains("kraken_shell")) {
                stats.passiveEffects.add(StatusEffects.WATER_BREATHING);
                stats.damageReduction += 0.10 * scale;
                if (!alreadyHadStats) {
                    applyOrMirrorAttribute(elara, slotIdx, "rq_arm", EntityAttributes.ARMOR, 4.0 * scale,
                        EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                }
            } else if (path.contains("salamander_eye")) {
                stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
                stats.cureHarmfulEffects = true;
            } else if (path.contains("witherless_rose")) {
                stats.cureHarmfulEffects = true;
                stats.passiveEffects.add(StatusEffects.REGENERATION);
            } else if (path.contains("mercy_cross")) {
                stats.damageMultiplier += 0.15 * scale;
                stats.critChance += 0.10 * scale;
            }
        }
        if ("enigmaticlegacy".equals(ns) || "enigmaticaddons".equals(ns)) {
            if (path.contains("cursed_ring") || path.contains("berserk")) {
                stats.damageMultiplier += 0.20 * scale;
                stats.critChance += 0.12 * scale;
                stats.lifestealRatio += 0.08 * scale;
            } else if (path.contains("the_cube")) {
                stats.damageReduction += 0.18 * scale;
                stats.damageMultiplier += 0.15 * scale;
                stats.cureHarmfulEffects = true;
                stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
            } else if (path.contains("monster_charm")) {
                stats.damageMultiplier += 0.14 * scale;
            } else if (path.contains("void_pearl")) {
                stats.lifestealRatio += 0.10 * scale;
                stats.passiveEffects.add(StatusEffects.WATER_BREATHING);
                stats.cureHarmfulEffects = true;
            }
        }
        if ("majruszsaccessories".equals(ns)) {
            if (path.contains("idol_of_fertility") || path.contains("secret_ingredient")) {
                stats.passiveEffects.add(StatusEffects.REGENERATION);
                stats.skillEnergyRate += 0.12 * scale;
            } else if (path.contains("adventurer_kit") || path.contains("lucky_rock") || path.contains("golden_dice")) {
                applyOrMirrorAttribute(elara, slotIdx, "maj_luck", EntityAttributes.LUCK, 2.0 * scale,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
                stats.critChance += 0.08 * scale;
            } else if (path.contains("swimmer_guide")) {
                stats.passiveEffects.add(StatusEffects.WATER_BREATHING);
                stats.passiveEffects.add(StatusEffects.SPEED);
            } else if (path.contains("miner_guide")) {
                stats.passiveEffects.add(StatusEffects.HASTE);
            } else if (path.contains("white_flag")) {
                stats.damageReduction += 0.10 * scale;
            }
        }

        if (combined.contains("vampir") || combined.contains("blood") || combined.contains("leech") || combined.contains("吸血")) {
            stats.lifestealRatio += 0.08 * scale;
        }
        if (combined.contains("power_glove") || combined.contains("feral_claw") || combined.contains("strength") || combined.contains("力量") || combined.contains("狂战")) {
            if (!alreadyHadStats) {
                applyOrMirrorAttribute(elara, slotIdx, "kw_atk", EntityAttributes.ATTACK_DAMAGE, 2.5 * scale,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            }
            stats.damageMultiplier += 0.08 * scale;
        }
        if (combined.contains("crit") || combined.contains("assassin") || combined.contains("暴击") || combined.contains("致命")) {
            stats.critChance += 0.12 * scale;
            stats.critDamageBonus += 0.25 * scale;
        }
        if (combined.contains("crystal_heart") || combined.contains("heart") || combined.contains("vitality") || combined.contains("生命") || combined.contains("血")) {
            if (!alreadyHadStats) {
                applyOrMirrorAttribute(elara, slotIdx, "kw_hp", EntityAttributes.MAX_HEALTH, 6.0 * scale,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            }
        }
        if (combined.contains("cross_necklace") || combined.contains("aegis") || combined.contains("fortif") || combined.contains("守护") || combined.contains("庇护")) {
            stats.damageReduction += 0.10 * scale;
            if (!alreadyHadStats) {
                applyOrMirrorAttribute(elara, slotIdx, "kw_arm", EntityAttributes.ARMOR, 3.0 * scale,
                    EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            }
        }
        if (combined.contains("thorn") || combined.contains("shock_pendant") || combined.contains("flame_pendant") || combined.contains("荆棘") || combined.contains("反伤")) {
            stats.thornsRatio += 0.18 * scale;
        }
        if (combined.contains("obsidian_skull") || combined.contains("fire_gauntlet") || combined.contains("flame") || combined.contains("火免") || combined.contains("抗火")) {
            stats.passiveEffects.add(StatusEffects.FIRE_RESISTANCE);
        }
        if (combined.contains("night_vision") || combined.contains("goggles") || combined.contains("夜视")) {
            stats.passiveEffects.add(StatusEffects.NIGHT_VISION);
        }
        if (combined.contains("snorkel") || combined.contains("flippers") || combined.contains("aqua") || combined.contains("水下")) {
            stats.passiveEffects.add(StatusEffects.WATER_BREATHING);
        }
        if (combined.contains("running_shoes") || combined.contains("hermes") || combined.contains("agility") || combined.contains("swift") || combined.contains("疾风") || combined.contains("迅捷")) {
            stats.passiveEffects.add(StatusEffects.SPEED);
            stats.dodgeBonus += 0.06 * scale;
        }
        if (combined.contains("cloud_in_a_bottle") || combined.contains("spring") || combined.contains("feather") || combined.contains("跳跃")) {
            stats.passiveEffects.add(StatusEffects.JUMP_BOOST);
            applyOrMirrorAttribute(elara, slotIdx, "kw_fall", EntityAttributes.SAFE_FALL_DISTANCE, 4.0,
                EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
        }
        if (combined.contains("regen") || combined.contains("healing") || combined.contains("再生") || combined.contains("回复")) {
            stats.passiveEffects.add(StatusEffects.REGENERATION);
        }
        if (combined.contains("lucky") || combined.contains("clover") || combined.contains("fortune") || combined.contains("幸运")) {
            applyOrMirrorAttribute(elara, slotIdx, "kw_luck", EntityAttributes.LUCK, 2.0 * scale,
                EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
        }
        if (combined.contains("mana") || combined.contains("arcane") || combined.contains("spell") || combined.contains("魔力") || combined.contains("星辉")) {
            stats.skillEnergyRate += 0.16 * scale;
            stats.damageMultiplier += 0.06 * scale;
        }

        // If an accessory has an explicit enhancement level (+1..+20) AND had no explicit attributes yet, reward the enhancement!
        if (enhanceLevel > 0 && !alreadyHadStats) {
            applyOrMirrorAttribute(elara, slotIdx, "enh_atk", EntityAttributes.ATTACK_DAMAGE, enhanceLevel * 0.75,
                EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            applyOrMirrorAttribute(elara, slotIdx, "enh_hp", EntityAttributes.MAX_HEALTH, enhanceLevel * 1.0,
                EntityAttributeModifier.Operation.ADD_VALUE, desiredMods, stats);
            stats.damageMultiplier += Math.min(0.45, enhanceLevel * 0.03);
        }
    }

    private static int detectEnhancementLevel(ItemStack stack, String displayName) {
        int lvl = 0;
        // 1. Native Relics quality/level detection via DataComponents/IRelicItem
        if (relicItemInterface != null && relicItemInterface.isInstance(stack.getItem())) {
            try {
                Method m = stack.getItem().getClass().getMethod("getRelicData", LivingEntity.class, ItemStack.class);
                Object data = m.invoke(stack.getItem(), null, stack);
                if (data != null) {
                    try {
                        Object lvlData = data.getClass().getMethod("getLevelingData").invoke(data);
                        if (lvlData != null) {
                            Object lvObj = lvlData.getClass().getMethod("getLevel").invoke(lvlData);
                            if (lvObj instanceof Number n && n.intValue() > lvl) {
                                lvl = Math.min(15, n.intValue());
                            }
                        }
                    } catch (Throwable ignored) {}
                    try {
                        Object flawless = data.getClass().getMethod("isFlawless").invoke(data);
                        if (Boolean.TRUE.equals(flawless)) lvl = Math.max(lvl, 6);
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
        }
        // 2. Generic CUSTOM_DATA enhancement/tier/star fields
        NbtComponent custom = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (custom != null && !custom.isEmpty()) {
            NbtCompound nbt = custom.copyNbt();
            for (String k : new String[]{"enhance", "enhance_level", "enhancement", "level", "upgrade", "tier", "rank", "stars", "star", "reforge_level", "quality"}) {
                int v = nbt.getInt(k, 0);
                if (v > lvl && v <= 30) lvl = v;
            }
        }
        // 3. Display name fallback (+1..+20, Lv.X, ★X)
        if (lvl == 0 && displayName != null) {
            Matcher m = PLUS_LEVEL_PATTERN.matcher(displayName);
            if (m.find()) {
                try { lvl = Math.min(30, Integer.parseInt(m.group(1))); } catch (NumberFormatException ignored) {}
            }
        }
        return lvl;
    }
}
