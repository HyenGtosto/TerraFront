package com.terrafront.block.entity;

import com.terrafront.Terrafront;
import com.terrafront.block.BuildingCoreBlock;
import com.terrafront.block.BuildingCoreType;
import com.terrafront.claim.ClaimStage;
import com.terrafront.claim.PlayerBuildingBlockTracker;
import com.terrafront.claim.PlayerConstructionTracker;
import com.terrafront.entity.ModEntities;
import com.terrafront.entity.humanity.AbstractHumanityGuardEntity;
import com.terrafront.entity.humanity.VillagerMarksmanEntity;
import com.terrafront.entity.humanity.VillagerSpotterEntity;
import com.terrafront.entity.humanity.VillagerWarriorEntity;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import com.terrafront.menu.BuildingCoreMenu;
import com.terrafront.mission.site.anchor.MissionSiteAnchorResolver;
import com.terrafront.mission.site.builder.MissionTemplatePlacer;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.util.TerrafrontMessages;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Vec3i;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * BlockEntity driving the 3 player region upgrade cores (Warhorn Tower, Watcher Tower, Patrol Barracks).
 * Sits on walking level (coreY) directly behind the structure's back wall or wool wall while the
 * template's y = 0 floor pad embeds 1 layer below surface (coreY - 1).
 * Automatically patches missing/damaged blocks bottom-up (1 block/sec, zero cost), operates via
 * a 5-slot dynamic food fuel timer ((nutrition + saturation * 0.5) * 200 ticks), respawns whole
 * guard squads after 60s, and salvages cleanly via the UI button.
 */
public class BuildingCoreBlockEntity extends BlockEntity implements MenuProvider, WorldlyContainer {

    public static final int PHASE_BLUEPRINT = 0;
    public static final int PHASE_BUILDING = 1;
    public static final int PHASE_BUILT = 2;

    public static final int FOOD_SLOTS = 5;
    public static final int BUILD_BLOCKS_PER_TICK = 6;
    public static final int AUTO_PATCH_INTERVAL_TICKS = 20; // 1 block every 1 second
    public static final int SQUAD_RESPAWN_TICKS = 1200; // 60 seconds for full squad respawn
    public static final float TICKS_PER_FOOD_POINT = 200.0F; // 10s per food point

    private static final int[] ALL_FOOD_SLOTS = new int[]{0, 1, 2, 3, 4};

    private BuildingCoreType coreType = BuildingCoreType.WARHORN_TOWER;
    private int phase = PHASE_BLUEPRINT;
    @Nullable
    private UUID ownerFactionId = null;
    private boolean deactivated = false;
    private boolean placementValid = false;

    private final NonNullList<ItemStack> items = NonNullList.withSize(FOOD_SLOTS, ItemStack.EMPTY);
    private int operationTicksRemaining = 0;
    private int currentFoodDuration = 0;
    private int autoPatchTimer = 0;

    private int buildCursor = 0;

    private final List<BlockPos> foundationBlocks = new ArrayList<>();
    private final List<UUID> guardUuids = new ArrayList<>();
    private int squadRespawnTicksRemaining = 0;

    private transient List<TemplateBlock> cachedPlan = null;
    private transient Rotation cachedRotation = null;

    protected final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> phase;
                case 1 -> operationTicksRemaining & 0xFFFF;
                case 2 -> (operationTicksRemaining >> 16) & 0xFFFF;
                case 3 -> calculateMaxOperationTicks() & 0xFFFF;
                case 4 -> (calculateMaxOperationTicks() >> 16) & 0xFFFF;
                case 5 -> deactivated ? 1 : 0;
                case 6 -> placementValid ? 1 : 0;
                case 7 -> squadRespawnTicksRemaining;
                case 8 -> countAliveGuardsForData();
                case 9 -> getExpectedGuardCount();
                case 10 -> coreType.ordinal();
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            switch (index) {
                case 0 -> phase = value;
                case 1 -> operationTicksRemaining = (operationTicksRemaining & 0xFFFF0000) | (value & 0xFFFF);
                case 2 -> operationTicksRemaining = (operationTicksRemaining & 0xFFFF) | (value << 16);
                case 5 -> deactivated = (value == 1);
                case 6 -> placementValid = (value == 1);
                case 7 -> squadRespawnTicksRemaining = value;
                case 10 -> coreType = BuildingCoreType.byOrdinal(value);
                default -> {
                }
            }
        }

        @Override
        public int getCount() {
            return 11;
        }
    };

    private record TemplateBlock(BlockPos worldPos, BlockState state, int localY) {}

    public BuildingCoreBlockEntity(BlockPos pos, BlockState state) {
        super(TerrafrontBlockEntities.BUILDING_CORE.get(), pos, state);
        if (state.getBlock() instanceof BuildingCoreBlock b) {
            this.coreType = b.getCoreType();
        }
    }

    public BuildingCoreType getCoreType() {
        return coreType;
    }

    public void setCoreType(BuildingCoreType coreType) {
        if (coreType != null && this.coreType != coreType) {
            this.coreType = coreType;
            this.cachedPlan = null;
            this.cachedRotation = null;
        }
    }

    public int getPhase() {
        return phase;
    }

    @Nullable
    public UUID getOwnerFactionId() {
        return ownerFactionId;
    }

    public void setOwnerFactionId(@Nullable UUID ownerFactionId) {
        this.ownerFactionId = ownerFactionId;
    }

    public boolean isDeactivated() {
        return deactivated;
    }

    public void setDeactivated(boolean deactivated) {
        if (this.deactivated != deactivated) {
            this.deactivated = deactivated;
            if (deactivated && this.level instanceof ServerLevel serverLevel) {
                despawnGuards(serverLevel);
            }
            setChanged();
        }
    }

    public boolean isPlacementValidClient() {
        return placementValid;
    }

    public static float computeFoodScore(int nutrition, float saturation) {
        if (nutrition <= 0 && saturation <= 0.0F) {
            return 0.0F;
        }
        return nutrition + (saturation * 0.5F);
    }

    public static int computeFoodOperationTicks(int nutrition, float saturation) {
        float score = computeFoodScore(nutrition, saturation);
        if (score <= 0.0F) {
            return 0;
        }
        return Math.max(1, Math.round(score * TICKS_PER_FOOD_POINT));
    }

    public static boolean isValidFoodFuel(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        FoodProperties food = stack.getFoodProperties(null);
        return food != null && (food.nutrition() > 0 || food.saturation() > 0.0F);
    }

    public static int getFoodOperationTicks(ItemStack stack) {
        if (!isValidFoodFuel(stack)) {
            return 0;
        }
        FoodProperties food = stack.getFoodProperties(null);
        return food != null ? computeFoodOperationTicks(food.nutrition(), food.saturation()) : 0;
    }

    public boolean hasFoodInSlots() {
        for (int i = 0; i < FOOD_SLOTS; i++) {
            if (isValidFoodFuel(items.get(i))) {
                return true;
            }
        }
        return false;
    }

    public int calculateMaxOperationTicks() {
        long total = Math.max(0, this.operationTicksRemaining);
        for (int i = 0; i < FOOD_SLOTS; i++) {
            ItemStack stack = items.get(i);
            if (!stack.isEmpty()) {
                int perItem = getFoodOperationTicks(stack);
                if (perItem > 0) {
                    total += (long) perItem * stack.getCount();
                }
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    public static boolean isOperationalState(int phase, boolean deactivated, int operationTicksRemaining, boolean hasFoodInSlots) {
        return phase == PHASE_BUILT
                && !deactivated
                && (operationTicksRemaining > 0 || hasFoodInSlots);
    }

    public boolean isOperational() {
        return isOperationalState(phase, deactivated, operationTicksRemaining, hasFoodInSlots());
    }

    public int getExpectedGuardCount() {
        return switch (coreType) {
            case WARHORN_TOWER, WATCHER_TOWER -> 1;
            case PATROL_BARRACKS -> 5;
        };
    }

    private int countAliveGuardsForData() {
        if (this.level instanceof ServerLevel serverLevel) {
            return countAliveGuards(serverLevel);
        }
        return 0;
    }

    public Rotation getStructureRotation() {
        Direction facing = getBlockState().hasProperty(BuildingCoreBlock.FACING)
                ? getBlockState().getValue(BuildingCoreBlock.FACING)
                : Direction.SOUTH;
        // Templates are built facing South (+Z) with core behind the back wall (small Z)
        return switch (facing) {
            case WEST -> Rotation.CLOCKWISE_90;
            case NORTH -> Rotation.CLOCKWISE_180;
            case EAST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    public static BlockPos computeStructureMinCorner(BlockPos corePos, BuildingCoreType type, Rotation rot) {
        Vec3i coreLocal = type.coreLocalPos();
        BlockPos zeroOrigin = MissionTemplatePlacer.computeOriginForMinCorner(BlockPos.ZERO, type.size(), rot);
        BlockPos delta = MissionTemplatePlacer.transformLocalPos(
                zeroOrigin, coreLocal.getX(), coreLocal.getY(), coreLocal.getZ(), rot);
        return corePos.subtract(delta);
    }

    public BlockPos getStructureMinCorner() {
        return computeStructureMinCorner(worldPosition, coreType, getStructureRotation());
    }

    public BlockPos getStructureOrigin() {
        return MissionTemplatePlacer.computeOriginForMinCorner(
                getStructureMinCorner(), coreType.size(), getStructureRotation());
    }

    public BlockPos transformLocalToWorld(int lx, int ly, int lz) {
        return MissionTemplatePlacer.transformLocalPos(getStructureOrigin(), lx, ly, lz, getStructureRotation());
    }

    public boolean canPlayerAccess(ServerPlayer player) {
        if (player.hasPermissions(2)) {
            return true;
        }
        if (ownerFactionId == null) {
            return true;
        }
        if (this.level instanceof ServerLevel serverLevel) {
            PlayerFaction pf = PlayerFactionData.get(serverLevel).getFactionByPlayer(player.getUUID());
            return pf != null && ownerFactionId.equals(pf.getId());
        }
        return false;
    }

    public void serverTick(ServerLevel level) {
        long gameTime = level.getGameTime();
        if (phase == PHASE_BLUEPRINT) {
            if (gameTime % 20L == 0L) {
                boolean prev = this.placementValid;
                refreshBlueprintValidation(level);
                if (prev != this.placementValid) {
                    setChanged();
                    level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            return;
        }

        if (phase == PHASE_BUILDING) {
            tickBuilding(level);
            return;
        }

        // PHASE_BUILT
        if (gameTime % 40L == 0L) {
            refreshOwnership(level);
        }

        if (!deactivated) {
            // Automatic free self-patching (1 block/sec bottom-up)
            autoPatchTimer++;
            if (autoPatchTimer >= AUTO_PATCH_INTERVAL_TICKS) {
                autoPatchTimer = 0;
                tryAutoPatchOneBlock(level);
            }

            // Dynamic food fuel timer
            tickFoodOperationTimer(level);
        }

        if (isOperational()) {
            tickGuards(level);
        } else if (!guardUuids.isEmpty()) {
            despawnGuards(level);
        }
    }

    private void tickFoodOperationTimer(ServerLevel level) {
        if (this.operationTicksRemaining > 0) {
            this.operationTicksRemaining--;
            return;
        }
        for (int i = 0; i < FOOD_SLOTS; i++) {
            ItemStack stack = items.get(i);
            int duration = getFoodOperationTicks(stack);
            if (duration <= 0) {
                continue;
            }
            ItemStack remainder = stack.getCraftingRemainingItem();
            stack.shrink(1);
            if (!remainder.isEmpty()) {
                Containers.dropItemStack(level, worldPosition.getX() + 0.5D, worldPosition.getY() + 1.0D, worldPosition.getZ() + 0.5D, remainder.copy());
            }
            this.operationTicksRemaining = duration;
            this.currentFoodDuration = duration;
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            return;
        }
    }

    public void refreshBlueprintValidation(ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) {
            this.placementValid = false;
            return;
        }
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(worldPosition);
        if (region.owner() != Faction.HUMANITY
                || region.claimStage() != ClaimStage.FULL_CLAIM
                || ownerFactionId == null
                || !ownerFactionId.equals(region.playerFactionId())) {
            this.placementValid = false;
            return;
        }

        Vec3i size = coreType.size();
        Rotation rot = getStructureRotation();
        Vec3i rotSize = MissionTemplatePlacer.rotatedSize(size, rot);
        BlockPos min = getStructureMinCorner();
        // Check y >= 1 (walking level and above); y = 0 floor pad embeds into ground at coreY - 1
        for (int x = 0; x < rotSize.getX(); x++) {
            for (int y = 1; y < rotSize.getY(); y++) {
                for (int z = 0; z < rotSize.getZ(); z++) {
                    BlockPos p = min.offset(x, y, z);
                    if (p.equals(worldPosition)) {
                        continue;
                    }
                    if (!level.hasChunkAt(p)) {
                        this.placementValid = false;
                        return;
                    }
                    BlockState bs = level.getBlockState(p);
                    if (!bs.isAir() && !MissionSiteAnchorResolver.isIgnorableSurfaceFeature(bs) && !bs.canBeReplaced()) {
                        this.placementValid = false;
                        return;
                    }
                }
            }
        }
        this.placementValid = true;
    }

    public void tryStartBuilding(ServerLevel level) {
        if (phase != PHASE_BLUEPRINT) {
            return;
        }
        refreshBlueprintValidation(level);
        if (!placementValid) {
            level.playSound(null, worldPosition, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 0.9F, 0.6F);
            return;
        }
        List<TemplateBlock> plan = getOrBuildPlan(level);
        if (plan.isEmpty()) {
            Terrafront.LOGGER.error("[Terrafront] Failed to load building template {} for core at {}",
                    coreType.templateId(), worldPosition);
            return;
        }
        this.buildCursor = 0;
        this.phase = PHASE_BUILDING;
        buildFoundationColumns(level, plan);
        level.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.1F);
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
    }

    private void buildFoundationColumns(ServerLevel level, List<TemplateBlock> plan) {
        PlayerBuildingBlockTracker tracker = PlayerBuildingBlockTracker.get(level);
        BlockPos min = getStructureMinCorner();
        int startY = min.getY() - 1; // Beneath embedded y = 0 pad (coreY - 2)
        int minY = Math.max(level.getMinBuildHeight() + 1, min.getY() - 6);
        BlockState cobble = Blocks.COBBLESTONE.defaultBlockState();
        foundationBlocks.clear();
        Set<Long> visitedCols = new HashSet<>();
        for (TemplateBlock tb : plan) {
            if (tb.localY() != 0) {
                continue;
            }
            int wx = tb.worldPos().getX();
            int wz = tb.worldPos().getZ();
            long colKey = (((long) wx) << 32) ^ (wz & 0xFFFFFFFFL);
            if (!visitedCols.add(colKey)) {
                continue;
            }
            for (int y = startY; y >= minY; y--) {
                BlockPos p = new BlockPos(wx, y, wz);
                if (p.equals(worldPosition) || !level.hasChunkAt(p)) {
                    break;
                }
                BlockState bs = level.getBlockState(p);
                if (bs.blocksMotion()) {
                    break;
                }
                level.setBlock(p, cobble, Block.UPDATE_ALL);
                tracker.trackBlock(worldPosition, p);
                foundationBlocks.add(p.immutable());
            }
        }
    }

    private void tickBuilding(ServerLevel level) {
        List<TemplateBlock> plan = getOrBuildPlan(level);
        if (plan.isEmpty()) {
            this.phase = PHASE_BUILT;
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
            return;
        }
        PlayerBuildingBlockTracker tracker = PlayerBuildingBlockTracker.get(level);
        int placed = 0;
        while (buildCursor < plan.size() && placed < BUILD_BLOCKS_PER_TICK) {
            TemplateBlock tb = plan.get(buildCursor++);
            BlockPos p = tb.worldPos();
            if (p.equals(worldPosition) || !level.hasChunkAt(p)) {
                continue;
            }
            level.setBlock(p, tb.state(), Block.UPDATE_ALL);
            tracker.trackBlock(worldPosition, p);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, tb.state()),
                    p.getX() + 0.5D, p.getY() + 0.5D, p.getZ() + 0.5D, 4, 0.25D, 0.25D, 0.25D, 0.04D);
            if (placed == 0) {
                level.playSound(null, p, tb.state().getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.65F, 1.0F);
            }
            placed++;
        }

        if (buildCursor >= plan.size()) {
            this.phase = PHASE_BUILT;
            refreshOwnership(level);
            level.playSound(null, worldPosition.above(), SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.9F, 1.1F);
            if (isOperational()) {
                spawnInitialGuards(level);
            }
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
        setChanged();
    }

    private void refreshOwnership(ServerLevel level) {
        RegionData regions = RegionData.get(level);
        RegionData.Region region = regions.regionAt(worldPosition);
        boolean shouldDeactivate = region.owner() != Faction.HUMANITY
                || region.claimStage() != ClaimStage.FULL_CLAIM
                || (ownerFactionId != null && !ownerFactionId.equals(region.playerFactionId()));
        if (shouldDeactivate != this.deactivated) {
            this.deactivated = shouldDeactivate;
            if (shouldDeactivate) {
                despawnGuards(level);
            }
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private void tryAutoPatchOneBlock(ServerLevel level) {
        List<TemplateBlock> plan = getOrBuildPlan(level);
        if (plan.isEmpty()) {
            return;
        }
        PlayerBuildingBlockTracker tracker = PlayerBuildingBlockTracker.get(level);
        for (TemplateBlock tb : plan) {
            BlockPos p = tb.worldPos();
            if (!level.hasChunkAt(p) || p.equals(worldPosition)) {
                continue;
            }
            if (!level.getBlockState(p).is(tb.state().getBlock())) {
                level.setBlock(p, tb.state(), Block.UPDATE_ALL);
                tracker.trackBlock(worldPosition, p);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                        p.getX() + 0.5D, p.getY() + 0.5D, p.getZ() + 0.5D, 4, 0.25D, 0.25D, 0.25D, 0.02D);
                level.playSound(null, p, tb.state().getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.45F, 1.15F);
                return;
            }
        }
    }

    private int countAliveGuards(ServerLevel level) {
        int alive = 0;
        for (int i = guardUuids.size() - 1; i >= 0; i--) {
            UUID id = guardUuids.get(i);
            Entity e = level.getEntity(id);
            if (e instanceof AbstractHumanityGuardEntity g && g.isAlive()) {
                alive++;
            } else if (e != null && !e.isAlive()) {
                guardUuids.remove(i);
            }
        }
        return alive;
    }

    private void tickGuards(ServerLevel level) {
        int expected = getExpectedGuardCount();
        if (expected <= 0) {
            return;
        }
        int alive = countAliveGuards(level);
        if (alive > 0) {
            squadRespawnTicksRemaining = 0;
            return;
        }
        // Whole squad dead -> wait 60s (1200 ticks) then respawn full squad together
        if (guardUuids.isEmpty() && squadRespawnTicksRemaining <= 0) {
            squadRespawnTicksRemaining = SQUAD_RESPAWN_TICKS;
            setChanged();
            return;
        }
        if (squadRespawnTicksRemaining > 0) {
            squadRespawnTicksRemaining--;
            if (squadRespawnTicksRemaining <= 0) {
                spawnInitialGuards(level);
                setChanged();
            }
        }
    }

    private void spawnInitialGuards(ServerLevel level) {
        if (getExpectedGuardCount() <= 0) {
            return;
        }
        despawnGuards(level);
        int rx = Math.floorDiv(worldPosition.getX(), RegionData.REGION_SIZE_BLOCKS);
        int rz = Math.floorDiv(worldPosition.getZ(), RegionData.REGION_SIZE_BLOCKS);

        if (coreType == BuildingCoreType.WARHORN_TOWER) {
            BlockPos perch = transformLocalToWorld(3, 12, 3);
            VillagerSpotterEntity spotter = ModEntities.VILLAGER_SPOTTER.get().create(level);
            if (spotter != null) {
                spotter.setWarhornSentry(true);
                spotter.initGuard(ownerFactionId, worldPosition, rx, rz, perch);
                spotter.moveTo(perch.getX() + 0.5D, perch.getY(), perch.getZ() + 0.5D, 0.0F, 0.0F);
                if (level.addFreshEntity(spotter)) {
                    guardUuids.add(spotter.getUUID());
                }
            }
        } else if (coreType == BuildingCoreType.WATCHER_TOWER) {
            BlockPos perch = transformLocalToWorld(4, 11, 4);
            VillagerSpotterEntity spotter = ModEntities.VILLAGER_SPOTTER.get().create(level);
            if (spotter != null) {
                spotter.setWarhornSentry(false);
                spotter.initGuard(ownerFactionId, worldPosition, rx, rz, perch);
                spotter.moveTo(perch.getX() + 0.5D, perch.getY(), perch.getZ() + 0.5D, 0.0F, 0.0F);
                if (level.addFreshEntity(spotter)) {
                    guardUuids.add(spotter.getUUID());
                }
            }
        } else if (coreType == BuildingCoreType.PATROL_BARRACKS) {
            int[][] warriorLocals = {{3, 9}, {5, 9}};
            int[][] marksmanLocals = {{2, 10}, {4, 10}, {6, 10}};
            for (int[] loc : warriorLocals) {
                BlockPos sp = snapToSurfaceNear(level, transformLocalToWorld(loc[0], 1, loc[1]));
                VillagerWarriorEntity w = ModEntities.VILLAGER_WARRIOR.get().create(level);
                if (w != null) {
                    w.initGuard(ownerFactionId, worldPosition, rx, rz, sp);
                    w.moveTo(sp.getX() + 0.5D, sp.getY() + 0.1D, sp.getZ() + 0.5D, 0.0F, 0.0F);
                    if (level.addFreshEntity(w)) {
                        guardUuids.add(w.getUUID());
                    }
                }
            }
            for (int[] loc : marksmanLocals) {
                BlockPos sp = snapToSurfaceNear(level, transformLocalToWorld(loc[0], 1, loc[1]));
                VillagerMarksmanEntity m = ModEntities.VILLAGER_MARKSMAN.get().create(level);
                if (m != null) {
                    m.initGuard(ownerFactionId, worldPosition, rx, rz, sp);
                    m.moveTo(sp.getX() + 0.5D, sp.getY() + 0.1D, sp.getZ() + 0.5D, 0.0F, 0.0F);
                    if (level.addFreshEntity(m)) {
                        guardUuids.add(m.getUUID());
                    }
                }
            }
        }
        squadRespawnTicksRemaining = 0;
        setChanged();
    }

    private static BlockPos snapToSurfaceNear(ServerLevel level, BlockPos target) {
        if (!level.hasChunkAt(target)) {
            return target;
        }
        int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, target.getX(), target.getZ());
        if (Math.abs(surfY - target.getY()) <= 3) {
            return new BlockPos(target.getX(), surfY, target.getZ());
        }
        return target;
    }

    public void triggerWarhornAlert(ServerLevel level, int sourceRX, int sourceRZ) {
        if (coreType != BuildingCoreType.WARHORN_TOWER) {
            return;
        }
        Vec3 attackerCenter = new Vec3(
                sourceRX * RegionData.REGION_SIZE_BLOCKS + RegionData.REGION_SIZE_BLOCKS * 0.5D,
                worldPosition.getY() + 12.0D,
                sourceRZ * RegionData.REGION_SIZE_BLOCKS + RegionData.REGION_SIZE_BLOCKS * 0.5D
        );
        for (UUID id : guardUuids) {
            if (level.getEntity(id) instanceof VillagerSpotterEntity spotter && spotter.isAlive()) {
                spotter.triggerWarhornBlow(attackerCenter);
            }
        }
    }

    public void despawnGuards(ServerLevel level) {
        for (UUID id : new ArrayList<>(guardUuids)) {
            Entity e = level.getEntity(id);
            if (e != null && e.isAlive()) {
                level.sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + 0.8D, e.getZ(), 10, 0.3D, 0.4D, 0.3D, 0.04D);
                e.discard();
            }
        }
        guardUuids.clear();
    }

    public void salvageCleanly(ServerLevel level, @Nullable ServerPlayer player, boolean dropCoreItem) {
        despawnGuards(level);
        PlayerBuildingBlockTracker tracker = PlayerBuildingBlockTracker.get(level);
        Set<BlockPos> tracked = new HashSet<>(tracker.removeAllForCore(worldPosition));
        tracked.addAll(foundationBlocks);
        for (BlockPos p : tracked) {
            if (p.equals(worldPosition) || !level.hasChunkAt(p)) {
                continue;
            }
            if (!level.getBlockState(p).isAir()) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                level.sendParticles(ParticleTypes.POOF, p.getX() + 0.5D, p.getY() + 0.5D, p.getZ() + 0.5D, 2, 0.2D, 0.2D, 0.2D, 0.02D);
            }
        }
        foundationBlocks.clear();

        for (int i = 0; i < FOOD_SLOTS; i++) {
            ItemStack st = items.get(i);
            if (!st.isEmpty()) {
                Containers.dropItemStack(level, worldPosition.getX() + 0.5D, worldPosition.getY() + 1.0D, worldPosition.getZ() + 0.5D, st.copy());
                items.set(i, ItemStack.EMPTY);
            }
        }

        Block coreBlock = getBlockState().getBlock();
        PlayerConstructionTracker.getInstance().onBlockBroken(level, worldPosition, getBlockState());
        level.playSound(null, worldPosition, SoundEvents.ANVIL_BREAK, SoundSource.BLOCKS, 0.7F, 1.0F);
        level.setBlock(worldPosition, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        if (dropCoreItem) {
            ItemStack coreDrop = new ItemStack(coreBlock.asItem(), 1);
            if (!coreDrop.isEmpty()) {
                Containers.dropItemStack(level, worldPosition.getX() + 0.5D, worldPosition.getY() + 1.0D, worldPosition.getZ() + 0.5D, coreDrop);
            }
        }
        if (player != null) {
            TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.building_core.salvaged");
        }
    }

    private List<TemplateBlock> getOrBuildPlan(ServerLevel level) {
        Rotation rot = getStructureRotation();
        if (cachedPlan != null && cachedRotation == rot) {
            return cachedPlan;
        }
        Optional<StructureTemplate> tplOpt = MissionTemplatePlacer.loadTemplate(level, coreType.templateId());
        if (tplOpt.isEmpty()) {
            return List.of();
        }
        StructureTemplate tpl = tplOpt.get();
        CompoundTag tag = tpl.save(new CompoundTag());
        ListTag paletteTag = tag.contains("palette", Tag.TAG_LIST)
                ? tag.getList("palette", Tag.TAG_COMPOUND)
                : (tag.contains("palettes", Tag.TAG_LIST) && !tag.getList("palettes", Tag.TAG_LIST).isEmpty()
                ? (ListTag) tag.getList("palettes", Tag.TAG_LIST).get(0) : null);
        if (paletteTag == null) {
            return List.of();
        }
        var lookup = level.holderLookup(Registries.BLOCK);
        List<BlockState> palette = new ArrayList<>(paletteTag.size());
        for (int i = 0; i < paletteTag.size(); i++) {
            palette.add(NbtUtils.readBlockState(lookup, paletteTag.getCompound(i)).rotate(rot));
        }

        Vec3i size = tpl.getSize();
        BlockPos min = getStructureMinCorner();
        BlockPos origin = MissionTemplatePlacer.computeOriginForMinCorner(min, size, rot);
        ListTag blocksTag = tag.getList("blocks", Tag.TAG_COMPOUND);
        Map<BlockPos, TemplateBlock> map = new LinkedHashMap<>();
        for (int i = 0; i < blocksTag.size(); i++) {
            CompoundTag b = blocksTag.getCompound(i);
            int stIdx = b.getInt("state");
            if (stIdx < 0 || stIdx >= palette.size()) {
                continue;
            }
            BlockState bs = palette.get(stIdx);
            if (bs.isAir() || bs.is(Blocks.STRUCTURE_VOID)) {
                continue;
            }
            ListTag posTag = b.getList("pos", Tag.TAG_INT);
            int ly = posTag.getInt(1);
            BlockPos wp = MissionTemplatePlacer.transformLocalPos(
                    origin, posTag.getInt(0), ly, posTag.getInt(2), rot).immutable();
            if (wp.equals(worldPosition)) {
                continue;
            }
            map.put(wp, new TemplateBlock(wp, bs, ly));
        }
        List<TemplateBlock> plan = new ArrayList<>(map.values());
        plan.sort(Comparator.comparingInt((TemplateBlock tb) -> tb.worldPos().getY())
                .thenComparingInt(tb -> tb.worldPos().getX())
                .thenComparingInt(tb -> tb.worldPos().getZ()));
        cachedPlan = plan;
        cachedRotation = rot;
        return plan;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.terrafront." + coreType.blockId());
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new BuildingCoreMenu(containerId, playerInventory, this, dataAccess);
    }

    @Override
    public int[] getSlotsForFace(Direction side) {
        return ALL_FOOD_SLOTS;
    }

    @Override
    public boolean canPlaceItemThroughFace(int index, ItemStack stack, @Nullable Direction direction) {
        return index >= 0 && index < FOOD_SLOTS && isValidFoodFuel(stack);
    }

    @Override
    public boolean canTakeItemThroughFace(int index, ItemStack stack, Direction direction) {
        return index >= 0 && index < FOOD_SLOTS;
    }

    @Override
    public int getContainerSize() {
        return FOOD_SLOTS;
    }

    @Override
    public boolean isEmpty() {
        for (int i = 0; i < FOOD_SLOTS; i++) {
            if (!items.get(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return (slot >= 0 && slot < FOOD_SLOTS) ? items.get(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack res = ContainerHelper.removeItem(items, slot, amount);
        if (!res.isEmpty()) {
            setChanged();
        }
        return res;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot >= 0 && slot < FOOD_SLOTS) {
            items.set(slot, stack);
            if (stack.getCount() > getMaxStackSize()) {
                stack.setCount(getMaxStackSize());
            }
            setChanged();
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return this.level != null && this.level.getBlockEntity(this.worldPosition) == this
                && player.distanceToSqr(worldPosition.getX() + 0.5D, worldPosition.getY() + 0.5D, worldPosition.getZ() + 0.5D) <= 64.0D;
    }

    @Override
    public boolean canPlaceItem(int index, ItemStack stack) {
        return index >= 0 && index < FOOD_SLOTS && isValidFoodFuel(stack);
    }

    @Override
    public void clearContent() {
        items.clear();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("core_type", coreType.ordinal());
        tag.putInt("phase", phase);
        if (ownerFactionId != null) {
            tag.putUUID("owner_faction", ownerFactionId);
        }
        tag.putBoolean("deactivated", deactivated);
        tag.putBoolean("placement_valid", placementValid);
        tag.putInt("operation_ticks", operationTicksRemaining);
        tag.putInt("current_food_duration", currentFoodDuration);
        tag.putInt("build_cursor", buildCursor);
        tag.putInt("respawn_ticks", squadRespawnTicksRemaining);
        ContainerHelper.saveAllItems(tag, items, registries);

        if (!foundationBlocks.isEmpty()) {
            tag.putLongArray("foundations", foundationBlocks.stream().mapToLong(BlockPos::asLong).toArray());
        }
        ListTag gList = new ListTag();
        for (UUID id : guardUuids) {
            CompoundTag gt = new CompoundTag();
            gt.putUUID("id", id);
            gList.add(gt);
        }
        tag.put("guards", gList);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("core_type")) {
            coreType = BuildingCoreType.byOrdinal(tag.getInt("core_type"));
        }
        phase = tag.getInt("phase");
        ownerFactionId = tag.hasUUID("owner_faction") ? tag.getUUID("owner_faction") : null;
        deactivated = tag.getBoolean("deactivated");
        placementValid = tag.getBoolean("placement_valid");
        operationTicksRemaining = tag.getInt("operation_ticks");
        currentFoodDuration = tag.getInt("current_food_duration");
        buildCursor = tag.getInt("build_cursor");
        squadRespawnTicksRemaining = tag.getInt("respawn_ticks");
        items.clear();
        ContainerHelper.loadAllItems(tag, items, registries);

        foundationBlocks.clear();
        if (tag.contains("foundations")) {
            for (long packed : tag.getLongArray("foundations")) {
                foundationBlocks.add(BlockPos.of(packed).immutable());
            }
        }
        guardUuids.clear();
        ListTag gList = tag.getList("guards", Tag.TAG_COMPOUND);
        for (int i = 0; i < gList.size(); i++) {
            CompoundTag gt = gList.getCompound(i);
            if (gt.hasUUID("id")) {
                guardUuids.add(gt.getUUID("id"));
            }
        }
        cachedPlan = null;
        cachedRotation = null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putInt("core_type", coreType.ordinal());
        tag.putInt("phase", phase);
        tag.putBoolean("placement_valid", placementValid);
        tag.putBoolean("deactivated", deactivated);
        tag.putInt("operation_ticks", operationTicksRemaining);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
