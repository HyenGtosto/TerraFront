package com.terrafront.entity;

import com.terrafront.entity.pillager.PillagerAlchemistEntity;
import com.terrafront.entity.pillager.PillagerCannoneerEntity;
import com.terrafront.entity.pillager.PillagerCommanderEntity;
import com.terrafront.entity.pillager.PillagerEliteEntity;
import com.terrafront.entity.pillager.PillagerIroncladEntity;
import com.terrafront.entity.pillager.PillagerLegionnaireEntity;
import com.terrafront.entity.pillager.PillagerMarksmanEntity;
import com.terrafront.entity.pillager.PillagerRapidbowEntity;
import com.terrafront.entity.pillager.PillagerRiflemanEntity;
import com.terrafront.entity.pillager.PillagerScoutEntity;
import com.terrafront.entity.pillager.PillagerWarriorEntity;
import com.terrafront.entity.projectile.ArtilleryShellEntity;
import com.terrafront.entity.projectile.BallistaBoltEntity;
import com.terrafront.entity.projectile.CannonBombEntity;
import com.terrafront.entity.projectile.FriendlyArtilleryShellEntity;
import com.terrafront.entity.projectile.FriendlyClusterBombletEntity;
import com.terrafront.entity.projectile.JavelinProjectileEntity;
import com.terrafront.entity.projectile.RifleBulletEntity;
import com.terrafront.entity.vehicle.PillagerAssaultBoatEntity;
import com.terrafront.entity.vehicle.PillagerPatrolBoatEntity;
import com.terrafront.entity.vehicle.SupplyWagonCartEntity;
import com.terrafront.entity.vehicle.SupplyWagonExtensionEntity;

import com.terrafront.Terrafront;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModEntities {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, Terrafront.MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerEliteEntity>> PILLAGER_ELITE =
            ENTITY_TYPES.register("pillager_elite", () ->
                    EntityType.Builder.of(PillagerEliteEntity::new, MobCategory.MONSTER)
                            .sized(0.85f, 2.6f)
                            .clientTrackingRange(10)
                            .build("pillager_elite"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerWarriorEntity>> PILLAGER_WARRIOR =
            ENTITY_TYPES.register("pillager_warrior", () ->
                    EntityType.Builder.of(PillagerWarriorEntity::new, MobCategory.MONSTER)
                            .sized(0.6f, 1.95f)
                            .clientTrackingRange(8)
                            .build("pillager_warrior"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerScoutEntity>> PILLAGER_SCOUT =
            ENTITY_TYPES.register("pillager_scout", () ->
                    EntityType.Builder.of(PillagerScoutEntity::new, MobCategory.MONSTER)
                            .sized(0.6f, 1.95f)
                            .clientTrackingRange(8)
                            .build("pillager_scout"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerRiflemanEntity>> PILLAGER_RIFLEMAN =
            ENTITY_TYPES.register("pillager_rifleman", () ->
                    EntityType.Builder.of(PillagerRiflemanEntity::new, MobCategory.MONSTER)
                            .sized(0.6f, 1.95f)
                            .clientTrackingRange(8)
                            .build("pillager_rifleman"));

    public static final DeferredHolder<EntityType<?>, EntityType<RifleBulletEntity>> RIFLE_BULLET =
            ENTITY_TYPES.register("rifle_bullet", () ->
                    EntityType.Builder.<RifleBulletEntity>of(RifleBulletEntity::new, MobCategory.MISC)
                            .sized(0.25f, 0.25f)
                            .clientTrackingRange(16)
                            .updateInterval(1)
                            .build("rifle_bullet"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerMarksmanEntity>> PILLAGER_MARKSMAN =
            ENTITY_TYPES.register("pillager_marksman", () ->
                    EntityType.Builder.of(PillagerMarksmanEntity::new, MobCategory.MONSTER)
                            .sized(0.6f, 1.95f)
                            .clientTrackingRange(8)
                            .build("pillager_marksman"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerCommanderEntity>> PILLAGER_COMMANDER =
            ENTITY_TYPES.register("pillager_commander", () ->
                    EntityType.Builder.of(PillagerCommanderEntity::new, MobCategory.MONSTER)
                            .sized(0.6f, 1.95f)
                            .clientTrackingRange(8)
                            .build("pillager_commander"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerAlchemistEntity>> PILLAGER_ALCHEMIST =
            ENTITY_TYPES.register("pillager_alchemist", () ->
                    EntityType.Builder.of(PillagerAlchemistEntity::new, MobCategory.MONSTER)
                            .sized(0.6f, 1.95f)
                            .clientTrackingRange(8)
                            .build("pillager_alchemist"));

    public static final DeferredHolder<EntityType<?>, EntityType<SupplyWagonCartEntity>> SUPPLY_WAGON_CART =
            ENTITY_TYPES.register("supply_wagon_cart", () ->
                    EntityType.Builder.of(SupplyWagonCartEntity::new, MobCategory.MISC)
                            .sized(2.4f, 2.8f)
                            .clientTrackingRange(10)
                            .build("supply_wagon_cart"));

    public static final DeferredHolder<EntityType<?>, EntityType<SupplyWagonExtensionEntity>> SUPPLY_WAGON_EXTENSION =
            ENTITY_TYPES.register("supply_wagon_extension", () ->
                    EntityType.Builder.of(SupplyWagonExtensionEntity::new, MobCategory.MISC)
                            .sized(2.4f, 2.8f)
                            .clientTrackingRange(10)
                            .build("supply_wagon_extension"));

    public static final DeferredHolder<EntityType<?>, EntityType<ArtilleryShellEntity>> ARTILLERY_SHELL =
            ENTITY_TYPES.register("artillery_shell", () ->
                    EntityType.Builder.<ArtilleryShellEntity>of(ArtilleryShellEntity::new, MobCategory.MISC)
                            .sized(0.8f, 0.8f)
                            .clientTrackingRange(20)
                            .updateInterval(1)
                            .build("artillery_shell"));

    public static final DeferredHolder<EntityType<?>, EntityType<FriendlyArtilleryShellEntity>> FRIENDLY_ARTILLERY_SHELL =
            ENTITY_TYPES.register("friendly_artillery_shell", () ->
                    EntityType.Builder.<FriendlyArtilleryShellEntity>of(FriendlyArtilleryShellEntity::new, MobCategory.MISC)
                            .sized(0.8f, 0.8f)
                            .clientTrackingRange(20)
                            .updateInterval(1)
                            .build("friendly_artillery_shell"));

    public static final DeferredHolder<EntityType<?>, EntityType<FriendlyClusterBombletEntity>> FRIENDLY_CLUSTER_BOMBLET =
            ENTITY_TYPES.register("friendly_cluster_bomblet", () ->
                    EntityType.Builder.<FriendlyClusterBombletEntity>of(FriendlyClusterBombletEntity::new, MobCategory.MISC)
                            .sized(0.35f, 0.35f)
                            .clientTrackingRange(16)
                            .updateInterval(1)
                            .build("friendly_cluster_bomblet"));

    public static final DeferredHolder<EntityType<?>, EntityType<SmokeScreenEntity>> SMOKE_SCREEN =
            ENTITY_TYPES.register("smoke_screen", () ->
                    EntityType.Builder.<SmokeScreenEntity>of(SmokeScreenEntity::new, MobCategory.MISC)
                            .sized(7.0f, 3.5f)
                            .clientTrackingRange(16)
                            .updateInterval(5)
                            .build("smoke_screen"));

    public static final DeferredHolder<EntityType<?>, EntityType<EmplacementSeatEntity>> EMPLACEMENT_SEAT =
            ENTITY_TYPES.register("emplacement_seat", () ->
                    EntityType.Builder.<EmplacementSeatEntity>of(EmplacementSeatEntity::new, MobCategory.MISC)
                            .sized(0.01f, 0.01f)
                            .clientTrackingRange(10)
                            .updateInterval(1)
                            .noSave()
                            .build("emplacement_seat"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerCannoneerEntity>> PILLAGER_CANNONEER =
            ENTITY_TYPES.register("pillager_cannoneer", () ->
                    EntityType.Builder.of(PillagerCannoneerEntity::new, MobCategory.MONSTER)
                            .sized(0.65f, 1.95f)
                            .clientTrackingRange(8)
                            .build("pillager_cannoneer"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerRapidbowEntity>> PILLAGER_RAPIDBOW =
            ENTITY_TYPES.register("pillager_rapidbow", () ->
                    EntityType.Builder.of(PillagerRapidbowEntity::new, MobCategory.MONSTER)
                            .sized(0.85f, 1.95f)
                            .clientTrackingRange(8)
                            .build("pillager_rapidbow"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerIroncladEntity>> PILLAGER_IRONCLAD =
            ENTITY_TYPES.register("pillager_ironclad", () ->
                    EntityType.Builder.of(PillagerIroncladEntity::new, MobCategory.MONSTER)
                            .sized(1.2f, 3.0f)
                            .clientTrackingRange(10)
                            .build("pillager_ironclad"));

    public static final DeferredHolder<EntityType<?>, EntityType<CannonBombEntity>> CANNON_BOMB =
            ENTITY_TYPES.register("cannon_bomb", () ->
                    EntityType.Builder.<CannonBombEntity>of(CannonBombEntity::new, MobCategory.MISC)
                            .sized(0.45f, 0.45f)
                            .clientTrackingRange(16)
                            .updateInterval(1)
                            .build("cannon_bomb"));

    public static final DeferredHolder<EntityType<?>, EntityType<BallistaBoltEntity>> BALLISTA_BOLT =
            ENTITY_TYPES.register("ballista_bolt", () ->
                    EntityType.Builder.<BallistaBoltEntity>of(BallistaBoltEntity::new, MobCategory.MISC)
                            .sized(0.5f, 0.5f)
                            .clientTrackingRange(20)
                            .updateInterval(1)
                            .build("ballista_bolt"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerLegionnaireEntity>> PILLAGER_LEGIONNAIRE =
            ENTITY_TYPES.register("pillager_legionnaire", () ->
                    EntityType.Builder.of(PillagerLegionnaireEntity::new, MobCategory.MONSTER)
                            .sized(0.65f, 2.05f)
                            .clientTrackingRange(10)
                            .build("pillager_legionnaire"));

    public static final DeferredHolder<EntityType<?>, EntityType<JavelinProjectileEntity>> JAVELIN_PROJECTILE =
            ENTITY_TYPES.register("javelin_projectile", () ->
                    EntityType.Builder.<JavelinProjectileEntity>of(JavelinProjectileEntity::new, MobCategory.MISC)
                            .sized(0.4f, 0.4f)
                            .clientTrackingRange(12)
                            .updateInterval(1)
                            .build("javelin_projectile"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerPatrolBoatEntity>> PILLAGER_PATROL_BOAT =
            ENTITY_TYPES.register("pillager_patrol_boat", () ->
                    EntityType.Builder.of(PillagerPatrolBoatEntity::new, MobCategory.MISC)
                            .sized(2.2f, 1.35f)
                            .clientTrackingRange(12)
                            .updateInterval(1)
                            .build("pillager_patrol_boat"));

    public static final DeferredHolder<EntityType<?>, EntityType<PillagerAssaultBoatEntity>> PILLAGER_ASSAULT_BOAT =
            ENTITY_TYPES.register("pillager_assault_boat", () ->
                    EntityType.Builder.of(PillagerAssaultBoatEntity::new, MobCategory.MISC)
                            .sized(2.4f, 1.45f)
                            .clientTrackingRange(12)
                            .updateInterval(1)
                            .build("pillager_assault_boat"));

    public static final DeferredHolder<EntityType<?>, EntityType<com.terrafront.entity.humanity.VillagerSpotterEntity>> VILLAGER_SPOTTER =
            ENTITY_TYPES.register("villager_spotter", () ->
                    EntityType.Builder.of(com.terrafront.entity.humanity.VillagerSpotterEntity::new, MobCategory.CREATURE)
                            .sized(0.6f, 1.95f)
                            .clientTrackingRange(10)
                            .build("villager_spotter"));

    public static final DeferredHolder<EntityType<?>, EntityType<com.terrafront.entity.humanity.VillagerWarriorEntity>> VILLAGER_WARRIOR =
            ENTITY_TYPES.register("villager_warrior", () ->
                    EntityType.Builder.of(com.terrafront.entity.humanity.VillagerWarriorEntity::new, MobCategory.CREATURE)
                            .sized(0.6f, 1.95f)
                            .clientTrackingRange(10)
                            .build("villager_warrior"));

    public static final DeferredHolder<EntityType<?>, EntityType<com.terrafront.entity.humanity.VillagerMarksmanEntity>> VILLAGER_MARKSMAN =
            ENTITY_TYPES.register("villager_marksman", () ->
                    EntityType.Builder.of(com.terrafront.entity.humanity.VillagerMarksmanEntity::new, MobCategory.CREATURE)
                            .sized(0.6f, 1.95f)
                            .clientTrackingRange(10)
                            .build("villager_marksman"));

    public static final DeferredHolder<EntityType<?>, EntityType<com.terrafront.entity.projectile.SpotterSpectralArrowEntity>> SPOTTER_SPECTRAL_ARROW =
            ENTITY_TYPES.register("spotter_spectral_arrow", () ->
                    EntityType.Builder.<com.terrafront.entity.projectile.SpotterSpectralArrowEntity>of(
                                    com.terrafront.entity.projectile.SpotterSpectralArrowEntity::new, MobCategory.MISC)
                            .sized(0.5f, 0.5f)
                            .clientTrackingRange(20)
                            .updateInterval(1)
                            .build("spotter_spectral_arrow"));

    private ModEntities() {
    }

    public static void register(IEventBus modEventBus) {
        ENTITY_TYPES.register(modEventBus);
        modEventBus.addListener(ModEntities::registerAttributes);
    }

    public static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(PILLAGER_ELITE.get(), PillagerEliteEntity.createAttributes().build());
        event.put(PILLAGER_WARRIOR.get(), PillagerWarriorEntity.createAttributes().build());
        event.put(PILLAGER_SCOUT.get(), PillagerScoutEntity.createAttributes().build());
        event.put(PILLAGER_RIFLEMAN.get(), PillagerRiflemanEntity.createAttributes().build());
        event.put(PILLAGER_MARKSMAN.get(), PillagerMarksmanEntity.createAttributes().build());
        event.put(PILLAGER_COMMANDER.get(), PillagerCommanderEntity.createAttributes().build());
        event.put(PILLAGER_ALCHEMIST.get(), PillagerAlchemistEntity.createAttributes().build());
        event.put(PILLAGER_CANNONEER.get(), PillagerCannoneerEntity.createAttributes().build());
        event.put(PILLAGER_RAPIDBOW.get(), PillagerRapidbowEntity.createAttributes().build());
        event.put(PILLAGER_IRONCLAD.get(), PillagerIroncladEntity.createAttributes().build());
        event.put(SUPPLY_WAGON_CART.get(), SupplyWagonCartEntity.createAttributes().build());
        event.put(SUPPLY_WAGON_EXTENSION.get(), SupplyWagonExtensionEntity.createAttributes().build());
        event.put(PILLAGER_LEGIONNAIRE.get(), PillagerLegionnaireEntity.createAttributes().build());
        event.put(PILLAGER_PATROL_BOAT.get(), PillagerPatrolBoatEntity.createAttributes().build());
        event.put(PILLAGER_ASSAULT_BOAT.get(), PillagerAssaultBoatEntity.createAttributes().build());
        event.put(VILLAGER_SPOTTER.get(), com.terrafront.entity.humanity.VillagerSpotterEntity.createAttributes().build());
        event.put(VILLAGER_WARRIOR.get(), com.terrafront.entity.humanity.VillagerWarriorEntity.createAttributes().build());
        event.put(VILLAGER_MARKSMAN.get(), com.terrafront.entity.humanity.VillagerMarksmanEntity.createAttributes().build());
    }
}
