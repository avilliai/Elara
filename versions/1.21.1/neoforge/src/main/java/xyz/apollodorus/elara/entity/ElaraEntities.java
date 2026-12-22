package xyz.apollodorus.elara.entity;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import xyz.apollodorus.elara.ElaraMod;
import xyz.apollodorus.elara.entity.projectile.StarBeaconEntity;
import xyz.apollodorus.elara.entity.projectile.StarBoltEntity;

/** NeoForge 1.21.1 entity registration via RegisterEvent. */
public final class ElaraEntities {
    private ElaraEntities() {}

    public static EntityType<ElaraEntity> COMPANION;
    public static EntityType<StarBoltEntity> STAR_BOLT;
    public static EntityType<StarBeaconEntity> STAR_BEACON;
    public static EntityType<ArcaneGrimoireEntity> ARCANE_GRIMOIRE;

    public static void onRegister(RegisterEvent event) {
        event.register(RegistryKeys.ENTITY_TYPE, helper -> {
            COMPANION = EntityType.Builder.create(ElaraEntity::new, SpawnGroup.CREATURE)
                .dimensions(0.50f, 1.8f)
                .maxTrackingRange(64)
                .build("companion");
            STAR_BOLT = EntityType.Builder.<StarBoltEntity>create(StarBoltEntity::new, SpawnGroup.MISC)
                .dimensions(0.35f, 0.35f)
                .maxTrackingRange(64)
                .trackingTickInterval(4)
                .build("star_bolt");
            STAR_BEACON = EntityType.Builder.<StarBeaconEntity>create(StarBeaconEntity::new, SpawnGroup.MISC)
                .dimensions(0.35f, 0.35f)
                .maxTrackingRange(64)
                .trackingTickInterval(4)
                .build("star_beacon");
            ARCANE_GRIMOIRE = EntityType.Builder.<ArcaneGrimoireEntity>create(ArcaneGrimoireEntity::new, SpawnGroup.MISC)
                .dimensions(0.45f, 0.45f)
                .maxTrackingRange(64)
                .trackingTickInterval(1)
                .build("arcane_grimoire");

            helper.register(Identifier.of(ElaraMod.MOD_ID, "companion"), COMPANION);
            helper.register(Identifier.of(ElaraMod.MOD_ID, "star_bolt"), STAR_BOLT);
            helper.register(Identifier.of(ElaraMod.MOD_ID, "star_beacon"), STAR_BEACON);
            helper.register(Identifier.of(ElaraMod.MOD_ID, "arcane_grimoire"), ARCANE_GRIMOIRE);
        });
    }

    public static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(COMPANION, ElaraEntity.createAttributes().build());
    }

    public static void register() {}
}
