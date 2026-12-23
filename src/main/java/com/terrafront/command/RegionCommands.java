package com.terrafront.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.terrafront.Terrafront;
import com.terrafront.region.BaseTier;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.core.TerrafrontDifficulty;
import java.util.Arrays;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.block.state.properties.StructureMode;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = Terrafront.MOD_ID)
public final class RegionCommands {
    private RegionCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("terrafront")
                        .then(Commands.literal("region")
                                .then(Commands.literal("set-owner")
                                        .requires(source -> source.hasPermission(2))
                                        .then(Commands.argument("faction", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        Arrays.stream(Faction.values()).map(Faction::commandName), builder))
                                                .executes(RegionCommands::setOwner))))
                        .then(Commands.literal("wipe-faction")
                                .requires(source -> source.hasPermission(2))
                                .then(Commands.argument("faction", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                Arrays.stream(Faction.values()).filter(f -> f != Faction.UNCLAIMED).map(Faction::commandName), builder))
                                        .executes(RegionCommands::wipeFaction)))
                        .then(Commands.literal("turbo")
                                .requires(source -> source.hasPermission(2))
                                .executes(ctx -> RegionCommands.setTurboMode(ctx, !com.terrafront.ai.AIAttackManager.isTurboMode(), com.terrafront.ai.AIAttackManager.TurboScope.BOTH))
                                .then(Commands.argument("enabled", com.mojang.brigadier.arguments.BoolArgumentType.bool())
                                        .executes(ctx -> RegionCommands.setTurboMode(ctx, com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "enabled"), com.terrafront.ai.AIAttackManager.TurboScope.BOTH))
                                        .then(Commands.argument("scope", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        Arrays.stream(com.terrafront.ai.AIAttackManager.TurboScope.values())
                                                                .map(com.terrafront.ai.AIAttackManager.TurboScope::commandName), builder))
                                                .executes(RegionCommands::setTurboModeWithScope))))
                        .then(Commands.literal("difficulty")
                                .requires(source -> source.hasPermission(2))
                                .executes(RegionCommands::getDifficulty)
                                .then(Commands.argument("level", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                Arrays.stream(TerrafrontDifficulty.values()).map(TerrafrontDifficulty::commandName), builder))
                                        .executes(RegionCommands::setDifficulty)))
                        .then(Commands.literal("base")
                                .then(Commands.literal("locate")
                                        .requires(source -> source.hasPermission(2))
                                        .executes(RegionCommands::locateBase))
                                .then(Commands.literal("place")
                                        .requires(source -> source.hasPermission(2))
                                        .executes(RegionCommands::placeBaseHere)
                                        .then(Commands.argument("rx", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                .then(Commands.argument("rz", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                        .executes(RegionCommands::placeBaseAtRegion))))
                                .then(Commands.literal("clear")
                                        .requires(source -> source.hasPermission(2))
                                        .executes(RegionCommands::clearBasePlacement))
                                .then(Commands.literal("export")
                                        .requires(source -> source.hasPermission(2))
                                        .executes(ctx -> RegionCommands.exportBase(ctx, null))
                                        .then(Commands.argument("name", StringArgumentType.string())
                                                .executes(ctx -> RegionCommands.exportBase(ctx, StringArgumentType.getString(ctx, "name")))))
                                .then(Commands.literal("structure-block")
                                        .requires(source -> source.hasPermission(2))
                                        .executes(RegionCommands::setupStructureBlock)))
                        .then(Commands.literal("mission")
                                .requires(source -> source.hasPermission(2))
                                .then(Commands.literal("structure")
                                        .then(Commands.argument("type", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        java.util.List.of("mountain_lookout_post", "mountain_ridge_camp", "mountain_beacon_bastion", "mountain_ridge_battery", "forest_logging_depot", "forest_hunting_stash_shack", "forest_hunting_stash", "forest_sniping_blind_tower", "forest_sniping_blinds", "forest_underground_bunker"), builder))
                                                .executes(RegionCommands::spawnMissionStructureForExport))))
                        .then(Commands.literal("cluster")
                                .requires(source -> source.hasPermission(2))
                                .then(Commands.literal("base_tier_1")
                                        .then(Commands.argument("faction", StringArgumentType.word())
                                                .suggests(RegionCommands::suggestAiFactions)
                                                .executes(ctx -> RegionCommands.spawnCluster(ctx, ClusterSpawnTier.BASE_TIER_1))))
                                .then(Commands.literal("base_tier_2")
                                        .then(Commands.argument("faction", StringArgumentType.word())
                                                .suggests(RegionCommands::suggestAiFactions)
                                                .executes(ctx -> RegionCommands.spawnCluster(ctx, ClusterSpawnTier.BASE_TIER_2))))
                                .then(Commands.literal("base_tier_3")
                                        .then(Commands.argument("faction", StringArgumentType.word())
                                                .suggests(RegionCommands::suggestAiFactions)
                                                .executes(ctx -> RegionCommands.spawnCluster(ctx, ClusterSpawnTier.BASE_TIER_3)))))
                        .then(Commands.literal("claim")
                                .requires(source -> source.hasPermission(2))
                                .then(Commands.literal("info")
                                        .executes(RegionCommands::claimInfo))
                                .then(Commands.literal("set-stage")
                                        .then(Commands.argument("stage", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        java.util.List.of("none", "semi", "full"), builder))
                                                .executes(RegionCommands::setClaimStage)))
                                .then(Commands.literal("set-activity")
                                        .then(Commands.argument("value", com.mojang.brigadier.arguments.FloatArgumentType.floatArg(0.0F, 100.0F))
                                                .executes(RegionCommands::setClaimActivity)))));
    }

    private static int claimInfo(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(player.blockPosition());
        var pf = com.terrafront.faction.PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
        float effRes = regions.calculateEffectiveResistance(region.x(), region.z());
        float effStab = regions.calculateEffectiveStability(region.x(), region.z());
        float activity = (region.owner() == Faction.UNCLAIMED && pf != null)
                ? regions.getUnclaimedActivityForFaction(region.x(), region.z(), pf.getId())
                : region.claimActivity();
        int suppression = (region.owner() == Faction.HUMANITY && region.claimStage() == com.terrafront.claim.ClaimStage.FULL_CLAIM)
                ? Math.round(com.terrafront.claim.NaturalSpawnSuppressionHandler.calculateSuppressionChance(effRes) * 100.0F)
                : 0;
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.terrafront.claim.info",
                region.x(), region.z(),
                region.owner().displayName(),
                region.claimStage().displayName(),
                region.claimCoreInstalled() ? Component.translatable("screen.terrafront.claim.core_installed") : Component.translatable("screen.terrafront.claim.core_missing"),
                Math.round(activity),
                Math.round(effRes),
                Math.round(effStab),
                suppression), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int setClaimStage(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        String raw = StringArgumentType.getString(context, "stage");
        var stageOpt = com.terrafront.claim.ClaimStage.byCommandName(raw);
        if (stageOpt.isEmpty()) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.claim.invalid_stage", raw));
            return 0;
        }
        com.terrafront.claim.ClaimStage stage = stageOpt.get();
        var pf = com.terrafront.faction.PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
        if (stage != com.terrafront.claim.ClaimStage.NONE && pf == null) {
            context.getSource().sendFailure(Component.translatable("actionbar.terrafront.claim.must_be_in_faction"));
            return 0;
        }
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(player.blockPosition());
        regions.setClaimStageAdmin(level, region.x(), region.z(), pf != null ? pf.getId() : null, stage);
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.terrafront.claim.stage_set", region.x(), region.z(), stage.displayName()), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int setClaimActivity(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        var pf = com.terrafront.faction.PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
        if (pf == null) {
            context.getSource().sendFailure(Component.translatable("actionbar.terrafront.claim.must_be_in_faction"));
            return 0;
        }
        float val = com.mojang.brigadier.arguments.FloatArgumentType.getFloat(context, "value");
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(player.blockPosition());
        regions.setClaimActivityAdmin(level, region.x(), region.z(), pf.getId(), val);
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.terrafront.claim.activity_set", region.x(), region.z(), Math.round(val)), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int setOwner(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (player.serverLevel().dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        Faction faction = Faction.byCommandName(StringArgumentType.getString(context, "faction"))
                .orElseThrow(() -> CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownArgument().create());
        RegionData regions = RegionData.get(player.serverLevel());
        RegionData.Region region = regions.regionAt(player.blockPosition());
        if (faction == Faction.HUMANITY) {
            java.util.UUID pfId = null;
            com.terrafront.faction.PlayerFaction pf = com.terrafront.faction.PlayerFactionData.get(player.serverLevel()).getFactionByPlayer(player.getUUID());
            if (pf != null) pfId = pf.getId();
            regions.setRegion(player.serverLevel(), region.x(), region.z(), faction, 20.0F, 20.0F, BaseTier.BASE_TIER_0, 0L, null, pfId);
        } else {
            regions.setOwner(player.serverLevel(), region.x(), region.z(), faction);
        }
        context.getSource().sendSuccess(
                () -> Component.translatable("command.terrafront.region.owner_set", faction.displayName(), region.x(), region.z()), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int wipeFaction(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (player.serverLevel().dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        Faction faction = Faction.byCommandName(StringArgumentType.getString(context, "faction"))
                .orElseThrow(() -> CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownArgument().create());

        ServerLevel level = player.serverLevel();
        RegionData regions = RegionData.get(level);

        RegionData.Region currentRegion = regions.regionAt(player.blockPosition());
        int centerRX = currentRegion.x();
        int centerRZ = currentRegion.z();

        int wipedCount = 0;
        for (int dx = -24; dx <= 23; dx++) {
            for (int dz = -24; dz <= 23; dz++) {
                int rx = centerRX + dx;
                int rz = centerRZ + dz;
                RegionData.Region region = regions.regionAt(rx, rz);
                if (region.owner() == faction) {
                    regions.setOwner(level, rx, rz, Faction.UNCLAIMED);
                    wipedCount++;
                }
            }
        }

        com.terrafront.network.RequestRegionMapPayload.notifyActiveMapTerminals(level);

        final int count = wipedCount;
        context.getSource().sendSuccess(
                () -> Component.translatable("command.terrafront.wipe_success", count, faction.displayName()), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int setTurboModeWithScope(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        boolean enabled = com.mojang.brigadier.arguments.BoolArgumentType.getBool(context, "enabled");
        com.terrafront.ai.AIAttackManager.TurboScope scope = com.terrafront.ai.AIAttackManager.TurboScope
                .byCommandName(StringArgumentType.getString(context, "scope"))
                .orElseThrow(() -> CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownArgument().create());
        return setTurboMode(context, enabled, scope);
    }

    private static int setTurboMode(CommandContext<CommandSourceStack> context, boolean enabled, com.terrafront.ai.AIAttackManager.TurboScope scope) {
        ServerLevel level = context.getSource().getLevel();
        com.terrafront.ai.AIAttackManager.setTurboMode(level, enabled, scope);
        String key = switch (scope) {
            case COOLDOWN -> enabled ? "command.terrafront.turbo.cooldown.enabled" : "command.terrafront.turbo.cooldown.disabled";
            case TIMER -> enabled ? "command.terrafront.turbo.timer.enabled" : "command.terrafront.turbo.timer.disabled";
            case BOTH -> enabled ? "command.terrafront.turbo.enabled" : "command.terrafront.turbo.disabled";
        };
        context.getSource().sendSuccess(() -> Component.translatable(key), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int getDifficulty(CommandContext<CommandSourceStack> context) {
        ServerLevel overworld = context.getSource().getServer().overworld();
        TerrafrontDifficulty difficulty = RegionData.get(overworld).getDifficulty();
        context.getSource().sendSuccess(
                () -> Component.translatable("command.terrafront.difficulty.current", difficulty.displayName()), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int setDifficulty(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        TerrafrontDifficulty difficulty = TerrafrontDifficulty.byCommandName(StringArgumentType.getString(context, "level"))
                .orElseThrow(() -> CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownArgument().create());
        ServerLevel overworld = context.getSource().getServer().overworld();
        RegionData.get(overworld).setDifficulty(difficulty);
        context.getSource().sendSuccess(
                () -> Component.translatable("command.terrafront.difficulty.set", difficulty.displayName()), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int locateBase(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (player.serverLevel().dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(player.blockPosition());

        BlockPos anchor = region.baseAnchor();
        if (anchor == null && region.baseTier() != BaseTier.BASE_TIER_0) {
            anchor = com.terrafront.region.generator.ProceduralRegionGenerator.getInstance()
                    .findPhysicalBaseAnchor(level, level.getSeed(), region.x(), region.z(), region.baseTier())
                    .orElse(null);
        }

        Component anchorComp = (anchor != null)
                ? Component.translatable("command.terrafront.base.info_anchor",
                        anchor.getX(), anchor.getY(), anchor.getZ(),
                        String.format(java.util.Locale.ROOT, "%.1f",
                                Math.sqrt(player.distanceToSqr(anchor.getX(), anchor.getY(), anchor.getZ()))))
                : Component.translatable("command.terrafront.base.info_no_anchor");
        Component placedComp = Component.translatable(region.basePlaced()
                ? "command.terrafront.base.info_placed_yes"
                : "command.terrafront.base.info_placed_no");

        context.getSource().sendSuccess(() -> Component.translatable("command.terrafront.base.info",
                region.x(), region.z(),
                region.owner().displayName(),
                region.baseTier().neutralLabel(),
                anchorComp,
                placedComp), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int placeBaseHere(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (player.serverLevel().dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(player.blockPosition());
        return doPlaceBase(context, level, region.x(), region.z());
    }

    private static int placeBaseAtRegion(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerLevel overworld = player.server.overworld();
        if (overworld == null) {
            return 0;
        }
        int rx = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "rx");
        int rz = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "rz");
        return doPlaceBase(context, overworld, rx, rz);
    }

    private static int doPlaceBase(CommandContext<CommandSourceStack> context, ServerLevel level, int rx, int rz) {
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(rx, rz);

        if (region.baseTier() == BaseTier.BASE_TIER_0) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.base.no_type_coords", rx, rz));
            return 0;
        }

        boolean success = com.terrafront.region.base.BasePlacementManager.tryPlaceBase(level, rx, rz, true);
        if (success) {
            BlockPos anchor = regions.regionAt(rx, rz).baseAnchor();
            context.getSource().sendSuccess(
                    () -> Component.translatable("command.terrafront.base.place_success",
                            region.owner().displayName(),
                            anchor != null ? Component.literal(anchor.toShortString()) : Component.translatable("command.terrafront.base.info_no_anchor"),
                            rx, rz), true);
            return Command.SINGLE_SUCCESS;
        } else {
            context.getSource().sendFailure(Component.translatable("command.terrafront.base.place_failure", rx, rz));
            return 0;
        }
    }

    private static int clearBasePlacement(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (player.serverLevel().dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(player.blockPosition());
        regions.setBasePlaced(region.x(), region.z(), false);
        context.getSource().sendSuccess(
                () -> Component.translatable("command.terrafront.base.reset_success", region.x(), region.z()), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int exportBase(CommandContext<CommandSourceStack> context, String customName) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (player.serverLevel().dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(player.blockPosition());

        if (region.baseTier() == BaseTier.BASE_TIER_0) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.base.no_type"));
            return 0;
        }

        BlockPos anchor = region.baseAnchor();
        if (anchor == null) {
            anchor = com.terrafront.region.generator.ProceduralRegionGenerator.getInstance()
                    .findPhysicalBaseAnchor(level, level.getSeed(), region.x(), region.z(), region.baseTier())
                    .orElse(null);
        }
        if (anchor == null) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.base.no_anchor"));
            return 0;
        }

        com.terrafront.region.base.BaseBuildingGenerator generator = com.terrafront.region.base.BaseBuildingRegistry.getGenerator(region.owner(), region.baseTier());
        int sizeX = generator.getSizeX();
        int sizeY = generator.getHeight();
        int sizeZ = generator.getSizeZ();

        int minX = anchor.getX() - (sizeX / 2);
        int minY = anchor.getY();
        int minZ = anchor.getZ() - (sizeZ / 2);
        BlockPos origin = new BlockPos(minX, minY, minZ);

        String path = (customName != null && !customName.isBlank())
                ? customName
                : (region.owner() == Faction.PILLAGER_CONQUERORS && region.baseTier() == BaseTier.BASE_TIER_1)
                        ? "base/outpost/pillager_outpost"
                        : "base/" + region.baseTier().tierName() + "/" + region.owner().name().toLowerCase() + "_" + region.baseTier().tierName();

        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, path);

        StructureTemplateManager manager = level.getStructureManager();
        StructureTemplate template = manager.getOrCreate(id);
        template.fillFromWorld(level, origin, new Vec3i(sizeX, sizeY, sizeZ), true, Blocks.STRUCTURE_VOID);
        template.setAuthor(player.getScoreboardName());
        boolean saved = manager.save(id);

        if (saved) {
            context.getSource().sendSuccess(() -> Component.translatable("command.terrafront.structure.export_success", id, path), true);
            return Command.SINGLE_SUCCESS;
        } else {
            context.getSource().sendFailure(Component.translatable("command.terrafront.structure.export_failure"));
            return 0;
        }
    }

    private static int setupStructureBlock(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(player.blockPosition());

        if (region.baseTier() == BaseTier.BASE_TIER_0) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.base.no_type"));
            return 0;
        }

        BlockPos anchor = region.baseAnchor();
        if (anchor == null) {
            anchor = com.terrafront.region.generator.ProceduralRegionGenerator.getInstance()
                    .findPhysicalBaseAnchor(level, level.getSeed(), region.x(), region.z(), region.baseTier())
                    .orElse(null);
        }
        if (anchor == null) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.base.no_anchor"));
            return 0;
        }

        com.terrafront.region.base.BaseBuildingGenerator generator = com.terrafront.region.base.BaseBuildingRegistry.getGenerator(region.owner(), region.baseTier());
        int sizeX = generator.getSizeX();
        int sizeY = generator.getHeight();
        int sizeZ = generator.getSizeZ();

        int minX = anchor.getX() - (sizeX / 2);
        int minY = anchor.getY();
        int minZ = anchor.getZ() - (sizeZ / 2);

        // Place structure block just outside the corner
        BlockPos sbPos = new BlockPos(minX - 1, minY, minZ - 1);
        level.setBlock(sbPos, Blocks.STRUCTURE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);

        if (level.getBlockEntity(sbPos) instanceof StructureBlockEntity sb) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "base/outpost/pillager_outpost");
            sb.setStructureName(id);
            sb.setStructurePos(new BlockPos(1, 0, 1));
            sb.setStructureSize(new Vec3i(sizeX, sizeY, sizeZ));
            sb.setMode(StructureMode.SAVE);
            sb.setShowBoundingBox(true);
            sb.setIgnoreEntities(false);
            level.sendBlockUpdated(sbPos, level.getBlockState(sbPos), level.getBlockState(sbPos), 3);
        }

        context.getSource().sendSuccess(() -> Component.translatable("command.terrafront.structure.block_placed",
                sbPos.toShortString(), sizeX, sizeY, sizeZ), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int spawnMissionStructureForExport(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }
        String typeArg = StringArgumentType.getString(context, "type").toLowerCase(java.util.Locale.ROOT);

        int sizeX;
        int sizeY;
        int sizeZ;
        if ("mountain_lookout_post".equals(typeArg)) {
            sizeX = 13;
            sizeY = 24;
            sizeZ = 13;
        } else if ("mountain_ridge_camp".equals(typeArg)) {
            sizeX = 17;
            sizeY = 9;
            sizeZ = 17;
        } else if ("mountain_beacon_bastion".equals(typeArg)) {
            sizeX = 17;
            sizeY = 27;
            sizeZ = 15;
        } else if ("mountain_ridge_battery".equals(typeArg)) {
            sizeX = 41;
            sizeY = 12;
            sizeZ = 15;
        } else if ("forest_logging_depot".equals(typeArg)) {
            sizeX = 21;
            sizeY = 10;
            sizeZ = 18;
        } else if ("forest_hunting_stash_shack".equals(typeArg)) {
            sizeX = 8;
            sizeY = 7;
            sizeZ = 8;
        } else if ("forest_hunting_stash".equals(typeArg)) {
            sizeX = 28;
            sizeY = 8;
            sizeZ = 28;
        } else if ("forest_sniping_blind_tower".equals(typeArg)) {
            sizeX = 7;
            sizeY = 22;
            sizeZ = 7;
        } else if ("forest_sniping_blinds".equals(typeArg)) {
            sizeX = 28;
            sizeY = 22;
            sizeZ = 28;
        } else if ("forest_underground_bunker".equals(typeArg)) {
            sizeX = 37;
            sizeY = 17;
            sizeZ = 40;
        } else {
            context.getSource().sendFailure(Component.translatable("command.terrafront.mission.structure_unknown", typeArg));
            return 0;
        }

        net.minecraft.core.Direction facing = player.getDirection();
        BlockPos forward = player.blockPosition().relative(facing, 12);
        int surfaceY = com.terrafront.mission.site.anchor.MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, forward.getX(), forward.getZ());
        if (surfaceY == Integer.MIN_VALUE) {
            surfaceY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, forward.getX(), forward.getZ());
        }
        BlockPos anchor = new BlockPos(forward.getX(), Math.max(level.getMinBuildHeight() + 5, surfaceY), forward.getZ());

        int minY = anchor.getY();
        if ("mountain_lookout_post".equals(typeArg)) {
            com.terrafront.mission.site.builder.MountainMissionStructures.buildMountainLookoutPostDetailed(level, anchor, null);
        } else if ("mountain_ridge_camp".equals(typeArg)) {
            com.terrafront.mission.site.builder.MountainMissionStructures.buildMountainRidgeCampDetailed(level, anchor, null);
            minY = anchor.getY() - 1;
        } else if ("mountain_beacon_bastion".equals(typeArg)) {
            com.terrafront.mission.site.builder.MountainMissionStructures.buildSummitBeaconBastionDetailed(level, anchor, null);
        } else if ("forest_logging_depot".equals(typeArg)) {
            com.terrafront.mission.site.builder.ForestMissionStructures.buildForestLoggingDepotDetailed(level, anchor, null);
            minY = anchor.getY() - 1;
        } else if ("forest_hunting_stash_shack".equals(typeArg)) {
            com.terrafront.mission.site.builder.ForestMissionStructures.buildForestHuntingStashShackSingle(level, anchor, null);
            minY = anchor.getY() - 1;
        } else if ("forest_hunting_stash".equals(typeArg)) {
            com.terrafront.mission.site.builder.ForestMissionStructures.buildForestHuntingStashDetailed(level, anchor, null);
            minY = anchor.getY() - 1;
        } else if ("forest_sniping_blind_tower".equals(typeArg)) {
            com.terrafront.mission.site.builder.ForestMissionStructures.buildForestSnipingBlindTowerSingle(level, anchor, null);
            minY = anchor.getY() - 1;
        } else if ("forest_sniping_blinds".equals(typeArg)) {
            com.terrafront.mission.site.builder.ForestMissionStructures.buildForestCanopyBlindsDetailed(level, anchor, null);
            minY = anchor.getY() - 1;
        } else if ("forest_underground_bunker".equals(typeArg)) {
            com.terrafront.mission.site.builder.ForestMissionStructures.buildForestUndergroundBunkerDetailed(level, anchor, null);
            minY = anchor.getY() - 11;
        } else {
            com.terrafront.mission.site.builder.MountainMissionStructures.buildMountainRidgeBatteryDetailed(level, anchor, null);
            minY = anchor.getY() - 5;
        }

        int minX = anchor.getX() - (sizeX / 2);
        int minZ = anchor.getZ() - (sizeZ / 2);

        BlockPos sbPos = new BlockPos(minX - 1, minY, minZ - 1);
        level.setBlock(sbPos, Blocks.STRUCTURE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        if (level.getBlockEntity(sbPos) instanceof StructureBlockEntity sb) {
            sb.setStructureName(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, typeArg));
            sb.setStructurePos(new BlockPos(1, 0, 1));
            sb.setStructureSize(new Vec3i(sizeX, sizeY, sizeZ));
            sb.setMode(StructureMode.SAVE);
            sb.setShowBoundingBox(true);
            sb.setIgnoreEntities(false);
            level.sendBlockUpdated(sbPos, level.getBlockState(sbPos), level.getBlockState(sbPos), 3);
        }

        context.getSource().sendSuccess(() -> Component.translatable("command.terrafront.structure.block_placed",
                sbPos.toShortString(), sizeX, sizeY, sizeZ), true);
        return Command.SINGLE_SUCCESS;
    }

    private enum ClusterSpawnTier {
        BASE_TIER_1("command.terrafront.cluster.tier.base_tier_1"),
        BASE_TIER_2("command.terrafront.cluster.tier.base_tier_2"),
        BASE_TIER_3("command.terrafront.cluster.tier.base_tier_3");

        private final String translationKey;

        ClusterSpawnTier(String translationKey) {
            this.translationKey = translationKey;
        }

        Component displayName() {
            return Component.translatable(translationKey);
        }
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestAiFactions(
            CommandContext<CommandSourceStack> context,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(
                Arrays.stream(Faction.values()).filter(Faction::isAI).map(Faction::commandName), builder);
    }

    private static int spawnCluster(CommandContext<CommandSourceStack> context, ClusterSpawnTier tier) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (player.serverLevel().dimension() != net.minecraft.world.level.Level.OVERWORLD) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.overworld_only"));
            return 0;
        }

        String factionArg = StringArgumentType.getString(context, "faction");
        Faction faction = Faction.byCommandName(factionArg).orElse(null);
        if (faction == null || !faction.isAI()) {
            context.getSource().sendFailure(Component.translatable("command.terrafront.cluster.invalid_faction", factionArg));
            return 0;
        }

        ServerLevel level = player.serverLevel();
        RegionData regions = RegionData.get(level);
        RegionData.Region centerRegion = regions.regionAt(player.blockPosition());
        int centerRX = centerRegion.x();
        int centerRZ = centerRegion.z();

        java.util.Map<net.minecraft.world.level.ChunkPos, BaseTier> layout = buildClusterLayout(level.getSeed(), centerRX, centerRZ, tier);
        int updatedRegions = regions.forceApplyEnemyCluster(level, centerRX, centerRZ, faction, layout);
        boolean centerPlaced = com.terrafront.region.base.BasePlacementManager.tryPlaceBase(level, centerRX, centerRZ, true);
        RegionData.Region updatedCenter = regions.regionAt(centerRX, centerRZ);

        if (centerPlaced) {
            Component anchorText = updatedCenter.baseAnchor() != null
                    ? Component.literal(updatedCenter.baseAnchor().toShortString())
                    : Component.translatable("screen.terrafront.unknown");
            context.getSource().sendSuccess(
                    () -> Component.translatable("command.terrafront.cluster.spawn_success",
                            tier.displayName(), faction.displayName(), updatedRegions, centerRX, centerRZ, anchorText),
                    true);
            return Command.SINGLE_SUCCESS;
        }

        context.getSource().sendSuccess(
                () -> Component.translatable("command.terrafront.cluster.spawn_partial",
                        tier.displayName(), faction.displayName(), updatedRegions, centerRX, centerRZ),
                true);
        return Command.SINGLE_SUCCESS;
    }

    private static java.util.Map<net.minecraft.world.level.ChunkPos, BaseTier> buildClusterLayout(
            long worldSeed, int centerRX, int centerRZ, ClusterSpawnTier tier) {
        java.util.Map<net.minecraft.world.level.ChunkPos, BaseTier> layout = new java.util.LinkedHashMap<>();

        switch (tier) {
            case BASE_TIER_1 -> {
                layout.put(new net.minecraft.world.level.ChunkPos(centerRX, centerRZ), BaseTier.BASE_TIER_1);
                layout.put(new net.minecraft.world.level.ChunkPos(centerRX + 1, centerRZ), BaseTier.BASE_TIER_0);
                layout.put(new net.minecraft.world.level.ChunkPos(centerRX - 1, centerRZ), BaseTier.BASE_TIER_0);
                layout.put(new net.minecraft.world.level.ChunkPos(centerRX, centerRZ + 1), BaseTier.BASE_TIER_0);
                layout.put(new net.minecraft.world.level.ChunkPos(centerRX, centerRZ - 1), BaseTier.BASE_TIER_0);
            }
            case BASE_TIER_2 -> {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        int rx = centerRX + dx;
                        int rz = centerRZ + dz;
                        int md = Math.abs(dx) + Math.abs(dz);
                        if (md == 0) {
                            layout.put(new net.minecraft.world.level.ChunkPos(rx, rz), BaseTier.BASE_TIER_2);
                        } else if (md == 1) {
                            layout.put(new net.minecraft.world.level.ChunkPos(rx, rz), BaseTier.BASE_TIER_0);
                        } else if (md == 2) {
                            BaseTier type = (dx == 0 || dz == 0) ? BaseTier.BASE_TIER_1 : BaseTier.BASE_TIER_0;
                            layout.put(new net.minecraft.world.level.ChunkPos(rx, rz), type);
                        } else if (md == 3 && dx != 0 && dz != 0
                                && com.terrafront.region.generator.GridClusterFactionGenerator.shouldIncludeFringe(worldSeed, rx, rz)) {
                            layout.put(new net.minecraft.world.level.ChunkPos(rx, rz), BaseTier.BASE_TIER_0);
                        }
                    }
                }
            }
            case BASE_TIER_3 -> {
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        int rx = centerRX + dx;
                        int rz = centerRZ + dz;
                        int md = Math.abs(dx) + Math.abs(dz);
                        if (md == 0) {
                            layout.put(new net.minecraft.world.level.ChunkPos(rx, rz), BaseTier.BASE_TIER_3);
                        } else if (md == 1 && (dx == 0 || dz == 0)) {
                            layout.put(new net.minecraft.world.level.ChunkPos(rx, rz), BaseTier.BASE_TIER_2);
                        } else if (md <= 2) {
                            layout.put(new net.minecraft.world.level.ChunkPos(rx, rz), BaseTier.BASE_TIER_0);
                        } else if (md == 3) {
                            if (dx == 0 || dz == 0) {
                                layout.put(new net.minecraft.world.level.ChunkPos(rx, rz), BaseTier.BASE_TIER_1);
                            } else if (com.terrafront.region.generator.GridClusterFactionGenerator.shouldIncludeFringe(worldSeed, rx, rz)) {
                                layout.put(new net.minecraft.world.level.ChunkPos(rx, rz), BaseTier.BASE_TIER_0);
                            }
                        }
                    }
                }
            }
        }
        return layout;
    }
}
