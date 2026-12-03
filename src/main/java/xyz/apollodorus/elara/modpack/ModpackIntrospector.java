package xyz.apollodorus.elara.modpack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.consume.UseAction;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.ElaraEntity;
import xyz.apollodorus.elara.modpack.LearnedKnowledgeStore.SkillEntry;
import xyz.apollodorus.elara.util.CompanionFinder;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime Modpack Introspector &amp; Passive Demonstration Learner:
 * <ul>
 *   <li>Classifies unknown modded guns, wands, tools, curios/trinkets, and interactive station blocks at runtime;</li>
 *   <li>Applies passive attribute modifiers from modded accessories/trinkets carried in Elara's backpack;</li>
 *   <li>Watches the player repeatedly operate modded blocks (e.g. cranking Create's hand crank) and records how they work!</li>
 * </ul>
 */
public final class ModpackIntrospector {
    private static final Set<String> CURIO_NAMESPACES = Set.of(
        "artifacts", "trinkets", "accessories", "curios", "relics", "things", "botania", "nameless_trinkets"
    );
    private static final Set<String> RANGED_KEYWORDS = Set.of(
        "gun", "rifle", "pistol", "shotgun", "sniper", "smg", "carbine", "musket", "revolver",
        "blaster", "launcher", "cannon", "wand", "scepter", "crossbow", "bow", "staff"
    );

    private record BlockTapCounter(String blockId, int count, long firstTick) {}
    private static final Map<UUID, BlockTapCounter> RECENT_TAPS = new ConcurrentHashMap<>();

    private ModpackIntrospector() {}

    /** Registers passive observation hooks so Elara learns modded blocks when the player uses them nearby! */
    public static void registerObservationHooks() {
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClient() || !(player instanceof ServerPlayerEntity sp)) return ActionResult.PASS;
            if (player.getClass().getName().contains("FakePlayer")) return ActionResult.PASS;

            BlockPos pos = hitResult.getBlockPos();
            BlockState st = world.getBlockState(pos);
            Identifier bid = Registries.BLOCK.getId(st.getBlock());
            if ("minecraft".equals(bid.getNamespace())) return ActionResult.PASS;

            ElaraEntity nearby = CompanionFinder.nearest(sp, 16.0);
            if (nearby == null || !nearby.isOwner(sp)) return ActionResult.PASS;

            long now = world.getTime();
            String idStr = bid.toString();
            BlockTapCounter prev = RECENT_TAPS.get(sp.getUuid());
            if (prev != null && prev.blockId.equals(idStr) && now - prev.firstTick <= 200L) {
                int nextCount = prev.count + 1;
                RECENT_TAPS.put(sp.getUuid(), new BlockTapCounter(idStr, nextCount, prev.firstTick));
                if (nextCount == 4 && LearnedKnowledgeStore.get(idStr) == null) {
                    String locName = st.getBlock().getName().getString();
                    LearnedKnowledgeStore.learn(idStr, "block_station", "hold_use", 5,
                        "观察玩家学会：站在「" + locName + "」旁持续右键即可驱动/操作它");
                }
            } else {
                RECENT_TAPS.put(sp.getUuid(), new BlockTapCounter(idStr, 1, now));
            }
            return ActionResult.PASS;
        });
    }

    /** True if {@code stack} is a modded gun, wand, bow, or learned ranged weapon. */
    public static boolean isModdedRangedOrGun(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Identifier id = Registries.ITEM.getId(stack.getItem());
        if (id.getNamespace().equals(ElaraMod.MOD_ID)) return false; // Elara's own wand uses her bespoke combo kit

        SkillEntry learned = LearnedKnowledgeStore.get(id.toString());
        if (learned != null && "ranged_weapon".equals(learned.category)) return true;

        UseAction action = stack.getUseAction();
        if (action == UseAction.BOW || action == UseAction.CROSSBOW || action == UseAction.SPEAR) {
            return !"minecraft".equals(id.getNamespace());
        }
        if (!"minecraft".equals(id.getNamespace())) {
            String p = id.getPath().toLowerCase(Locale.ROOT);
            for (String kw : RANGED_KEYWORDS) {
                if (p.contains(kw)) return true;
            }
            String ns = id.getNamespace().toLowerCase(Locale.ROOT);
            if (ns.contains("tacz") || ns.contains("gun") || ns.contains("pointblank") || ns.contains("warfare")) {
                return true;
            }
        }
        return false;
    }

    /** Searches Elara's hand + backpack for the best modded gun/ranged weapon and equips it to MAINHAND if found. */
    public static ItemStack findAndEquipModdedRanged(ElaraEntity elara) {
        ItemStack held = elara.getEquippedStack(EquipmentSlot.MAINHAND);
        if (isModdedRangedOrGun(held)) return held;

        SimpleInventory inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (isModdedRangedOrGun(s)) {
                ItemStack chosen = inv.removeStack(i);
                elara.equipStack(EquipmentSlot.MAINHAND, chosen);
                if (!held.isEmpty()) inv.addStack(held);
                return chosen;
            }
        }
        return ItemStack.EMPTY;
    }

    /** True if {@code stack} looks like a modded curio / trinket / accessory. */
    public static boolean isAccessoryOrCurio(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Identifier id = Registries.ITEM.getId(stack.getItem());
        SkillEntry learned = LearnedKnowledgeStore.get(id.toString());
        if (learned != null && "accessory".equals(learned.category)) return true;
        if (CURIO_NAMESPACES.contains(id.getNamespace())) return true;

        return stack.streamTags().anyMatch(t -> {
            String ns = t.id().getNamespace();
            String p = t.id().getPath();
            return ns.equals("trinkets") || ns.equals("accessories") || ns.equals("curios")
                || p.contains("ring") || p.contains("necklace") || p.contains("charm") || p.contains("belt");
        });
    }

    /**
     * Applies passive attribute bonuses (max health, speed, armor, attack, etc.) from up to 4 modded
     * accessories/curios carried in Elara's inventory so modpack trinkets genuinely buff her!
     */
    public static void tickAccessoryBuffs(ElaraEntity elara) {
        SimpleInventory inv = elara.getInventory();
        int applied = 0;
        for (int i = 0; i < inv.size() && applied < 4; i++) {
            ItemStack s = inv.getStack(i);
            if (!isAccessoryOrCurio(s)) continue;
            AttributeModifiersComponent mods = s.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
            if (mods == null) continue;
            int slotIdx = applied++;
            for (var entry : mods.modifiers()) {
                EntityAttributeInstance inst = elara.getAttributeInstance(entry.attribute());
                if (inst == null) continue;
                Identifier modId = Identifier.of(ElaraMod.MOD_ID, "curio_" + slotIdx + "_" + entry.modifier().id().getPath());
                if (!inst.hasModifier(modId)) {
                    inst.addTemporaryModifier(new EntityAttributeModifier(
                        modId, entry.modifier().value(), entry.modifier().operation()));
                }
            }
        }
    }

    /** Builds a JSON inspection report of modded items, nearby modded blocks, and learned skills for LLM reasoning. */
    public static String inspectModdedEnvironment(ElaraEntity elara, ServerPlayerEntity owner) {
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);

        JsonArray invItems = new JsonArray();
        appendStackInfo(invItems, "mainhand", elara.getEquippedStack(EquipmentSlot.MAINHAND));
        appendStackInfo(invItems, "offhand", elara.getEquippedStack(EquipmentSlot.OFFHAND));
        SimpleInventory inv = elara.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty()) appendStackInfo(invItems, "bag_" + i, s);
        }
        out.add("elaraItems", invItems);

        if (owner != null && !owner.getMainHandStack().isEmpty()) {
            JsonArray pArr = new JsonArray();
            appendStackInfo(pArr, "player_held", owner.getMainHandStack());
            out.add("playerHeld", pArr);
        }

        // Nearby modded or interactive blocks within 10 blocks
        JsonArray nearbyBlocks = new JsonArray();
        BlockPos center = elara.getBlockPos();
        var world = elara.getEntityWorld();
        Set<String> seenBlocks = new java.util.HashSet<>();
        for (int dx = -8; dx <= 8 && nearbyBlocks.size() < 16; dx++) {
            for (int dz = -8; dz <= 8 && nearbyBlocks.size() < 16; dz++) {
                for (int dy = -3; dy <= 4 && nearbyBlocks.size() < 16; dy++) {
                    BlockPos p = center.add(dx, dy, dz);
                    BlockState st = world.getBlockState(p);
                    if (st.isAir()) continue;
                    Block b = st.getBlock();
                    Identifier bid = Registries.BLOCK.getId(b);
                    boolean isModded = !"minecraft".equals(bid.getNamespace()) && !ElaraMod.MOD_ID.equals(bid.getNamespace());
                    boolean isKnown = LearnedKnowledgeStore.get(bid.toString()) != null;
                    if (!isModded && !isKnown) continue;
                    if (!seenBlocks.add(bid.toString())) continue;
                    JsonObject bo = new JsonObject();
                    bo.addProperty("id", bid.toString());
                    bo.addProperty("name", b.getName().getString());
                    bo.addProperty("pos", p.getX() + "," + p.getY() + "," + p.getZ());
                    SkillEntry se = LearnedKnowledgeStore.get(bid.toString());
                    if (se != null) bo.addProperty("learnedHowToUse", se.mode + " (" + se.intervalTicks + "t): " + se.note);
                    nearbyBlocks.add(bo);
                }
            }
        }
        out.add("nearbyModdedOrInteractiveBlocks", nearbyBlocks);

        JsonArray skills = new JsonArray();
        for (SkillEntry se : LearnedKnowledgeStore.all()) {
            JsonObject so = new JsonObject();
            so.addProperty("id", se.id);
            so.addProperty("category", se.category);
            so.addProperty("mode", se.mode);
            so.addProperty("intervalTicks", se.intervalTicks);
            so.addProperty("note", se.note);
            skills.add(so);
        }
        out.add("learnedSkillBook", skills);
        return out.toString();
    }

    private static void appendStackInfo(JsonArray arr, String slot, ItemStack s) {
        if (s == null || s.isEmpty()) return;
        Identifier id = Registries.ITEM.getId(s.getItem());
        JsonObject o = new JsonObject();
        o.addProperty("slot", slot);
        o.addProperty("id", id.toString());
        o.addProperty("name", s.getName().getString());
        o.addProperty("count", s.getCount());
        o.addProperty("isModdedRanged", isModdedRangedOrGun(s));
        o.addProperty("isAccessory", isAccessoryOrCurio(s));
        SkillEntry se = LearnedKnowledgeStore.get(id.toString());
        if (se != null) o.addProperty("learnedNote", se.note);
        arr.add(o);
    }
}
