#!/usr/bin/env python3
"""
Elara Multi-Version Synchronizer & Builder
==========================================
Single source of truth: Elara/src/ (Minecraft 1.21.11 Fabric).

Syncs shared Java logic + ALL assets/dialogue/lang/data into:
  - versions/1.21.1/common/  (Yarn 1.21.1+build.3 -> compiled into 1.21.1 Fabric & 1.21.1 NeoForge)
  - versions/1.20.1/common/  (Yarn 1.20.1+build.10 -> compiled into 1.20.1 Fabric & 1.20.1 NeoForge)

Hand-maintained version-specific files live in:
  - versions/<mc>/overrides/       (applied ON TOP of common/ after mechanical transforms)
  - versions/<mc>/fabric/          (thin Fabric loader entrypoint & registry adapters)
  - versions/<mc>/neoforge/        (thin NeoForge loader entrypoint & registry adapters)

Usage:
  python tools/sync_versions.py                  # sync 1.21.1 & 1.20.1
  python tools/sync_versions.py --only 1.21.1    # sync only 1.21.1
  python tools/sync_versions.py --build          # sync + build all 5 JARs + audit + stage into dist/
"""

from __future__ import annotations

import argparse
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC_MAIN_JAVA = ROOT / "src" / "main" / "java"
SRC_CLIENT_JAVA = ROOT / "src" / "client" / "java"
SRC_MAIN_RES = ROOT / "src" / "main" / "resources"
DIST_DIR = ROOT / "dist"

# Loader-owned files: each loader module (fabric/ or neoforge/) supplies its own implementation.
LOADER_OWNED_MAIN = {
    "xyz/apollodorus/elara/entity/ElaraEntities.java",
    "xyz/apollodorus/elara/block/ModBlocks.java",
    "xyz/apollodorus/elara/item/ModItems.java",
    "xyz/apollodorus/elara/net/ModNetworking.java",
    "xyz/apollodorus/elara/screen/ModScreens.java",
}

LOADER_OWNED_CLIENT: set[str] = set()


def read_mod_version() -> str:
    props = (ROOT / "gradle.properties").read_text(encoding="utf-8")
    m = re.search(r"^mod_version\s*=\s*(.+)$", props, re.MULTILINE)
    if not m:
        raise RuntimeError("Could not find mod_version in gradle.properties")
    return m.group(1).strip()


def sync_gradle_version(version_dir: Path, mod_version: str) -> None:
    gp = version_dir / "gradle.properties"
    if not gp.exists():
        return
    txt = gp.read_text(encoding="utf-8")
    new_txt = re.sub(r"^mod_version\s*=.*$", f"mod_version={mod_version}", txt, flags=re.MULTILINE)
    if new_txt != txt:
        gp.write_text(new_txt, encoding="utf-8")


def replace_dust_particle(code: str) -> str:
    """Rewrites `new DustParticleEffect(<colorExpr>, <scaleExpr>)` handling nested parens/ternaries safely."""
    out = []
    idx = 0
    needle = "new DustParticleEffect("
    while True:
        pos = code.find(needle, idx)
        if pos < 0:
            out.append(code[idx:])
            break
        out.append(code[idx:pos])
        i = pos + len(needle)
        depth = 1
        comma_pos = -1
        while i < len(code) and depth > 0:
            ch = code[i]
            if ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
                if depth == 0:
                    break
            elif ch == "," and depth == 1:
                comma_pos = i
            i += 1
        if comma_pos > 0 and depth == 0:
            color_expr = code[pos + len(needle):comma_pos].strip()
            scale_expr = code[comma_pos + 1:i].strip()
            out.append(f"new DustParticleEffect(net.minecraft.util.math.Vec3d.unpackRgb({color_expr}).toVector3f(), {scale_expr})")
            idx = i + 1
        else:
            out.append(needle)
            idx = pos + len(needle)
    return "".join(out)


def transform_common_1_21_1(rel_path: str, code: str) -> str:
    """Mechanically transforms 1.21.11 Yarn Java code into 1.21.1 Yarn Java code."""
    code = code.replace("\r\n", "\n")

    # 1. Basic Entity / World / Camera renames introduced in 1.21.2 - 1.21.11
    code = re.sub(r"\bgetEntityWorld\(\)", "getWorld()", code)
    code = re.sub(r"\bgetEntityPos\(\)", "getPos()", code)
    code = code.replace(".getCameraPos()", ".getPos()")
    code = code.replace(".getPlayerConfigEntry()", ".getGameProfile()")
    code = code.replace("AbstractBoatEntity", "BoatEntity")
    code = code.replace("Blocks.PALE_OAK_PLANKS", "Blocks.BIRCH_PLANKS")
    code = code.replace("Items.PALE_OAK_PLANKS", "Items.BIRCH_PLANKS")
    code = code.replace(".isGliding()", ".isFallFlying()")
    code = code.replace(".getPositiveHorizontalDegrees()", ".asRotation()")
    code = code.replace("Direction.fromHorizontalDegrees(", "Direction.fromRotation(")
    code = code.replace("Direction.byId(rel)", "Direction.byName(rel)")
    code = code.replace("PacketCodecs.BOOLEAN", "PacketCodecs.BOOL")
    code = code.replace("SoundEvents.ENTITY_GENERIC_DRINK.value()", "SoundEvents.ENTITY_GENERIC_DRINK")
    code = code.replace("SoundEvents.ENTITY_GENERIC_EAT.value()", "SoundEvents.ENTITY_GENERIC_EAT")
    code = code.replace("SoundEvents.ITEM_SHIELD_BLOCK.value()", "SoundEvents.ITEM_SHIELD_BLOCK")
    code = code.replace("nav.setCanOpenDoors(true);", "nav.setCanPathThroughDoors(true);")
    code = code.replace("elara.fallDistance = 0.0;", "elara.fallDistance = 0.0f;")
    code = code.replace("world.getFuelRegistry().isFuel(stack)", "net.minecraft.block.entity.AbstractFurnaceBlockEntity.canUseAsFuel(stack)")
    code = code.replace("player.getItemCooldownManager().set(stack, 15);", "player.getItemCooldownManager().set(this, 15);")

    # 2. DustParticleEffect(int rgb, float scale) -> DustParticleEffect(Vec3d.unpackRgb(rgb).toVector3f(), scale)
    code = replace_dust_particle(code)

    # 3. Entity.damage(ServerWorld, DamageSource, float) -> Entity.damage(DamageSource, float)
    code = re.sub(r"\.damage\(\s*(?:sw|world|serverWorld)\s*,\s*", ".damage(", code)
    code = re.sub(r"super\.damage\(\s*(?:sw|world|serverWorld)\s*,\s*", "super.damage(", code)

    # 4. Entity.dropStack(ServerWorld, ItemStack) -> Entity.dropStack(ItemStack)
    code = re.sub(r"\bdropStack\(\s*(?:sw|world|serverWorld)\s*,\s*", "dropStack(", code)

    # 5. Teleport 8-arg -> 7-arg in 1.21.1
    code = code.replace(
        "elara.teleport(destSw, owner.getX(), owner.getY(), owner.getZ(), java.util.Set.of(), owner.getYaw(), 0.0f, false);",
        "elara.teleport(destSw, owner.getX(), owner.getY(), owner.getZ(), java.util.Set.of(), owner.getYaw(), 0.0f);",
    )

    # 6. NbtCompound.getInt(key, default) -> 1.21.1 ternary
    code = re.sub(
        r"(\b\w+)\.getInt\((\"[^\"]+\"|\b\w+\b),\s*([^)]+)\)",
        r"(\1.contains(\2) ? \1.getInt(\2) : \3)",
        code,
    )

    # 7. NativeImageBackedTexture(() -> name, image) -> NativeImageBackedTexture(image)
    code = re.sub(
        r"new NativeImageBackedTexture\(\s*\(\)\s*->\s*[^,]+,\s*([^)]+)\)",
        r"new NativeImageBackedTexture(\1)",
        code,
    )

    # 8. DataComponentTypes.WEAPON / BLOCKS_ATTACKS / EQUIPPABLE (added in 1.21.2+) -> 1.21.1 equivalents
    code = code.replace("import net.minecraft.component.type.EquippableComponent;\n", "")
    code = re.sub(
        r"(\w+)\.contains\(DataComponentTypes\.WEAPON\)",
        r"(\1.getItem() instanceof net.minecraft.item.SwordItem || \1.getItem() instanceof net.minecraft.item.AxeItem || \1.getItem() instanceof net.minecraft.item.TridentItem || \1.getItem() instanceof net.minecraft.item.MaceItem)",
        code,
    )
    code = re.sub(
        r"(\w+)\.contains\(DataComponentTypes\.BLOCKS_ATTACKS\)",
        r"(\1.getItem() instanceof net.minecraft.item.ShieldItem)",
        code,
    )
    code = code.replace(
        "if (stack.get(DataComponentTypes.EQUIPPABLE) != null) return true;",
        "if (stack.getItem() instanceof net.minecraft.item.ArmorItem) return true;",
    )

    # 9. ItemStack.get(DataComponentTypes.EQUIPPABLE) blocks
    code = re.sub(
        r"EquippableComponent\s+(\w+)\s*=\s*([a-zA-Z0-9_.()]+)\.get\(DataComponentTypes\.EQUIPPABLE\);\s*"
        r"if\s*\(\1\s*!=\s*null\s*&&\s*\1\.slot\(\)\.getType\(\)\s*==\s*EquipmentSlot\.Type\.HUMANOID_ARMOR\)",
        r"if (\2.getItem() instanceof net.minecraft.item.ArmorItem)",
        code,
    )
    code = re.sub(
        r"EquippableComponent\s+(\w+)\s*=\s*([a-zA-Z0-9_.()]+)\.get\(DataComponentTypes\.EQUIPPABLE\);\s*"
        r"return\s+\1\s*!=\s*null\s*&&\s*\1\.slot\(\)\s*==\s*(\w+);",
        r"return \2.getItem() instanceof net.minecraft.item.ArmorItem __ai && __ai.getSlotType() == \3;",
        code,
    )
    code = re.sub(
        r"EquippableComponent\s+(\w+)\s*=\s*([a-zA-Z0-9_.()]+)\.get\(DataComponentTypes\.EQUIPPABLE\);\s*"
        r"if\s*\(\1\s*!=\s*null\s*&&\s*isWearableArmorSlot\(\1\.slot\(\)\)\)",
        r"if (\2.getItem() instanceof net.minecraft.item.ArmorItem)",
        code,
    )
    code = re.sub(
        r"EquippableComponent\s+(\w+)\s*=\s*([a-zA-Z0-9_.()]+)\.get\(DataComponentTypes\.EQUIPPABLE\);",
        r"net.minecraft.item.ArmorItem \1 = \2.getItem() instanceof net.minecraft.item.ArmorItem __a ? __a : null;",
        code,
    )
    code = re.sub(r"\b(eq|equippable)\.slot\(\)", r"\1.getSlotType()", code)

    # 10. EntityAttributes in 1.21.1 use GENERIC_ prefix!
    for attr in [
        "MAX_HEALTH", "FOLLOW_RANGE", "KNOCKBACK_RESISTANCE", "MOVEMENT_SPEED",
        "FLYING_SPEED", "ATTACK_DAMAGE", "ATTACK_KNOCKBACK", "ATTACK_SPEED",
        "ARMOR", "ARMOR_TOUGHNESS", "LUCK", "SAFE_FALL_DISTANCE", "STEP_HEIGHT",
        "SCALE", "GRAVITY", "JUMP_STRENGTH", "FALL_DAMAGE_MULTIPLIER",
    ]:
        code = re.sub(rf"\bEntityAttributes\.{attr}\b", f"EntityAttributes.GENERIC_{attr}", code)

    # 12. EnchantmentHelper.onTargetDamaged takes 3 args in 1.21.1
    code = re.sub(
        r"EnchantmentHelper\.onTargetDamaged\(([^,]+),\s*([^,]+),\s*([^,]+),\s*[^)]+\)",
        r"EnchantmentHelper.onTargetDamaged(\1, \2, \3)",
        code,
    )

    # 13. CameraMixin: Camera#update in 1.21.1 takes BlockView instead of World
    if rel_path.endswith("CameraMixin.java"):
        code = code.replace("import net.minecraft.world.World;", "import net.minecraft.world.BlockView;")
        code = code.replace("(World area,", "(BlockView area,")

    # 14. GameRendererMixin: GameRenderer#getFov in 1.21.1 returns double
    if rel_path.endswith("GameRendererMixin.java"):
        code = code.replace("CallbackInfoReturnable<Float>", "CallbackInfoReturnable<Double>")
        code = code.replace("cir.getReturnValueF()", "(float) cir.getReturnValueD()")
        code = code.replace("cir.setReturnValue(MathHelper.clamp(", "cir.setReturnValue((double) MathHelper.clamp(")

    # 15. CompanionScreen: registered by loader entrypoint
    if rel_path.endswith("CompanionScreen.java"):
        code = code.replace(
            "    public static void register() {\n        HandledScreens.register(ModScreens.COMPANION, CompanionScreen::new);\n    }",
            "    public static void register() {\n        // Registered by loader entrypoint\n    }",
        )

    # 16. SkinSelectorScreen: onFilesDropped -> filesDragged in 1.21.1
    if rel_path.endswith("SkinSelectorScreen.java"):
        code = code.replace("public void onFilesDropped(List<Path> paths)", "public void filesDragged(List<Path> paths)")

    # 16b. ScreenHandlerMixin: setReceivedStack(int, ItemStack) -> setStackInSlot(int, int, ItemStack) in 1.21.1 & 1.20.1
    if rel_path.endswith("ScreenHandlerMixin.java"):
        code = code.replace('@Inject(method = "setReceivedStack",', '@Inject(method = "setStackInSlot",')
        code = code.replace("(int slot, ItemStack stack, CallbackInfo ci)", "(int slot, int revision, ItemStack stack, CallbackInfo ci)")

    # 17. MomModeSupport javadoc reference to Fabric API -> loader-neutral
    if rel_path.endswith("MomModeSupport.java"):
        code = code.replace(
            "{@link net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents#ALLOW_DEATH}",
            "player lethal-damage hook (Fabric ALLOW_DEATH / NeoForge LivingDeathEvent)",
        )

    # 17b. UseAction package move
    code = code.replace("import net.minecraft.item.consume.UseAction;", "import net.minecraft.util.UseAction;")

    # 17c. WorkGoal: isOpaqueFullCube() -> isOpaqueFullCube(sw, pos)
    if rel_path.endswith("WorkGoal.java"):
        code = code.replace("sw.getBlockState(stepHead).isOpaqueFullCube()", "sw.getBlockState(stepHead).isOpaqueFullCube(sw, stepHead)")
        code = code.replace("sw.getBlockState(stepBody).isOpaqueFullCube()", "sw.getBlockState(stepBody).isOpaqueFullCube(sw, stepBody)")

    # 17d. CompanionImmersionManager: velocityModified = true (works across Fabric & NeoForge!)
    if rel_path.endswith("CompanionImmersionManager.java"):
        code = code.replace(
            "owner.networkHandler.sendPacket(new net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket(owner));",
            "owner.velocityModified = true;",
        )

    # 17e. AstralLocketItem & StarBeaconItem: use() returns TypedActionResult<ItemStack> in 1.21.1
    if rel_path.endswith("AstralLocketItem.java"):
        code = code.replace("import net.minecraft.util.ActionResult;", "import net.minecraft.util.TypedActionResult;\nimport net.minecraft.item.ItemStack;")
        code = code.replace("public ActionResult use(World world, PlayerEntity player, Hand hand) {", "public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {\n        ItemStack heldStack = player.getStackInHand(hand);")
        code = code.replace("return ActionResult.SUCCESS;", "return TypedActionResult.success(heldStack, world.isClient());")
        code = code.replace("return ActionResult.FAIL;", "return TypedActionResult.fail(heldStack);")
    if rel_path.endswith("StarBeaconItem.java"):
        code = code.replace("import net.minecraft.util.ActionResult;", "import net.minecraft.util.TypedActionResult;")
        code = code.replace("public ActionResult use(World world, PlayerEntity player, Hand hand) {", "public TypedActionResult<ItemStack> use(World world, PlayerEntity player, Hand hand) {")
        code = code.replace("return ActionResult.SUCCESS;", "return TypedActionResult.success(stack, world.isClient());")

    # 17f. StarBoltEntity & StarBeaconEntity: ThrownItemEntity 3-arg constructor in 1.21.1
    if rel_path.endswith("StarBoltEntity.java"):
        code = code.replace(
            "super(ElaraEntities.STAR_BOLT, owner, world, ModItems.STAR_BEACON.getDefaultStack());",
            "super(ElaraEntities.STAR_BOLT, owner, world);\n        setItem(ModItems.STAR_BEACON.getDefaultStack());",
        )
    if rel_path.endswith("StarBeaconEntity.java"):
        code = code.replace(
            "super(ElaraEntities.STAR_BEACON, owner, world, ModItems.STAR_BEACON.getDefaultStack());",
            "super(ElaraEntities.STAR_BEACON, owner, world);\n        setItem(ModItems.STAR_BEACON.getDefaultStack());",
        )

    # 17g. AccessoryBridge: 1.21.1 NbtCompound 1-arg getString/getDouble
    if rel_path.endswith("AccessoryBridge.java"):
        code = code.replace(
            'String attrIdStr = entry.getString("type", entry.getString("AttributeName", entry.getString("attribute", "")));',
            'String attrIdStr = entry.contains("type") ? entry.getString("type") : (entry.contains("AttributeName") ? entry.getString("AttributeName") : entry.getString("attribute"));',
        )
        code = code.replace(
            'double amt = entry.getDouble("amount", entry.getDouble("Amount", entry.getDouble("value", 0.0)));',
            'double amt = entry.contains("amount") ? entry.getDouble("amount") : (entry.contains("Amount") ? entry.getDouble("Amount") : entry.getDouble("value"));',
        )
        code = code.replace(
            'String opStr = entry.getString("operation", "add_value").toLowerCase(Locale.ROOT);',
            'String opStr = (entry.contains("operation") ? entry.getString("operation") : "add_value").toLowerCase(Locale.ROOT);',
        )

    # 17h. AstralAbilities: BlockDisplayEntity private/protected setters -> remapping-safe vanilla NBT sync!
    if rel_path.endswith("AstralAbilities.java"):
        code = code.replace(
            """        DisplayEntity.BlockDisplayEntity blockDisp = new DisplayEntity.BlockDisplayEntity(EntityType.BLOCK_DISPLAY, sw);
        blockDisp.setBlockState(ModBlocks.ASTRAL_METEOR_BLOCK.getDefaultState());
        blockDisp.setBrightness(Brightness.FULL);
        blockDisp.setTeleportDuration(2);
        blockDisp.setInterpolationDuration(2);
        blockDisp.setViewRange(2.5f);
        blockDisp.setPosition(skyOrigin.x, skyOrigin.y, skyOrigin.z);
        blockDisp.setTransformation(centeredCubeTransform(0.22f, 0f, 0f, 0f));
        sw.spawnEntity(blockDisp);""",
            """        DisplayEntity.BlockDisplayEntity blockDisp = new DisplayEntity.BlockDisplayEntity(EntityType.BLOCK_DISPLAY, sw);
        blockDisp.setPosition(skyOrigin.x, skyOrigin.y, skyOrigin.z);
        applyBlockDisplayState(blockDisp, ModBlocks.ASTRAL_METEOR_BLOCK.getDefaultState(), centeredCubeTransform(0.22f, 0f, 0f, 0f), true);
        sw.spawnEntity(blockDisp);""",
        )
        code = code.replace(
            "blockDisp.setTransformation(centeredCubeTransform(s, age * 0.45f * spinDir, age * 0.6f, age * 0.3f));",
            "applyBlockDisplayState(blockDisp, null, centeredCubeTransform(s, age * 0.45f * spinDir, age * 0.6f, age * 0.3f), false);",
        )
        code = code.replace(
            "blockDisp.setTransformation(centeredCubeTransform(s, rot, rot * 1.35f, rot * 0.7f));",
            "applyBlockDisplayState(blockDisp, null, centeredCubeTransform(s, rot, rot * 1.35f, rot * 0.7f), false);",
        )
        code = code.replace(
            "    private static AffineTransformation centeredCubeTransform(",
            """    private static void applyBlockDisplayState(DisplayEntity.BlockDisplayEntity disp, net.minecraft.block.BlockState state, AffineTransformation tf, boolean init) {
        net.minecraft.nbt.NbtCompound nbt = new net.minecraft.nbt.NbtCompound();
        disp.writeNbt(nbt);
        if (state != null) nbt.put("block_state", net.minecraft.nbt.NbtHelper.fromBlockState(state));
        if (init) {
            net.minecraft.nbt.NbtCompound br = new net.minecraft.nbt.NbtCompound();
            br.putInt("block", 15); br.putInt("sky", 15);
            nbt.put("brightness", br);
            nbt.putInt("teleport_duration", 2);
            nbt.putInt("interpolation_duration", 2);
            nbt.putFloat("view_range", 2.5f);
        }
        if (tf != null) {
            AffineTransformation.ANY_CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, tf).result().ifPresent(el -> nbt.put("transformation", el));
        }
        disp.readNbt(nbt);
    }

    private static AffineTransformation centeredCubeTransform(""",
        )

    # 17i. ActionExecutor & ElaraEntity DataComponentTypes.CONSUMABLE (1.21.2+) -> 1.21.1 FoodComponent / finishUsing
    if rel_path.endswith("ActionExecutor.java"):
        code = code.replace(" || st.contains(DataComponentTypes.CONSUMABLE)", "")
    if rel_path.endswith("ElaraEntity.java"):
        # canBreatheInWater is final in 1.21.1 LivingEntity -> override getNextAirUnderwater instead
        code = code.replace(
            """    @Override
    public boolean canBreatheInWater() {
        return true;
    }""",
            """    @Override
    protected int getNextAirUnderwater(int air) {
        return air;
    }""",
        )
        # damage(ServerWorld, DamageSource, float) -> damage(DamageSource, float)
        code = code.replace(
            """    @Override
    public boolean damage(ServerWorld world, DamageSource source, float amount) {""",
            """    @Override
    public boolean damage(DamageSource source, float amount) {
        if (!(this.getWorld() instanceof ServerWorld world)) return super.damage(source, amount);""",
        )
        code = code.replace(
            """        var consumable = stack.get(DataComponentTypes.CONSUMABLE);
        if (food == null && consumable == null && !stack.isOf(Items.MILK_BUCKET)) return false;""",
            """        boolean drinkable = stack.isOf(Items.POTION) || stack.isOf(Items.MILK_BUCKET) || stack.isOf(Items.HONEY_BOTTLE);
        if (food == null && !drinkable) return false;""",
        )
        code = code.replace(
            """        if (consumable != null) {
            ItemStack remainder = consumable.finishConsumption(sw, this, single);
            if (remainder != null && !remainder.isEmpty()) {
                ItemStack leftover = inventory.addStack(remainder);
                if (!leftover.isEmpty()) dropStack(leftover);
            }
        } else if (single.isOf(Items.MILK_BUCKET)) {""",
            """        if (single.isOf(Items.MILK_BUCKET)) {""",
        )
        code = code.replace(
            """            inventory.addStack(new ItemStack(Items.BUCKET));
        } else {
            ElaraCombatEngine.playSfx(sw, getX(), getY(), getZ(), SoundEvents.ENTITY_GENERIC_EAT, SoundCategory.NEUTRAL, 0.8f, 1.0f);""",
            """            inventory.addStack(new ItemStack(Items.BUCKET));
        } else {
            ItemStack remainder = single.finishUsing(sw, this);
            if (remainder != null && !remainder.isEmpty() && remainder != single) {
                ItemStack leftover = inventory.addStack(remainder);
                if (!leftover.isEmpty()) dropStack(leftover);
            }
            ElaraCombatEngine.playSfx(sw, getX(), getY(), getZ(), SoundEvents.ENTITY_GENERIC_EAT, SoundCategory.NEUTRAL, 0.8f, 1.0f);""",
        )

    # 17j. SmeltUtil & SurvivalTechPlanner
    if rel_path.endswith("SmeltUtil.java"):
        code = code.replace("import net.minecraft.recipe.ServerRecipeManager;", "import net.minecraft.recipe.RecipeManager;")
        code = code.replace("ServerRecipeManager", "RecipeManager")
        code = code.replace(
            "RegistryEntry<Item> first = list.get(0).ingredient().getMatchingItems().findFirst().orElse(null);\n                if (first != null && first.value() != Items.AIR) return first.value();",
            "var ings = list.get(0).getIngredients();\n                if (!ings.isEmpty()) { ItemStack[] ms = ings.get(0).getMatchingStacks(); if (ms.length > 0 && !ms[0].isEmpty()) return ms[0].getItem(); }",
        )
        code = code.replace(
            "RegistryEntry<Item> first = acr.ingredient().getMatchingItems().findFirst().orElse(null);\n        if (first == null) return typeBias + 10;\n        String p = Registries.ITEM.getId(first.value()).getPath();",
            "var ings = acr.getIngredients();\n        if (ings.isEmpty() || ings.get(0).getMatchingStacks().length == 0) return typeBias + 10;\n        String p = Registries.ITEM.getId(ings.get(0).getMatchingStacks()[0].getItem()).getPath();",
        )
        code = code.replace("r.ingredient().test(", "(!r.getIngredients().isEmpty() && r.getIngredients().get(0).test(")
        code = re.sub(r"\(!r\.getIngredients\(\)\.isEmpty\(\) && r\.getIngredients\(\)\.get\(0\)\.test\(([^)]+)\)", r"(!r.getIngredients().isEmpty() && r.getIngredients().get(0).test(\1))", code)
        code = code.replace("acr.ingredient().test(", "(!acr.getIngredients().isEmpty() && acr.getIngredients().get(0).test(")
        code = re.sub(r"\(!acr\.getIngredients\(\)\.isEmpty\(\) && acr\.getIngredients\(\)\.get\(0\)\.test\(([^)]+)\)", r"(!acr.getIngredients().isEmpty() && acr.getIngredients().get(0).test(\1))", code)

    if rel_path.endswith("SurvivalTechPlanner.java"):
        code = code.replace(
            "RegistryEntry<Item> first = r != null ? r.ingredient().getMatchingItems().findFirst().orElse(null) : null;\n                rawItem = first != null ? first.value() : null;",
            "ItemStack[] ms = (r != null && !r.getIngredients().isEmpty()) ? r.getIngredients().get(0).getMatchingStacks() : new ItemStack[0];\n                rawItem = (ms.length > 0 && !ms[0].isEmpty()) ? ms[0].getItem() : null;",
        )

    # 18. ArcaneGrimoireEntity: ReadView/WriteView/PositionInterpolator/lastX -> 1.21.1 equivalents
    if rel_path.endswith("ArcaneGrimoireEntity.java"):
        code = code.replace("import net.minecraft.storage.ReadView;\n", "")
        code = code.replace("import net.minecraft.storage.WriteView;\n", "")
        code = code.replace("import net.minecraft.entity.PositionInterpolator;\n", "")
        code = code.replace("    private final PositionInterpolator interpolator = new PositionInterpolator(this, 3);\n", "")
        code = code.replace("    @Override public PositionInterpolator getInterpolator() { return this.interpolator; }\n", "")
        code = code.replace("        this.interpolator.tick();\n", "")
        code = code.replace("@Override public boolean damage(ServerWorld world, DamageSource source, float amount) { return false; }", "@Override public boolean damage(DamageSource source, float amount) { return false; }")
        code = code.replace("this.lastX", "this.prevX")
        code = code.replace("this.lastZ", "this.prevZ")
        code = code.replace(
            "@Override protected void readCustomData(ReadView view) {}",
            "@Override protected void readCustomDataFromNbt(net.minecraft.nbt.NbtCompound nbt) {}",
        )
        code = code.replace(
            "@Override protected void writeCustomData(WriteView view) {}",
            "@Override protected void writeCustomDataToNbt(net.minecraft.nbt.NbtCompound nbt) {}",
        )

    # 18b. ArcaneGrimoireRenderState: drop EntityRenderState base class in 1.21.1
    if rel_path.endswith("ArcaneGrimoireRenderState.java"):
        code = code.replace("import net.minecraft.client.render.entity.state.EntityRenderState;\n", "")
        code = code.replace("public class ArcaneGrimoireRenderState extends EntityRenderState", "public class ArcaneGrimoireRenderState")

    # 19. ElaraEntity: writeData(WriteView)/readData(ReadView) -> writeCustomDataToNbt/readCustomDataFromNbt in 1.21.1
    if rel_path.endswith("ElaraEntity.java"):
        code = code.replace("this.lastBodyYaw", "this.prevBodyYaw")
        code = code.replace("ElaraEntity.this.lastBodyYaw", "ElaraEntity.this.prevBodyYaw")
        code = code.replace("import net.minecraft.storage.ReadView;\n", "import net.minecraft.nbt.NbtCompound;\n")
        code = code.replace("import net.minecraft.storage.WriteView;\n", "")
        code = re.sub(
            r"@Override\s+public void writeData\(WriteView view\)\s*\{.*?@Override\s+public void readData\(ReadView view\)\s*\{.*?\n    \}",
            """@Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        if (ownerUuid != null) nbt.putString("Owner", ownerUuid.toString());
        nbt.putBoolean("Following", following);
        nbt.putBoolean("Combat", combatEnabled);
        nbt.putBoolean("Gather", gatherEnabled);
        nbt.putInt("Affection", affection);
        nbt.putInt("Energy", energy);
        nbt.putInt("SkillEnergy", skillEnergy);
        nbt.putInt("StarSigils", getStarSigils());
        if (!getCustomDisplayName().isBlank()) nbt.putString("CustomDisplayName", getCustomDisplayName());
        if (!getSyncedSkinF1().isBlank()) nbt.putString("SyncedSkinF1", getSyncedSkinF1());
        if (!getSyncedSkinF2().isBlank()) nbt.putString("SyncedSkinF2", getSyncedSkinF2());
        if (homePos != null) {
            nbt.putBoolean("HasHome", true);
            nbt.putInt("HomeX", homePos.getX()); nbt.putInt("HomeY", homePos.getY()); nbt.putInt("HomeZ", homePos.getZ());
        }
        if (garrisonPos != null) {
            nbt.putBoolean("HasGarrison", true);
            nbt.putInt("GarrisonX", garrisonPos.getX()); nbt.putInt("GarrisonY", garrisonPos.getY()); nbt.putInt("GarrisonZ", garrisonPos.getZ());
        }
        nbt.putString("Inv", serializeInventory());
        net.minecraft.util.collection.DefaultedList<ItemStack> accList =
            net.minecraft.util.collection.DefaultedList.ofSize(ACCESSORY_SIZE, ItemStack.EMPTY);
        for (int i = 0; i < ACCESSORY_SIZE; i++) accList.set(i, accessoryInventory.getStack(i));
        NbtCompound accNbt = new NbtCompound();
        net.minecraft.inventory.Inventories.writeNbt(accNbt, accList, getRegistryManager());
        nbt.put("Accessories", accNbt);
        nbt.putString("Needs", serializeNeeds());
        nbt.putBoolean("BlacklistInit", blacklistInitialized);
        nbt.putString("GatherBlacklist", serializeBlacklist());
        nbt.putString("Tasks", serializeTasks());
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        if (nbt.contains("Owner")) { try { ownerUuid = UUID.fromString(nbt.getString("Owner")); } catch (IllegalArgumentException ignored) {} }
        if (nbt.contains("Following")) following = nbt.getBoolean("Following");
        if (nbt.contains("Combat")) combatEnabled = nbt.getBoolean("Combat");
        if (nbt.contains("Gather")) gatherEnabled = nbt.getBoolean("Gather");
        if (nbt.contains("Affection")) affection = nbt.getInt("Affection");
        setEnergy(nbt.contains("Energy") ? nbt.getInt("Energy") : 0);
        setSkillEnergy(nbt.contains("SkillEnergy") ? nbt.getInt("SkillEnergy") : 0);
        setStarSigils(nbt.contains("StarSigils") ? nbt.getInt("StarSigils") : 0);
        if (nbt.contains("CustomDisplayName")) setCustomDisplayName(nbt.getString("CustomDisplayName"));
        if (nbt.contains("SyncedSkinF1")) setSyncedSkinF1(nbt.getString("SyncedSkinF1"));
        if (nbt.contains("SyncedSkinF2")) setSyncedSkinF2(nbt.getString("SyncedSkinF2"));
        if (nbt.getBoolean("HasHome")) homePos = new BlockPos(nbt.getInt("HomeX"), nbt.getInt("HomeY"), nbt.getInt("HomeZ"));
        if (nbt.getBoolean("HasGarrison")) garrisonPos = new BlockPos(nbt.getInt("GarrisonX"), nbt.getInt("GarrisonY"), nbt.getInt("GarrisonZ"));
        if (nbt.contains("Inv")) deserializeInventory(nbt.getString("Inv"));
        if (nbt.contains("Accessories")) {
            net.minecraft.util.collection.DefaultedList<ItemStack> accList =
                net.minecraft.util.collection.DefaultedList.ofSize(ACCESSORY_SIZE, ItemStack.EMPTY);
            net.minecraft.inventory.Inventories.readNbt(nbt.getCompound("Accessories"), accList, getRegistryManager());
            accessoryInventory.clear();
            for (int i = 0; i < ACCESSORY_SIZE; i++) accessoryInventory.setStack(i, accList.get(i));
        }
        if (nbt.contains("Needs")) deserializeNeeds(nbt.getString("Needs"));
        if (nbt.contains("GatherBlacklist")) deserializeBlacklist(nbt.getString("GatherBlacklist"));
        if (!nbt.getBoolean("BlacklistInit")) {
            seedDefaultGatherBlacklist();
        } else {
            blacklistInitialized = true;
        }
        if (nbt.contains("Tasks")) deserializeTasks(nbt.getString("Tasks"));
    }""",
            code,
            flags=re.DOTALL,
        )

    # 20. ElaraEntityModel: adapt 1.21.11 BipedEntityModel<ElaraRenderState> -> 1.21.1/1.20.1 PlayerEntityModel<ElaraEntity>
    # CRITICAL: In 1.21.11, LivingEntityRenderer calls model.resetTransforms() every frame AND hat/jacket/sleeves/pants
    # are child ModelParts. In 1.21.1 & 1.20.1, LivingEntityRenderer does NOT reset transforms (causing += roll/pitch to
    # spin infinitely every frame!) and second-layer clothes/hat are root siblings that must be explicitly copied!
    if rel_path.endswith("ElaraEntityModel.java"):
        code = code.replace(".originX", ".pivotX").replace(".originY", ".pivotY").replace(".originZ", ".pivotZ")
        code = code.replace(
            "public class ElaraEntityModel extends BipedEntityModel<ElaraRenderState>",
            "public class ElaraEntityModel extends PlayerEntityModel<ElaraEntity>",
        )
        code = code.replace(
            """    public ElaraEntityModel(ModelPart root) {
        super(root);
    }""",
            """    public ElaraEntityModel(ModelPart root) {
        super(root, true);
    }

    private void resetAllPartTransforms() {
        this.head.resetTransform();
        this.hat.resetTransform();
        this.body.resetTransform();
        this.rightArm.resetTransform();
        this.leftArm.resetTransform();
        this.rightLeg.resetTransform();
        this.leftLeg.resetTransform();
        this.jacket.resetTransform();
        this.leftSleeve.resetTransform();
        this.rightSleeve.resetTransform();
        this.leftPants.resetTransform();
        this.rightPants.resetTransform();
    }

    private void syncOverlayParts() {
        this.hat.copyTransform(this.head);
        this.jacket.copyTransform(this.body);
        this.leftSleeve.copyTransform(this.leftArm);
        this.rightSleeve.copyTransform(this.rightArm);
        this.leftPants.copyTransform(this.leftLeg);
        this.rightPants.copyTransform(this.rightLeg);
    }""",
        )
        code = code.replace(
            """    @Override
    public void setAngles(ElaraRenderState state) {
        super.setAngles(state);""",
            """    @Override
    public void setAngles(ElaraEntity entity, float limbAngle, float limbDistance, float animationProgress, float headYaw, float headPitch) {
        resetAllPartTransforms();
        super.setAngles(entity, limbAngle, limbDistance, animationProgress, headYaw, headPitch);
        ElaraRenderState state = new ElaraRenderState();
        state.entityId = entity.getId();
        state.animStartAge = entity.getAnimStartAge();
        state.bodyYawDeg = entity.bodyYaw;
        Boolean forced = xyz.apollodorus.elara.client.ElaraClient.FORCE_PREVIEW_FORM2;
        state.formTwo = forced != null ? forced : entity.isFormTwo();
        state.animId = entity.getAnimId();
        state.animDuration = entity.getAnimDuration();
        state.animElapsedTicks = Math.max(0.0f, animationProgress - entity.getAnimStartAge());
        state.starSigils = entity.getStarSigils();
        state.renderAge = animationProgress;
        state.sleeping = entity.getPose() == net.minecraft.entity.EntityPose.SLEEPING;
        state.cuddleSleeping = entity.isCuddleSleeping();
        state.cuddleSide = entity.getCuddleSide();
        state.lapSitting = entity.isLapSitting();
        state.idlePosture = entity.getIdlePosture();
        state.swimmingDive = entity.isSwimmingDive();
        state.swimPitch = entity.clientSwimPitch;
        state.swimSpeed = entity.clientSwimSpeed;
        state.isInSneakingPose = entity.isInSneakingPose();
        state.limbSwingAmplitude = limbDistance;""",
        )
        code = code.replace(
            "        if (state.sleeping) return;",
            "        if (state.sleeping) { syncOverlayParts(); return; }",
        )
        code = code.replace(
            """            syncJointsToBody(state, false);
            return;""",
            """            syncJointsToBody(state, false);
            syncOverlayParts();
            return;""",
        )
        code = code.replace(
            "    private void onGhostPoseSynced() {}",
            "    private void onGhostPoseSynced() { syncOverlayParts(); }",
        )
        code = code.replace(
            """        if (!state.isInSneakingPose) {
            syncJointsToBody(state, fullSpinActive);
        }
    }""",
            """        if (!state.isInSneakingPose) {
            syncJointsToBody(state, fullSpinActive);
        }
        syncOverlayParts();
    }""",
        )

    return code


def transform_common_1_20_1(rel_path: str, code: str) -> str:
    """Mechanically transforms 1.21.11 Yarn Java code into 1.20.1 Yarn Java code."""
    code = transform_common_1_21_1(rel_path, code)

    # 1. Identifier.of / ofVanilla -> new Identifier
    code = re.sub(r"Identifier\.of\(", "new Identifier(", code)
    code = re.sub(r"Identifier\.ofVanilla\(([^)]+)\)", r'new Identifier("minecraft", \1)', code)

    # 2. DataComponentTypes imports & FOOD/MaceItem removals + Java 17 Math.clamp -> MathHelper.clamp
    code = re.sub(r"^import net\.minecraft\.component\..*;\n", "", code, flags=re.MULTILINE)
    code = code.replace("Math.clamp(", "net.minecraft.util.math.MathHelper.clamp(")
    code = code.replace("Blocks.SHORT_GRASS", "Blocks.GRASS")
    code = code.replace("SoundEvents.ENTITY_GENERIC_EXPLODE.value()", "SoundEvents.ENTITY_GENERIC_EXPLODE")
    code = code.replace("EquipmentSlot.Type.HUMANOID_ARMOR", "EquipmentSlot.Type.ARMOR")
    code = code.replace(" || \\1.getItem() instanceof net.minecraft.item.MaceItem", "")
    code = re.sub(r"\s*\|\|\s*\w+\.getItem\(\)\s+instanceof\s+net\.minecraft\.item\.MaceItem", "", code)
    code = re.sub(r"(\w+)\.contains\((?:net\.minecraft\.component\.)?DataComponentTypes\.FOOD\)", r"\1.isFood()", code)
    code = re.sub(r"(\w+)\.get\((?:net\.minecraft\.component\.)?DataComponentTypes\.FOOD\)", r"\1.getItem().getFoodComponent()", code)
    code = code.replace("stack.get(DataComponentTypes.MAX_DAMAGE) != null && stack.getMaxDamage() > 0", "stack.isDamageable()")
    code = code.replace("FoodComponent ", "net.minecraft.item.FoodComponent ")
    code = code.replace(".nutrition()", ".getHunger()")
    code = code.replace(".saturation()", ".getSaturationModifier()")

    # 3. Attributes, Operations, StatusEffects (unwrapped in 1.20.1!)
    code = code.replace("EntityAttributeModifier.Operation.ADD_VALUE", "EntityAttributeModifier.Operation.ADDITION")
    code = code.replace("EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE", "EntityAttributeModifier.Operation.MULTIPLY_BASE")
    code = code.replace("EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL", "EntityAttributeModifier.Operation.MULTIPLY_TOTAL")
    code = code.replace("RegistryEntry<StatusEffect>", "StatusEffect")
    code = code.replace("RegistryEntry<EntityAttribute>", "EntityAttribute")
    code = code.replace(".getEffectType().value().", ".getEffectType().")
    code = code.replace("ItemStack.areItemsAndComponentsEqual(", "ItemStack.canCombine(")
    code = re.sub(r"setOnFireFor\((\d+)\.0f\)", r"setOnFireFor(\1)", code)

    # 4. Inventories 2-arg in 1.20.1
    code = code.replace("net.minecraft.inventory.Inventories.writeNbt(accNbt, accList, getRegistryManager());", "net.minecraft.inventory.Inventories.writeNbt(accNbt, accList);")
    code = code.replace("net.minecraft.inventory.Inventories.readNbt(nbt.getCompound(\"Accessories\"), accList, getRegistryManager());", "net.minecraft.inventory.Inventories.readNbt(nbt.getCompound(\"Accessories\"), accList);")

    # 5. ElaraCombatEngine 1.20.1 EnchantmentHelper & ATTRIBUTE_MODIFIERS
    if rel_path.endswith("ElaraCombatEngine.java"):
        code = code.replace(
            """        if (!best.isEmpty() && best != held) {
            var mods = best.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
            if (mods != null) {
                for (var entry : mods.modifiers()) {
                    if (entry.attribute().equals(EntityAttributes.GENERIC_ATTACK_DAMAGE)) {
                        attrAtk += entry.modifier().value();
                    }
                }
            }
        }""",
            """        if (!best.isEmpty() && best != held) {
            for (var mod : best.getAttributeModifiers(EquipmentSlot.MAINHAND).get(EntityAttributes.GENERIC_ATTACK_DAMAGE)) {
                attrAtk += mod.getValue();
            }
        }""",
        )
        code = code.replace(
            """        float enchantedDmg = !weapon.isEmpty()
            ? EnchantmentHelper.getDamage(sw, weapon, target, src, rawDmg)
            : rawDmg;""",
            """        float enchantedDmg = !weapon.isEmpty()
            ? rawDmg + EnchantmentHelper.getAttackDamage(weapon, target.getGroup())
            : rawDmg;""",
        )
        code = code.replace("EnchantmentHelper.onTargetDamaged(sw, target, src);", "EnchantmentHelper.onTargetDamaged(elara, target);")

    # 6. CompanionImmersionManager: 1.20.1 step height uses setStepHeight() instead of GENERIC_STEP_HEIGHT attribute
    if rel_path.endswith("CompanionImmersionManager.java"):
        code = re.sub(
            r"private static final Identifier HAND_STEP_MOD_ID = .*?;\n",
            "",
            code,
        )
        code = re.sub(
            r"public static void applyHandHoldStepBoost\(ServerPlayerEntity owner\)\s*\{.*?\n    \}",
            "public static void applyHandHoldStepBoost(ServerPlayerEntity owner) { if (owner != null && owner.getStepHeight() < 1.25f) owner.setStepHeight(1.25f); }",
            code,
            flags=re.DOTALL,
        )
        code = re.sub(
            r"public static void removeHandHoldStepBoost\(ServerPlayerEntity owner\)\s*\{.*?\n    \}",
            "public static void removeHandHoldStepBoost(ServerPlayerEntity owner) { if (owner != null && owner.getStepHeight() > 0.6f) owner.setStepHeight(0.6f); }",
            code,
            flags=re.DOTALL,
        )

    # 7. InGameHudMixin: render(DrawContext, float, CallbackInfo) in 1.20.1
    if rel_path.endswith("InGameHudMixin.java"):
        code = code.replace("import net.minecraft.client.render.RenderTickCounter;\n", "")
        code = code.replace("RenderTickCounter tickCounter,", "float tickDelta,")

    # 8. SkinSelectorScreen: InventoryScreen.drawEntity 7-arg signature in 1.20.1
    if rel_path.endswith("SkinSelectorScreen.java"):
        code = code.replace(
            "InventoryScreen.drawEntity(ctx, boxX1 + 4, boxY1 + 6, boxX2 - 4, boxY2 - 6, 48, 0.0625f, mouseX, mouseY, entity);",
            "InventoryScreen.drawEntity(ctx, (boxX1 + boxX2) / 2, boxY2 - 14, 48, (float)((boxX1 + boxX2) / 2 - mouseX), (float)(boxY1 + 44 - mouseY), entity);",
        )

    # 9. ItemAppraiser: 1.20.1 getWeaponDamage / getArmorRating using ItemStack.getAttributeModifiers & EnchantmentHelper.get
    if rel_path.endswith("ItemAppraiser.java"):
        code = code.replace(
            """        var mods = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (mods != null) {
            for (var entry : mods.modifiers()) {
                if (entry.attribute().equals(net.minecraft.entity.attribute.EntityAttributes.GENERIC_ARMOR)) {
                    armorAttr += entry.modifier().value();
                } else if (entry.attribute().equals(net.minecraft.entity.attribute.EntityAttributes.GENERIC_ARMOR_TOUGHNESS)) {
                    toughAttr += entry.modifier().value();
                }
            }
        }""",
            """        EquipmentSlot armorSlot = stack.getItem() instanceof net.minecraft.item.ArmorItem __ai ? __ai.getSlotType() : EquipmentSlot.CHEST;
        var mods = stack.getAttributeModifiers(armorSlot);
        for (var m : mods.get(net.minecraft.entity.attribute.EntityAttributes.GENERIC_ARMOR)) armorAttr += m.getValue();
        for (var m : mods.get(net.minecraft.entity.attribute.EntityAttributes.GENERIC_ARMOR_TOUGHNESS)) toughAttr += m.getValue();""",
        )
        code = code.replace(
            """        var mods = stack.get(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (mods != null) {
            for (var entry : mods.modifiers()) {
                if (entry.attribute().equals(net.minecraft.entity.attribute.EntityAttributes.GENERIC_ATTACK_DAMAGE)) {
                    bonus += entry.modifier().value();
                }
            }
        }""",
            """        var mods = stack.getAttributeModifiers(EquipmentSlot.MAINHAND);
        for (var m : mods.get(net.minecraft.entity.attribute.EntityAttributes.GENERIC_ATTACK_DAMAGE)) bonus += m.getValue();""",
        )
        code = code.replace(
            """        var ench = stack.getEnchantments();
        if (ench != null && !ench.isEmpty()) {
            int totalLevels = 0;
            for (var e : ench.getEnchantmentEntries()) totalLevels += e.getIntValue();""",
            """        var ench = net.minecraft.enchantment.EnchantmentHelper.get(stack);
        if (ench != null && !ench.isEmpty()) {
            int totalLevels = 0;
            for (int lvl : ench.values()) totalLevels += lvl;""",
        )

    # 10. ElaraEntity: 1.20.1 attributes, initDataTracker(), and riding height offset
    if rel_path.endswith("ElaraEntity.java"):
        code = code.replace(
            """            .add(EntityAttributes.GENERIC_LUCK, 0.0)
            .add(EntityAttributes.GENERIC_SAFE_FALL_DISTANCE, 4.0)
            .add(EntityAttributes.GENERIC_JUMP_STRENGTH, 0.42)
            .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1.05);""",
            """            .add(EntityAttributes.GENERIC_LUCK, 0.0);""",
        )
        code = code.replace("        setPersistent();", "        setPersistent();\n        setStepHeight(1.05f);")
        code = code.replace(
            "    protected void initDataTracker(DataTracker.Builder builder) {\n        super.initDataTracker(builder);",
            "    protected void initDataTracker() {\n        super.initDataTracker();",
        )
        code = re.sub(r"\bbuilder\.add\(", "this.dataTracker.startTracking(", code)
        code = code.replace(
            """    @Override
    public Vec3d getVehicleAttachmentPos(Entity vehicle) {
        if (vehicle instanceof BoatEntity) return new Vec3d(0.0, 0.5, 0.0);
        return super.getVehicleAttachmentPos(vehicle);
    }""",
            """    @Override
    public double getHeightOffset() {
        if (getVehicle() instanceof BoatEntity) return -0.35;
        return super.getHeightOffset();
    }""",
        )

    # 11. ArcaneGrimoireEntity: 1.20.1 initDataTracker()
    if rel_path.endswith("ArcaneGrimoireEntity.java"):
        code = code.replace(
            "    protected void initDataTracker(DataTracker.Builder builder) {",
            "    protected void initDataTracker() {",
        )
        code = re.sub(r"\bbuilder\.add\(", "this.dataTracker.startTracking(", code)

    # 12. ContainerInteractUtil: 1.20.1 RecipeManager.getFirstMatch(SMELTING, SimpleInventory, world)
    if rel_path.endswith("ContainerInteractUtil.java"):
        code = code.replace("import net.minecraft.recipe.RecipeEntry;\n", "")
        code = code.replace("import net.minecraft.recipe.input.SingleStackRecipeInput;\n", "")
        code = code.replace(
            """                SingleStackRecipeInput recipeInput = new SingleStackRecipeInput(s);
                Optional<RecipeEntry<SmeltingRecipe>> match = world.getRecipeManager()
                        .getFirstMatch(RecipeType.SMELTING, recipeInput, world);""",
            """                net.minecraft.inventory.SimpleInventory recipeInput = new net.minecraft.inventory.SimpleInventory(s);
                Optional<SmeltingRecipe> match = world.getRecipeManager()
                        .getFirstMatch(RecipeType.SMELTING, recipeInput, world);""",
        )

    # 13. AstralSanctuary: 1.20.1 UUID-based EntityAttributeModifier
    if rel_path.endswith("AstralSanctuary.java"):
        code = code.replace(
            'private static final Identifier ATK_ID = new Identifier(ElaraMod.MOD_ID, "sanctuary_atk");',
            'private static final java.util.UUID ATK_UUID = java.util.UUID.fromString("e1a4a500-0001-4000-8000-000000000001");',
        )
        code = code.replace(
            """                if (atk != null && !atk.hasModifier(ATK_ID)) {
                    atk.addTemporaryModifier(new EntityAttributeModifier(ATK_ID, b.domainDamageBonus,
                        EntityAttributeModifier.Operation.MULTIPLY_TOTAL));
                }
            } else if (atk != null) {
                atk.removeModifier(ATK_ID);
            }""",
            """                if (atk != null && atk.getModifier(ATK_UUID) == null) {
                    atk.addTemporaryModifier(new EntityAttributeModifier(ATK_UUID, "elara_sanctuary_atk", b.domainDamageBonus,
                        EntityAttributeModifier.Operation.MULTIPLY_TOTAL));
                }
            } else if (atk != null) {
                atk.removeModifier(ATK_UUID);
            }""",
        )
        code = code.replace(
            """        if (atk != null && !atk.hasModifier(ATK_ID)) {
            atk.addTemporaryModifier(new EntityAttributeModifier(ATK_ID, bonus,
                EntityAttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    private static void removeDamageBonus(LivingEntity e) {
        EntityAttributeInstance atk = e.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
        if (atk != null) atk.removeModifier(ATK_ID);
    }""",
            """        if (atk != null && atk.getModifier(ATK_UUID) == null) {
            atk.addTemporaryModifier(new EntityAttributeModifier(ATK_UUID, "elara_sanctuary_atk", bonus,
                EntityAttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    private static void removeDamageBonus(LivingEntity e) {
        EntityAttributeInstance atk = e.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
        if (atk != null) atk.removeModifier(ATK_UUID);
    }""",
        )

    # 14. WorkUtil: 1.20.1 ShapeContext-free block raycast & ItemStack.damage callback
    if rel_path.endswith("WorkUtil.java"):
        code = code.replace(
            """                RaycastContext ctx = new RaycastContext(
                    eyes,
                    facePoint,
                    RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE,
                    net.minecraft.block.ShapeContext.absent()
                );
                HitResult hit = world.raycast(ctx);""",
            """                HitResult hit = raycastAbsent(world, eyes, facePoint);""",
        )
        code = code.replace(
            """            RaycastContext ctx = new RaycastContext(
                from, to,
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                net.minecraft.block.ShapeContext.absent()
            );
            HitResult hit = world.raycast(ctx);""",
            """            HitResult hit = raycastAbsent(world, from, to);""",
        )
        code = code.replace(
            "    private static boolean hasClearRay(World world, Vec3d from, Vec3d to) {",
            """    private static HitResult raycastAbsent(World world, Vec3d from, Vec3d to) {
        return net.minecraft.world.BlockView.raycast(from, to, null, (c, pos) -> {
            BlockState bs = world.getBlockState(pos);
            net.minecraft.util.shape.VoxelShape shape = bs.getCollisionShape(world, pos, net.minecraft.block.ShapeContext.absent());
            return shape.isEmpty() ? null : shape.raycast(from, to, pos);
        }, c -> {
            Vec3d d = from.subtract(to);
            return BlockHitResult.createMissed(to, Direction.getFacing(d.x, d.y, d.z), BlockPos.ofFloored(to));
        });
    }

    private static boolean hasClearRay(World world, Vec3d from, Vec3d to) {""",
        )
        code = code.replace(
            "tool.damage(1, elara, EquipmentSlot.MAINHAND);",
            "tool.damage(1, elara, e -> e.sendEquipmentBreakStatus(EquipmentSlot.MAINHAND));",
        )

    # 15. FakePlayerBridge: 1.20.1 ItemStack.getMaxUseTime() takes 0 args
    if rel_path.endswith("FakePlayerBridge.java"):
        code = code.replace("held.getMaxUseTime(fp)", "held.getMaxUseTime()")

    # 16. OreFilterScreen: 1.20.1 Screen.mouseScrolled takes 3 args
    if rel_path.endswith("OreFilterScreen.java"):
        code = code.replace(
            "public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount)",
            "public boolean mouseScrolled(double mouseX, double mouseY, double verticalAmount)",
        )
        code = code.replace(
            "return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);",
            "return super.mouseScrolled(mouseX, mouseY, verticalAmount);",
        )

    return code


def sync_target(mc_version: str, mod_version: str) -> None:
    vdir = ROOT / "versions" / mc_version
    if not vdir.exists():
        print(f"[sync] Skipping {mc_version} (directory not created yet)")
        return

    sync_gradle_version(vdir, mod_version)

    common_main_java = vdir / "common" / "src" / "main" / "java"
    common_client_java = vdir / "common" / "src" / "client" / "java"
    common_res = vdir / "common" / "src" / "main" / "resources"
    overrides_dir = vdir / "overrides"

    # Clean generated common dirs before fresh sync
    for d in (common_main_java, common_client_java, common_res):
        if d.exists():
            shutil.rmtree(d)
        d.mkdir(parents=True, exist_ok=True)

    transformer = transform_common_1_21_1 if mc_version == "1.21.1" else transform_common_1_20_1

    # Collect override relative paths so we know what is hand-maintained
    override_main = overrides_dir / "main" / "java"
    override_client = overrides_dir / "client" / "java"
    override_res = overrides_dir / "main" / "resources"

    copied_main = 0
    for src_file in SRC_MAIN_JAVA.rglob("*.java"):
        rel = src_file.relative_to(SRC_MAIN_JAVA).as_posix()
        if rel in LOADER_OWNED_MAIN:
            continue
        ov = override_main / rel
        dst = common_main_java / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        if ov.exists():
            shutil.copy2(ov, dst)
        else:
            raw = src_file.read_text(encoding="utf-8")
            dst.write_text(transformer(rel, raw), encoding="utf-8")
        copied_main += 1

    # Also copy any extra helper classes that ONLY exist in overrides/main/java (e.g. NbtCompat)
    if override_main.exists():
        for ov_file in override_main.rglob("*.java"):
            rel = ov_file.relative_to(override_main).as_posix()
            dst = common_main_java / rel
            if not dst.exists():
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(ov_file, dst)
                copied_main += 1

    copied_client = 0
    for src_file in SRC_CLIENT_JAVA.rglob("*.java"):
        rel = src_file.relative_to(SRC_CLIENT_JAVA).as_posix()
        if rel in LOADER_OWNED_CLIENT:
            continue
        ov = override_client / rel
        dst = common_client_java / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        if ov.exists():
            shutil.copy2(ov, dst)
        else:
            raw = src_file.read_text(encoding="utf-8")
            dst.write_text(transformer(rel, raw), encoding="utf-8")
        copied_client += 1

    if override_client.exists():
        for ov_file in override_client.rglob("*.java"):
            rel = ov_file.relative_to(override_client).as_posix()
            dst = common_client_java / rel
            if not dst.exists():
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(ov_file, dst)
                copied_client += 1

    # Sync resources (textures, models, lang, offline_lines_zh.json, loot tables)
    copied_res = 0
    for res_file in SRC_MAIN_RES.rglob("*"):
        if res_file.is_dir():
            continue
        rel = res_file.relative_to(SRC_MAIN_RES).as_posix()
        if rel == "fabric.mod.json":
            continue
        # 1.21.4+ assets/elara/items/*.json is ignored on 1.21.1/1.20.1
        if rel.startswith("assets/elara/items/"):
            continue
        out_rel = rel
        if mc_version == "1.20.1" and out_rel.startswith("data/elara/loot_table/"):
            out_rel = out_rel.replace("data/elara/loot_table/", "data/elara/loot_tables/", 1)
        dst = common_res / out_rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(res_file, dst)
        copied_res += 1

    if override_res.exists():
        for ov_file in override_res.rglob("*"):
            if ov_file.is_dir():
                continue
            rel = ov_file.relative_to(override_res).as_posix()
            dst = common_res / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(ov_file, dst)

    print(f"[sync] {mc_version}: synced {copied_main} main, {copied_client} client, {copied_res} resources (version {mod_version})")


def _resolve_jdk21_env() -> dict[str, str]:
    env = os.environ.copy()
    java_home = env.get("JAVA_HOME", "")
    # On Linux/CI (actions/setup-java) or when JAVA_HOME already points to JDK 21+, respect it directly.
    if java_home and ("21" in Path(java_home).name or os.name != "nt"):
        return env
    if os.name == "nt":
        for base in (Path("C:/Program Files/Microsoft"), Path("C:/Program Files/Eclipse Adoptium"), Path("C:/Program Files/Java")):
            if base.is_dir():
                for cand in sorted(base.glob("jdk-21*"), reverse=True):
                    if (cand / "bin" / "java.exe").exists():
                        env["JAVA_HOME"] = str(cand)
                        env["PATH"] = str(cand / "bin") + os.pathsep + env.get("PATH", "")
                        return env
    return env


def run_cmd(args: list[str], cwd: Path) -> None:
    print(f"[build] Running: {' '.join(args)} (in {cwd})")
    res = subprocess.run(args, cwd=str(cwd), env=_resolve_jdk21_env())
    if res.returncode != 0:
        raise SystemExit(f"[build] FAILED ({res.returncode}): {' '.join(args)}")


def audit_server_safety() -> None:
    """Ensures zero client-only imports leaked into non-client server/common packages."""
    bad = []
    for base in [SRC_MAIN_JAVA, ROOT / "versions" / "1.21.1" / "common" / "src" / "main" / "java", ROOT / "versions" / "1.20.1" / "common" / "src" / "main" / "java"]:
        if not base.exists():
            continue
        for f in base.rglob("*.java"):
            txt = f.read_text(encoding="utf-8")
            if re.search(r"^\s*import\s+net\.minecraft\.client\.", txt, re.MULTILINE):
                bad.append(str(f.relative_to(ROOT)))
    if bad:
        raise SystemExit(f"[audit] Client imports found in server/main sources: {bad}")
    print("[audit] Server-side client-import audit PASSED (0 violations).")


def build_all(targets: list[str], mod_version: str, offline: bool = False) -> None:
    gradlew = str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
    extra = ["--offline"] if offline else []
    DIST_DIR.mkdir(parents=True, exist_ok=True)

    if "1.21.11" in targets:
        run_cmd([gradlew, "build", "--no-daemon", *extra], ROOT)
        src_jar = ROOT / "build" / "libs" / f"elara-{mod_version}.jar"
        if src_jar.exists():
            shutil.copy2(src_jar, DIST_DIR / f"elara-fabric-1.21.11-{mod_version}.jar")

    for mc in ("1.21.1", "1.20.1"):
        if mc not in targets:
            continue
        vdir = ROOT / "versions" / mc
        if not (vdir / "settings.gradle").exists():
            continue
        run_cmd([gradlew, "-p", str(vdir), ":fabric:build", ":neoforge:build", "--no-daemon", *extra], ROOT)
        for loader in ("fabric", "neoforge"):
            libs = vdir / loader / "build" / "libs"
            jars = [p for p in libs.glob(f"elara-{loader}-{mc}-{mod_version}.jar") if not p.name.endswith("-sources.jar") and not p.name.endswith("-dev.jar")]
            for j in jars:
                shutil.copy2(j, DIST_DIR / j.name)

    print("\n[dist] Built release JARs:")
    for j in sorted(DIST_DIR.glob(f"*-{mod_version}.jar")):
        print(f"  - {j.name} ({j.stat().st_size:,} bytes)")


def main() -> None:
    parser = argparse.ArgumentParser(description="Elara Multi-Version Sync & Build Tool")
    parser.add_argument("--only", nargs="+", choices=["1.21.11", "1.21.1", "1.20.1"], help="Limit to specific MC versions")
    parser.add_argument("--build", action="store_true", help="Also build all synced targets and collect JARs in dist/")
    parser.add_argument("--offline", action="store_true", help="Pass --offline to Gradle when dependencies are cached")
    args = parser.parse_args()

    mod_version = read_mod_version()
    targets = args.only if args.only else ["1.21.11", "1.21.1", "1.20.1"]

    for mc in ("1.21.1", "1.20.1"):
        if mc in targets:
            sync_target(mc, mod_version)

    audit_server_safety()

    if args.build:
        build_all(targets, mod_version, offline=args.offline)


if __name__ == "__main__":
    main()
