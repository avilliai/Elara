package xyz.apollodorus.elara.entity.work;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.*;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;
import xyz.apollodorus.elara.entity.ElaraEntity;

import java.util.*;

/**
 * ?????????????????????????????????????????
 */
public final class ItemAppraiser {
    private ItemAppraiser() {}

    public enum ItemCategory {
        WEAPON, ARMOR, TOOL, FOOD, ORE_GEM, VOID_MAGIC, BUILDING, UTILITY, JUNK
    }

    public record Evaluation(
            ItemCategory category,
            int score,              // 0 ~ 100 ???
            int elaraPreference,   // -100(????) ~ +100(????)
            String qualityDescription,
            String elaraComment
    ) {}

    private static final Set<String> DISLIKED_KEYS = Set.of(
            "rotten_flesh", "poisonous_potato", "spider_eye", "fermented_spider_eye",
            "toxic", "waste", "filth", "sludge", "dung"
    );

    private static final Set<String> SWEET_KEYS = Set.of(
            "cake", "cookie", "pie", "sweet_berries", "honey", "honeycomb",
            "apple", "golden_apple", "sugar", "pudding", "chocolate", "candy",
            "ice_cream", "pastry", "donut", "bread"
    );

    private static final Set<String> SEA_KEYS = Set.of(
            "seal", "fish", "salmon", "cod", "nautilus_shell", "heart_of_the_sea",
            "prismarine", "sponge", "coral", "kelp", "water_bucket"
    );

    private static final Set<String> VOID_COSMIC_KEYS = Set.of(
            "ender_pearl", "eye_of_ender", "nether_star", "echo_shard", "amethyst",
            "shulker", "void", "star", "astral", "singularity", "quantum", "frequency",
            "resonator", "dark_matter", "spatial", "crystal"
    );

    public static Evaluation evaluate(ItemStack stack, ElaraEntity elara) {
        if (stack == null || stack.isEmpty()) {
            return new Evaluation(ItemCategory.JUNK, 0, 0, "空", "两手空空呢");
        }

        Item item = stack.getItem();
        Identifier id = Registries.ITEM.getId(item);
        String path = id.getPath().toLowerCase(Locale.ROOT);
        String ns = id.getNamespace().toLowerCase(Locale.ROOT);

        int baseScore = 10;
        int preference = 0;
        ItemCategory cat = ItemCategory.UTILITY;
        String comment = null;

        for (String bad : DISLIKED_KEYS) {
            if (path.contains(bad)) {
                return new Evaluation(ItemCategory.JUNK, 5, -80, "剧毒/垃圾", "唔…这东西脏兮兮的，快扔掉啦");
            }
        }

        for (String sweet : SWEET_KEYS) {
            if (path.contains(sweet)) {
                preference += 60;
                comment = "甜甜的点心！闻起来就好香~";
                break;
            }
        }

        for (String sea : SEA_KEYS) {
            if (path.contains(sea)) {
                preference += 45;
                if (comment == null) comment = "透亮的海边结晶，颜色真好看~";
                break;
            }
        }

        for (String cosmic : VOID_COSMIC_KEYS) {
            if (path.contains(cosmic)) {
                preference += 55;
                if (comment == null) comment = "沉甸甸的矿物原石，挖矿还算小有收获嘛";
                break;
            }
        }

        EquippableComponent equippable = stack.get(DataComponentTypes.EQUIPPABLE);
        if (equippable != null && isWearableArmorSlot(equippable.slot())) {
            cat = ItemCategory.ARMOR;
            baseScore = 35 + getArmorRating(stack);
        } else if (isWeaponLike(stack, path)) {
            cat = ItemCategory.WEAPON;
            baseScore = 40 + (int)(getWeaponDamage(stack) * 6);
            if (stack.hasEnchantments()) baseScore += 15;
        } else if (isToolLike(path)) {
            cat = ItemCategory.TOOL;
            baseScore = 40 + getTierBonus(path);
            if (stack.hasEnchantments()) baseScore += 15;
        } else if (stack.contains(DataComponentTypes.FOOD)) {
            cat = ItemCategory.FOOD;
            FoodComponent food = stack.get(DataComponentTypes.FOOD);
            int nutrition = food != null ? food.nutrition() : 2;
            baseScore = Math.min(100, 20 + nutrition * 10);
            if (preference == 0) preference = 20;
        } else if (isValuableMineral(path, ns)) {
            cat = ItemCategory.ORE_GEM;
            baseScore = getMineralScore(path);
            preference += 30;
            if (comment == null) comment = "亮晶晶的宝石矿产，今天运气不错嘛~";
        } else if (item instanceof BlockItem) {
            cat = ItemCategory.BUILDING;
            baseScore = 25;
        }

        Rarity rarity = stack.getRarity();
        if (rarity == Rarity.UNCOMMON) baseScore += 15;
        else if (rarity == Rarity.RARE) baseScore += 25;
        else if (rarity == Rarity.EPIC) baseScore += 40;

        int finalScore = Math.max(0, Math.min(100, baseScore));
        int finalPref = Math.max(-100, Math.min(100, preference));

        String qualityDesc = finalScore >= 85 ? "极品/神装" :
                finalScore >= 65 ? "精良/实用" :
                finalScore >= 40 ? "普通/合格" : "粗劣/杂物";

        if (comment == null) {
            if (finalScore >= 80) comment = "真是一件不得了的极品装备呢，漂泊者好厉害！";
            else if (finalScore >= 50) comment = "还挺趁手的实用家伙，平时冒险正好用得上";
            else comment = "马马虎虎能凑合着用，之后有好的再换掉吧";
        }

        return new Evaluation(cat, finalScore, finalPref, qualityDesc, comment);
    }

    private static boolean isWearableArmorSlot(EquipmentSlot slot) {
        return slot == EquipmentSlot.HEAD || slot == EquipmentSlot.CHEST
                || slot == EquipmentSlot.LEGS || slot == EquipmentSlot.FEET;
    }

    public static boolean isWeaponLike(ItemStack stack, String path) {
        return path.contains("sword") || path.contains("blade") || path.contains("axe")
                || path.contains("bow") || path.contains("crossbow") || path.contains("spear")
                || path.contains("trident") || path.contains("wand") || path.contains("staff")
                || path.contains("dagger") || path.contains("scythe") || path.contains("hammer")
                || isFirearmLike(path);
    }

    public static boolean isFirearmLike(String path) {
        String p = path.toLowerCase();
        return p.contains("gun") || p.contains("rifle") || p.contains("pistol")
                || p.contains("shotgun") || p.contains("sniper") || p.contains("blaster")
                || p.contains("cannon") || p.contains("smg") || p.contains("revolver")
                || p.contains("tacz") || p.contains("pointblank") || p.contains("cgm")
                || p.contains("firearm");
    }

    private static boolean isToolLike(String path) {
        return path.contains("pickaxe") || path.contains("shovel") || path.contains("hoe")
                || path.contains("shears") || path.contains("fishing_rod") || path.contains("wrench");
    }

    private static int getTierBonus(String path) {
        if (path.contains("netherite")) return 35;
        if (path.contains("diamond")) return 28;
        if (path.contains("iron")) return 18;
        if (path.contains("gold")) return 14;
        if (path.contains("stone")) return 10;
        return 5;
    }

    private static boolean isValuableMineral(String path, String ns) {
        return path.contains("diamond") || path.contains("netherite") ||
                path.contains("emerald") || path.contains("ancient_debris") ||
                path.contains("gold_ingot") || path.contains("iron_ingot") ||
                path.contains("copper_ingot") || path.contains("redstone") ||
                path.contains("lapis") || path.contains("ingot") || path.contains("gem");
    }

    private static int getMineralScore(String path) {
        if (path.contains("netherite") || path.contains("ancient_debris")) return 95;
        if (path.contains("diamond")) return 85;
        if (path.contains("emerald")) return 75;
        if (path.contains("gold")) return 65;
        if (path.contains("iron")) return 55;
        if (path.contains("lapis") || path.contains("redstone")) return 50;
        return 40;
    }

    public static boolean isBetterEquipment(ItemStack newStack, ItemStack oldStack, EquipmentSlot slot) {
        if (newStack == null || newStack.isEmpty()) return false;
        if (oldStack == null || oldStack.isEmpty()) return true;

        if (slot.getType() == EquipmentSlot.Type.HUMANOID_ARMOR) {
            int newProt = getArmorRating(newStack);
            int oldProt = getArmorRating(oldStack);
            if (newProt != oldProt) return newProt > oldProt;
        } else if (slot == EquipmentSlot.MAINHAND) {
            float newDmg = getWeaponDamage(newStack);
            float oldDmg = getWeaponDamage(oldStack);
            if (Math.abs(newDmg - oldDmg) > 0.1f) return newDmg > oldDmg;
        }
        return newStack.getRarity().ordinal() > oldStack.getRarity().ordinal();
    }

    public static int getArmorRating(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0;
        double armorAttr = 0.0;
        double toughAttr = 0.0;
        var mods = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (mods != null) {
            for (var entry : mods.modifiers()) {
                if (entry.attribute().equals(net.minecraft.entity.attribute.EntityAttributes.ARMOR)) {
                    armorAttr += entry.modifier().value();
                } else if (entry.attribute().equals(net.minecraft.entity.attribute.EntityAttributes.ARMOR_TOUGHNESS)) {
                    toughAttr += entry.modifier().value();
                }
            }
        }
        int base;
        if (armorAttr > 0.0 || toughAttr > 0.0) {
            base = (int) Math.round(armorAttr * 4.5 + toughAttr * 3.0);
        } else {
            String path = Registries.ITEM.getId(stack.getItem()).getPath();
            if (path.contains("netherite")) base = 35;
            else if (path.contains("diamond")) base = 28;
            else if (path.contains("iron")) base = 18;
            else if (path.contains("chainmail")) base = 14;
            else if (path.contains("golden")) base = 12;
            else if (path.contains("leather")) base = 8;
            else base = 10;
        }
        var ench = stack.getEnchantments();
        if (ench != null && !ench.isEmpty()) {
            int totalLevels = 0;
            for (var e : ench.getEnchantmentEntries()) totalLevels += e.getIntValue();
            base += Math.min(24, 4 + totalLevels * 2);
        }
        return base;
    }

    public static float getWeaponDamage(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0.0f;
        double bonus = 0.0;
        var mods = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (mods != null) {
            for (var entry : mods.modifiers()) {
                if (entry.attribute().equals(net.minecraft.entity.attribute.EntityAttributes.ATTACK_DAMAGE)) {
                    bonus += entry.modifier().value();
                }
            }
        }
        float base;
        if (bonus > 0.0) {
            base = 1.0f + (float) bonus;
        } else {
            String path = Registries.ITEM.getId(stack.getItem()).getPath();
            base = 1.0f;
            if (path.contains("netherite")) base = 8.0f;
            else if (path.contains("diamond")) base = 7.0f;
            else if (path.contains("iron")) base = 6.0f;
            else if (path.contains("golden")) base = 4.0f;
            else if (path.contains("stone")) base = 5.0f;
            else if (path.contains("wooden")) base = 4.0f;
            else if (stack.isOf(xyz.apollodorus.elara.item.ModItems.STARBELL_STAFF)) base = 5.0f;
            if (path.contains("axe")) base += 2.0f;
        }
        var ench = stack.getEnchantments();
        if (ench != null && !ench.isEmpty()) {
            int totalLevels = 0;
            for (var e : ench.getEnchantmentEntries()) totalLevels += e.getIntValue();
            base += 1.0f + totalLevels * 0.75f;
        }
        return base;
    }

    public static void reactToAcquisition(ElaraEntity elara, ItemStack stack) {
        if (elara == null || stack == null || stack.isEmpty()) return;
        Evaluation eval = evaluate(stack, elara);
        if (eval.elaraPreference() >= 50) {
            xyz.apollodorus.elara.ai.MoodManager.tryEventProactive(elara, "收获珍贵宝物: " + stack.getName().getString() + "，Elara感到非常惊喜");
            if (elara.getRandom().nextFloat() < 0.4f) {
                xyz.apollodorus.elara.ai.SpeechBus.speak(elara, eval.elaraComment());
            }
        } else if (eval.elaraPreference() <= -40) {
            xyz.apollodorus.elara.ai.MoodManager.tryEventProactive(elara, "捡到脏兮兮的杂物: " + stack.getName().getString() + "，Elara嫌弃地皱了皱眉");
            if (elara.getRandom().nextFloat() < 0.3f) {
                xyz.apollodorus.elara.ai.SpeechBus.speak(elara, eval.elaraComment());
            }
        }
    }

    public static double evaluateItemScore(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0.0;
        Evaluation ev = evaluate(stack, null);
        return ev.score() + (ev.elaraPreference() * 0.2);
    }


    public static String summarizeInventory(ElaraEntity elara) {
        StringBuilder sb = new StringBuilder("Elara随身背包品质与偏好评估：");
        boolean any = false;
        for (int i = 0; i < elara.getInventory().size(); i++) {
            ItemStack stack = elara.getInventory().getStack(i);
            if (stack.isEmpty()) continue;
            Evaluation ev = evaluate(stack, elara);
            if (ev.score() >= 60 || Math.abs(ev.elaraPreference()) >= 40) {
                any = true;
                sb.append("[").append(stack.getName().getString()).append(": ")
                  .append(ev.qualityDescription()).append(", ")
                  .append(ev.elaraComment()).append("] ");
            }
        }
        return any ? sb.toString() : "随身物品普通，暂无稀有珍品或极具偏好之物。";
    }

}
