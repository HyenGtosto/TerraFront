package com.terrafront.block;

import com.terrafront.Terrafront;
import com.terrafront.item.TerrafrontItems;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class TerrafrontBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Terrafront.MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Terrafront.MOD_ID);

    public static final DeferredBlock<Block> CLAIM_CORE = BLOCKS.registerSimpleBlock("claim_core",
            BlockBehaviour.Properties.ofFullCopy(Blocks.DIRT));
    public static final DeferredItem<BlockItem> CLAIM_CORE_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("claim_core", CLAIM_CORE);

    public static final DeferredBlock<Block> COMMAND_TERMINAL = BLOCKS.register("command_terminal",
            () -> new CommandTerminalBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.5F, 6.0F)
                    .sound(SoundType.NETHERITE_BLOCK)
                    .noOcclusion()));
    public static final DeferredItem<BlockItem> COMMAND_TERMINAL_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("command_terminal", COMMAND_TERMINAL);

    // --- Reward / Pristine Machinery Blocks & Items ---
    public static final DeferredBlock<Block> SALVAGED_MORTAR_CORE = BLOCKS.registerSimpleBlock("salvaged_mortar_core",
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(5.0F, 1200.0F)
                    .sound(SoundType.NETHERITE_BLOCK)
                    .requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> SALVAGED_MORTAR_CORE_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("salvaged_mortar_core", SALVAGED_MORTAR_CORE);

    public static final DeferredBlock<Block> HEAVY_PIVOT_BEARING = BLOCKS.registerSimpleBlock("heavy_pivot_bearing",
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(5.0F, 1200.0F)
                    .sound(SoundType.NETHERITE_BLOCK)
                    .requiresCorrectToolForDrops());
    public static final DeferredItem<BlockItem> HEAVY_PIVOT_BEARING_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("heavy_pivot_bearing", HEAVY_PIVOT_BEARING);

    // --- Warhorn Tower Objective Block ---
    public static final DeferredBlock<Block> WARHORN = BLOCKS.registerSimpleBlock("warhorn",
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.5F, 1.5F)
                    .sound(SoundType.METAL));
    public static final DeferredItem<BlockItem> WARHORN_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("warhorn", WARHORN);

    // --- Salvage Machinery Blocks (Armored during combat, disarmed on victory) ---
    public static final DeferredBlock<Block> COMMANDER_WAR_DESK = BLOCKS.register("commander_war_desk",
            () -> new SalvageMachineryBlock(SalvageMachineryBlock.SalvageType.WAR_DESK));
    public static final DeferredItem<BlockItem> COMMANDER_WAR_DESK_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("commander_war_desk", COMMANDER_WAR_DESK);

    // --- Heavy Emplacements ---
    public static final DeferredBlock<MortarBlock> MORTAR = BLOCKS.register("mortar", MortarBlock::new);
    public static final DeferredItem<BlockItem> MORTAR_ITEM = TerrafrontItems.ITEMS.register("mortar",
            () -> new com.terrafront.item.EmplacementBlockItem(
                    MORTAR.get(), "pillager_mortar", "pillager_mortar", true, new net.minecraft.world.item.Item.Properties()));

    public static final DeferredBlock<PillagerBallistaBlock> PILLAGER_BALLISTA = BLOCKS.register("pillager_ballista", PillagerBallistaBlock::new);
    public static final DeferredItem<BlockItem> PILLAGER_BALLISTA_ITEM = TerrafrontItems.ITEMS.register("pillager_ballista",
            () -> new com.terrafront.item.EmplacementBlockItem(
                    PILLAGER_BALLISTA.get(), "pillager_ballista", "pillager_ballista", false, new net.minecraft.world.item.Item.Properties()));

    public static final DeferredBlock<AmmoRackBlock> AMMO_RACK = BLOCKS.register("ammo_rack", () -> new AmmoRackBlock());
    public static final DeferredItem<BlockItem> AMMO_RACK_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("ammo_rack", AMMO_RACK);

    public static final DeferredBlock<FriendlyMortarBlock> FRIENDLY_MORTAR = BLOCKS.register("friendly_mortar", FriendlyMortarBlock::new);
    public static final DeferredItem<BlockItem> FRIENDLY_MORTAR_ITEM = TerrafrontItems.ITEMS.register("friendly_mortar",
            () -> new com.terrafront.item.EmplacementBlockItem(
                    FRIENDLY_MORTAR.get(), "friendly_mortar", "friendly_mortar", true, new net.minecraft.world.item.Item.Properties()));

    public static final DeferredBlock<FriendlyBallistaBlock> FRIENDLY_BALLISTA = BLOCKS.register("friendly_ballista", FriendlyBallistaBlock::new);
    public static final DeferredItem<BlockItem> FRIENDLY_BALLISTA_ITEM = TerrafrontItems.ITEMS.register("friendly_ballista",
            () -> new com.terrafront.item.EmplacementBlockItem(
                    FRIENDLY_BALLISTA.get(), "ballista_turret", "ballista_turret", false, new net.minecraft.world.item.Item.Properties()));

    public static final DeferredBlock<BarbedWireBlock> BARBED_WIRE = BLOCKS.register("barbed_wire", () -> new BarbedWireBlock());
    public static final DeferredItem<BlockItem> BARBED_WIRE_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("barbed_wire", BARBED_WIRE);

    public static final DeferredBlock<SandbagsBlock> SANDBAGS = BLOCKS.register("sandbags", () -> new SandbagsBlock());
    public static final DeferredItem<BlockItem> SANDBAGS_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("sandbags", SANDBAGS);

    public static final DeferredBlock<LandmineBlock> LANDMINE = BLOCKS.register("landmine", () -> new LandmineBlock(false));
    public static final DeferredItem<BlockItem> LANDMINE_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("landmine", LANDMINE);

    public static final DeferredBlock<LandmineBlock> PILLAGER_LANDMINE = BLOCKS.register("pillager_landmine", () -> new LandmineBlock(true));
    public static final DeferredItem<BlockItem> PILLAGER_LANDMINE_ITEM = TerrafrontItems.ITEMS.registerSimpleBlockItem("pillager_landmine", PILLAGER_LANDMINE);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TERRAFRONT_TAB = CREATIVE_MODE_TABS.register("terrafront",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.terrafront"))
                    .icon(() -> new ItemStack(TerrafrontItems.MAP_TERMINAL.get()))
                    .displayItems((params, output) -> {
                        // Core & Command Tools
                        output.accept(CLAIM_CORE_ITEM);
                        output.accept(COMMAND_TERMINAL_ITEM);
                        output.accept(TerrafrontItems.MAP_TERMINAL);
                        if (params.hasPermissions()) {
                            output.accept(TerrafrontItems.TESTING_MAP_TERMINAL);
                        }

                        // Friendly Emplacements, Weapons & Ammunition
                        output.accept(FRIENDLY_MORTAR_ITEM);
                        output.accept(FRIENDLY_BALLISTA_ITEM);
                        output.accept(BARBED_WIRE_ITEM);
                        output.accept(SANDBAGS_ITEM);
                        output.accept(LANDMINE_ITEM);
                        output.accept(PILLAGER_LANDMINE_ITEM);
                        output.accept(MORTAR_ITEM);
                        output.accept(PILLAGER_BALLISTA_ITEM);
                        output.accept(AMMO_RACK_ITEM);
                        output.accept(TerrafrontItems.BALLISTA_BOLT_ITEM);
                        output.accept(TerrafrontItems.GIANT_BOLT_BUNDLE);
                        output.accept(TerrafrontItems.HE_ARTILLERY_SHELL);
                        output.accept(TerrafrontItems.INCENDIARY_ARTILLERY_SHELL);
                        output.accept(TerrafrontItems.AIRBURST_ARTILLERY_SHELL);
                        output.accept(TerrafrontItems.SMOKE_ARTILLERY_SHELL);
                        output.accept(TerrafrontItems.CRYO_ARTILLERY_SHELL);
                        output.accept(TerrafrontItems.PILLAGER_JAVELIN);

                        // Mission & Salvage Blocks / Items
                        output.accept(WARHORN_ITEM);
                        output.accept(COMMANDER_WAR_DESK_ITEM);
                        output.accept(SALVAGED_MORTAR_CORE_ITEM);
                        output.accept(HEAVY_PIVOT_BEARING_ITEM);

                        // Bio-Stims
                        output.accept(TerrafrontItems.COMBAT_STIM);
                        output.accept(TerrafrontItems.ACROBATICS_STIM);
                        output.accept(TerrafrontItems.HEALING_STIM);

                        // Spawn Eggs
                        output.accept(TerrafrontItems.PILLAGER_ELITE_SPAWN_EGG);
                        output.accept(TerrafrontItems.PILLAGER_WARRIOR_SPAWN_EGG);
                        output.accept(TerrafrontItems.PILLAGER_SCOUT_SPAWN_EGG);
                        output.accept(TerrafrontItems.PILLAGER_RIFLEMAN_SPAWN_EGG);
                        output.accept(TerrafrontItems.PILLAGER_MARKSMAN_SPAWN_EGG);
                        output.accept(TerrafrontItems.PILLAGER_COMMANDER_SPAWN_EGG);
                        output.accept(TerrafrontItems.PILLAGER_ALCHEMIST_SPAWN_EGG);
                        output.accept(TerrafrontItems.PILLAGER_CANNONEER_SPAWN_EGG);
                        output.accept(TerrafrontItems.PILLAGER_RAPIDBOW_SPAWN_EGG);
                        output.accept(TerrafrontItems.PILLAGER_IRONCLAD_SPAWN_EGG);
                        output.accept(TerrafrontItems.PILLAGER_LEGIONNAIRE_SPAWN_EGG);
                    })
                    .build());

    private TerrafrontBlocks() {
    }
}
