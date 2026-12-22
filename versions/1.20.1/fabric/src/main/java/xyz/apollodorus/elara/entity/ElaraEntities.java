package xyz.apollodorus.elara.entity;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.projectile.StarBeaconEntity;
import xyz.apollodorus.elara.entity.projectile.StarBoltEntity;

/** Fabric 1.20.1 entity registration. */
public final class ElaraEntities {
    private ElaraEntities() {}

    public static final EntityType<ElaraEntity> COMPANION = Registry.register(
        Registries.ENTITY_TYPE,
        new Identifier(ElaraMod.MOD_ID, "companion"),
        EntityType.Builder.create(ElaraEntity::new, SpawnGroup.CREATURE)
            .setDimensions(0.50f, 1.8f)
            .maxTrackingRange(64)
            .build("companion")
    );

    public static final EntityType<StarBoltEntity> STAR_BOLT = Registry.register(
        Registries.ENTITY_TYPE,
        new Identifier(ElaraMod.MOD_ID, "star_bolt"),
        EntityType.Builder.<StarBoltEntity>create(StarBoltEntity::new, SpawnGroup.MISC)
            .setDimensions(0.35f, 0.35f)
            .maxTrackingRange(64)
            .trackingTickInterval(4)
            .build("star_bolt")
    );

    public static final EntityType<StarBeaconEntity> STAR_BEACON = Registry.register(
        Registries.ENTITY_TYPE,
        new Identifier(ElaraMod.MOD_ID, "star_beacon"),
        EntityType.Builder.<StarBeaconEntity>create(StarBeaconEntity::new, SpawnGroup.MISC)
            .setDimensions(0.35f, 0.35f)
            .maxTrackingRange(64)
            .trackingTickInterval(4)
            .build("star_beacon")
    );

    public static final EntityType<ArcaneGrimoireEntity> ARCANE_GRIMOIRE = Registry.register(
        Registries.ENTITY_TYPE,
        new Identifier(ElaraMod.MOD_ID, "arcane_grimoire"),
        EntityType.Builder.<ArcaneGrimoireEntity>create(ArcaneGrimoireEntity::new, SpawnGroup.MISC)
            .setDimensions(0.45f, 0.45f)
            .maxTrackingRange(64)
            .trackingTickInterval(1)
            .build("arcane_grimoire")
    );

    public static void register() {
        FabricDefaultAttributeRegistry.register(COMPANION, ElaraEntity.createAttributes());
    }
}
