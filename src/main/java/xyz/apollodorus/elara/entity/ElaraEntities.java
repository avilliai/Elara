package xyz.apollodorus.elara.entity;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.projectile.StarBeaconEntity;
import xyz.apollodorus.elara.entity.projectile.StarBoltEntity;

/** Registers Elara's entity types and attributes. */
public final class ElaraEntities {
    private ElaraEntities() {}

    public static final RegistryKey<EntityType<?>> COMPANION_KEY =
        RegistryKey.of(RegistryKeys.ENTITY_TYPE, Identifier.of(ElaraMod.MOD_ID, "companion"));
    public static final RegistryKey<EntityType<?>> STAR_BOLT_KEY =
        RegistryKey.of(RegistryKeys.ENTITY_TYPE, Identifier.of(ElaraMod.MOD_ID, "star_bolt"));
    public static final RegistryKey<EntityType<?>> STAR_BEACON_KEY =
        RegistryKey.of(RegistryKeys.ENTITY_TYPE, Identifier.of(ElaraMod.MOD_ID, "star_beacon"));
    public static final RegistryKey<EntityType<?>> ARCANE_GRIMOIRE_KEY =
        RegistryKey.of(RegistryKeys.ENTITY_TYPE, Identifier.of(ElaraMod.MOD_ID, "arcane_grimoire"));

    public static final EntityType<ElaraEntity> COMPANION = Registry.register(
        Registries.ENTITY_TYPE,
        COMPANION_KEY,
        EntityType.Builder.create(ElaraEntity::new, SpawnGroup.CREATURE)
            .dimensions(0.50f, 1.8f)
            .maxTrackingRange(64)
            .build(COMPANION_KEY)
    );

    public static final EntityType<StarBoltEntity> STAR_BOLT = Registry.register(
        Registries.ENTITY_TYPE,
        STAR_BOLT_KEY,
        EntityType.Builder.<StarBoltEntity>create(StarBoltEntity::new, SpawnGroup.MISC)
            .dimensions(0.35f, 0.35f)
            .maxTrackingRange(64)
            .trackingTickInterval(4)
            .build(STAR_BOLT_KEY)
    );

    public static final EntityType<StarBeaconEntity> STAR_BEACON = Registry.register(
        Registries.ENTITY_TYPE,
        STAR_BEACON_KEY,
        EntityType.Builder.<StarBeaconEntity>create(StarBeaconEntity::new, SpawnGroup.MISC)
            .dimensions(0.35f, 0.35f)
            .maxTrackingRange(64)
            .trackingTickInterval(4)
            .build(STAR_BEACON_KEY)
    );

    public static final EntityType<ArcaneGrimoireEntity> ARCANE_GRIMOIRE = Registry.register(
        Registries.ENTITY_TYPE,
        ARCANE_GRIMOIRE_KEY,
        EntityType.Builder.<ArcaneGrimoireEntity>create(ArcaneGrimoireEntity::new, SpawnGroup.MISC)
            .dimensions(0.45f, 0.45f)
            .maxTrackingRange(64)
            .trackingTickInterval(1)
            .build(ARCANE_GRIMOIRE_KEY)
    );

    public static void register() {
        FabricDefaultAttributeRegistry.register(COMPANION, ElaraEntity.createAttributes());
    }
}
