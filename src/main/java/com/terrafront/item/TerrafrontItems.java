package com.terrafront.item;

import com.terrafront.Terrafront;
import com.terrafront.entity.ModEntities;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registry of all non-block items, spawn eggs, munitions, and bio-stims in Terrafront.
 */
public final class TerrafrontItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Terrafront.MOD_ID);

    public static final DeferredItem<Item> MAP_TERMINAL = ITEMS.register("map_terminal",
            () -> new MapTerminalItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<Item> TESTING_MAP_TERMINAL = ITEMS.register("testing_map_terminal",
            () -> new TestingMapTerminalItem(new Item.Properties().stacksTo(1)));

    // --- Spawn Eggs ---
    public static final DeferredItem<Item> PILLAGER_ELITE_SPAWN_EGG = ITEMS.register("pillager_elite_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_ELITE, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final DeferredItem<Item> PILLAGER_WARRIOR_SPAWN_EGG = ITEMS.register("pillager_warrior_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_WARRIOR, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final DeferredItem<Item> PILLAGER_SCOUT_SPAWN_EGG = ITEMS.register("pillager_scout_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_SCOUT, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final DeferredItem<Item> PILLAGER_RIFLEMAN_SPAWN_EGG = ITEMS.register("pillager_rifleman_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_RIFLEMAN, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final DeferredItem<Item> PILLAGER_MARKSMAN_SPAWN_EGG = ITEMS.register("pillager_marksman_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_MARKSMAN, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final DeferredItem<Item> PILLAGER_COMMANDER_SPAWN_EGG = ITEMS.register("pillager_commander_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_COMMANDER, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final DeferredItem<Item> PILLAGER_ALCHEMIST_SPAWN_EGG = ITEMS.register("pillager_alchemist_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_ALCHEMIST, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final DeferredItem<Item> PILLAGER_CANNONEER_SPAWN_EGG = ITEMS.register("pillager_cannoneer_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_CANNONEER, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final DeferredItem<Item> PILLAGER_RAPIDBOW_SPAWN_EGG = ITEMS.register("pillager_rapidbow_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_RAPIDBOW, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final DeferredItem<Item> PILLAGER_IRONCLAD_SPAWN_EGG = ITEMS.register("pillager_ironclad_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_IRONCLAD, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    public static final DeferredItem<Item> PILLAGER_LEGIONNAIRE_SPAWN_EGG = ITEMS.register("pillager_legionnaire_spawn_egg",
            () -> new DeferredSpawnEggItem(ModEntities.PILLAGER_LEGIONNAIRE, 0xFFFFFF, 0xFFFFFF, new Item.Properties()));

    // --- Biome Tactical Salvage & Specialized Components ---
    public static final DeferredItem<Item> MORTAR_BARREL = ITEMS.register("mortar_barrel",
            () -> new Item(new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> HEAVY_BEARING = ITEMS.register("heavy_bearing",
            () -> new Item(new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> ACOUSTIC_HORN = ITEMS.register("acoustic_horn",
            () -> new Item(new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> TACTICAL_DOCUMENTS = ITEMS.register("tactical_documents",
            () -> new Item(new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> SCOUT_SPYGLASS = ITEMS.register("scout_spyglass",
            () -> new Item(new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> BALLISTA_BOLT_ITEM = ITEMS.register("ballista_bolt",
            () -> new Item(new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> GIANT_BOLT_BUNDLE = ITEMS.register("giant_bolt_bundle",
            () -> new Item(new Item.Properties().stacksTo(16)) {
                @Override
                public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
                    ItemStack held = player.getItemInHand(hand);
                    if (!level.isClientSide()) {
                        held.shrink(1);
                        ItemStack bolts = new ItemStack(BALLISTA_BOLT_ITEM.get(), 16);
                        if (!player.getInventory().add(bolts)) {
                            player.drop(bolts, false);
                        }
                        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                                SoundEvents.BUNDLE_DROP_CONTENTS, SoundSource.PLAYERS, 1.0F, 1.0F);
                    }
                    return InteractionResultHolder.sidedSuccess(held, level.isClientSide());
                }
            });

    public static final DeferredItem<Item> CRYO_ARTILLERY_SHELL = ITEMS.register("cryo_artillery_shell",
            () -> new ArtilleryShellItem(com.terrafront.block.entity.LoadedShellType.CRYO, new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> PILLAGER_JAVELIN = ITEMS.register("pillager_javelin",
            () -> new PillagerJavelinItem(new Item.Properties().stacksTo(4)));

    // --- Zombie Faction Bio-Stims (No recipes yet; tested on Pillager gameplay first) ---
    public static final DeferredItem<Item> COMBAT_STIM = ITEMS.register("combat_stim",
            () -> new StimInjectorItem(StimInjectorItem.StimType.COMBAT, new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> ACROBATICS_STIM = ITEMS.register("acrobatics_stim",
            () -> new StimInjectorItem(StimInjectorItem.StimType.ACROBATICS, new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> HEALING_STIM = ITEMS.register("healing_stim",
            () -> new StimInjectorItem(StimInjectorItem.StimType.HEALING, new Item.Properties().stacksTo(16)));

    // --- Artillery Ammunition ---
    public static final DeferredItem<Item> HE_ARTILLERY_SHELL = ITEMS.register("he_artillery_shell",
            () -> new ArtilleryShellItem(com.terrafront.block.entity.LoadedShellType.HE, new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> INCENDIARY_ARTILLERY_SHELL = ITEMS.register("incendiary_artillery_shell",
            () -> new ArtilleryShellItem(com.terrafront.block.entity.LoadedShellType.INCENDIARY, new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> AIRBURST_ARTILLERY_SHELL = ITEMS.register("airburst_artillery_shell",
            () -> new ArtilleryShellItem(com.terrafront.block.entity.LoadedShellType.AIRBURST, new Item.Properties().stacksTo(16)));

    public static final DeferredItem<Item> SMOKE_ARTILLERY_SHELL = ITEMS.register("smoke_artillery_shell",
            () -> new ArtilleryShellItem(com.terrafront.block.entity.LoadedShellType.SMOKE, new Item.Properties().stacksTo(16)));

    private TerrafrontItems() {
    }
}
