package com.terrafront.block.entity;

import com.terrafront.Terrafront;
import com.terrafront.block.TerrafrontBlocks;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class TerrafrontBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Terrafront.MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MortarBlockEntity>> MORTAR =
            BLOCK_ENTITIES.register("mortar", () ->
                    BlockEntityType.Builder.of(MortarBlockEntity::new, TerrafrontBlocks.MORTAR.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PillagerBallistaBlockEntity>> PILLAGER_BALLISTA =
            BLOCK_ENTITIES.register("pillager_ballista", () ->
                    BlockEntityType.Builder.of(PillagerBallistaBlockEntity::new, TerrafrontBlocks.PILLAGER_BALLISTA.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AmmoRackBlockEntity>> AMMO_RACK =
            BLOCK_ENTITIES.register("ammo_rack", () ->
                    BlockEntityType.Builder.of(AmmoRackBlockEntity::new, TerrafrontBlocks.AMMO_RACK.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FriendlyMortarBlockEntity>> FRIENDLY_MORTAR =
            BLOCK_ENTITIES.register("friendly_mortar", () ->
                    BlockEntityType.Builder.of(FriendlyMortarBlockEntity::new, TerrafrontBlocks.FRIENDLY_MORTAR.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FriendlyBallistaBlockEntity>> FRIENDLY_BALLISTA =
            BLOCK_ENTITIES.register("friendly_ballista", () ->
                    BlockEntityType.Builder.of(FriendlyBallistaBlockEntity::new, TerrafrontBlocks.FRIENDLY_BALLISTA.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LandmineBlockEntity>> LANDMINE =
            BLOCK_ENTITIES.register("landmine", () ->
                    BlockEntityType.Builder.of(LandmineBlockEntity::new,
                            TerrafrontBlocks.LANDMINE.get(),
                            TerrafrontBlocks.PILLAGER_LANDMINE.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CommandTerminalBlockEntity>> COMMAND_TERMINAL =
            BLOCK_ENTITIES.register("command_terminal", () ->
                    BlockEntityType.Builder.of(CommandTerminalBlockEntity::new,
                            TerrafrontBlocks.COMMAND_TERMINAL.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ClaimCoreBlockEntity>> CLAIM_CORE =
            BLOCK_ENTITIES.register("claim_core", () ->
                    BlockEntityType.Builder.of(ClaimCoreBlockEntity::new,
                            TerrafrontBlocks.CLAIM_CORE.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BuildingCoreBlockEntity>> BUILDING_CORE =
            BLOCK_ENTITIES.register("building_core", () ->
                    BlockEntityType.Builder.of(BuildingCoreBlockEntity::new,
                            TerrafrontBlocks.WARHORN_TOWER_CORE.get(),
                            TerrafrontBlocks.WATCHER_TOWER_CORE.get(),
                            TerrafrontBlocks.PATROL_BARRACKS_CORE.get()).build(null));

    private TerrafrontBlockEntities() {
    }
}
