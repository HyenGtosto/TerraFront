package com.terrafront.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Heavy durable machinery block that houses uncraftable Pristine Cores.
 * Immune to combat damage while locked; disarms and unlocks upon sector victory.
 */
public class SalvageMachineryBlock extends Block {

    public static final BooleanProperty DISARMED = BooleanProperty.create("disarmed");
    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;

    private static final VoxelShape TABLE_SHAPE = Block.box(0.0D, 0.0D, 0.0D, 16.0D, 15.0D, 16.0D);

    public enum SalvageType {
        WAR_DESK
    }

    private final SalvageType salvageType;

    public SalvageMachineryBlock(SalvageType salvageType) {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(3.5F, 3600000.0F) // Extremely blast resistant to prevent accidental TNT destruction
                .sound(SoundType.METAL)
                .requiresCorrectToolForDrops()
                .noOcclusion());
        this.salvageType = salvageType;
        registerDefaultState(this.stateDefinition.any()
                .setValue(DISARMED, false)
                .setValue(NORTH, false)
                .setValue(EAST, false)
                .setValue(SOUTH, false)
                .setValue(WEST, false));
    }

    public SalvageType getSalvageType() {
        return salvageType;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(DISARMED, NORTH, EAST, SOUTH, WEST);
    }

    private boolean connectsTo(BlockState other) {
        return other.getBlock() instanceof SalvageMachineryBlock desk && desk.salvageType == this.salvageType;
    }

    private BlockState computeConnections(BlockGetter level, BlockPos pos, BlockState state) {
        return state
                .setValue(NORTH, connectsTo(level.getBlockState(pos.north())))
                .setValue(EAST, connectsTo(level.getBlockState(pos.east())))
                .setValue(SOUTH, connectsTo(level.getBlockState(pos.south())))
                .setValue(WEST, connectsTo(level.getBlockState(pos.west())));
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return computeConnections(context.getLevel(), context.getClickedPos(), defaultBlockState());
    }

    @Override
    protected BlockState updateShape(
            BlockState state,
            Direction direction,
            BlockState neighborState,
            LevelAccessor level,
            BlockPos pos,
            BlockPos neighborPos
    ) {
        return switch (direction) {
            case NORTH -> state.setValue(NORTH, connectsTo(neighborState));
            case EAST -> state.setValue(EAST, connectsTo(neighborState));
            case SOUTH -> state.setValue(SOUTH, connectsTo(neighborState));
            case WEST -> state.setValue(WEST, connectsTo(neighborState));
            default -> super.updateShape(state, direction, neighborState, level, pos, neighborPos);
        };
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide() && !oldState.is(this)) {
            BlockState updated = computeConnections(level, pos, state);
            if (!updated.equals(state)) {
                level.setBlock(pos, updated, Block.UPDATE_CLIENTS);
            }
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos nbrPos = pos.relative(dir);
                BlockState nbrState = level.getBlockState(nbrPos);
                if (connectsTo(nbrState)) {
                    BlockState nbrUpdated = computeConnections(level, nbrPos, nbrState);
                    if (!nbrUpdated.equals(nbrState)) {
                        level.setBlock(nbrPos, nbrUpdated, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return TABLE_SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return TABLE_SHAPE;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_180 -> state
                    .setValue(NORTH, state.getValue(SOUTH))
                    .setValue(EAST, state.getValue(WEST))
                    .setValue(SOUTH, state.getValue(NORTH))
                    .setValue(WEST, state.getValue(EAST));
            case COUNTERCLOCKWISE_90 -> state
                    .setValue(NORTH, state.getValue(EAST))
                    .setValue(EAST, state.getValue(SOUTH))
                    .setValue(SOUTH, state.getValue(WEST))
                    .setValue(WEST, state.getValue(NORTH));
            case CLOCKWISE_90 -> state
                    .setValue(NORTH, state.getValue(WEST))
                    .setValue(EAST, state.getValue(NORTH))
                    .setValue(SOUTH, state.getValue(EAST))
                    .setValue(WEST, state.getValue(SOUTH));
            default -> state;
        };
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return switch (mirror) {
            case LEFT_RIGHT -> state
                    .setValue(NORTH, state.getValue(SOUTH))
                    .setValue(SOUTH, state.getValue(NORTH));
            case FRONT_BACK -> state
                    .setValue(EAST, state.getValue(WEST))
                    .setValue(WEST, state.getValue(EAST));
            default -> super.mirror(state, mirror);
        };
    }

    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (!state.getValue(DISARMED)) {
            // Unbreakable during active combat
            return 0.0F;
        }
        return super.getDestroyProgress(state, player, level, pos);
    }

    @Override
    public void attack(BlockState state, Level level, BlockPos pos, Player player) {
        if (!state.getValue(DISARMED) && !level.isClientSide) {
            level.playSound(null, pos, SoundEvents.SHIELD_BLOCK, SoundSource.BLOCKS, 0.8F, 1.2F);
            com.terrafront.util.TerrafrontMessages.sendActionBar(player, "actionbar.terrafront.salvage.armored_info");
            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.CRIT, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 6, 0.2D, 0.2D, 0.2D, 0.05D);
            }
        }
        super.attack(state, level, pos, player);
    }

    /**
     * Drops salvage items upon being mined in disarmed state.
     */
    public List<ItemStack> getSalvageDrops(BlockState state) {
        List<ItemStack> drops = new ArrayList<>();
        if (!state.getValue(DISARMED)) {
            return drops;
        }
        return drops;
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, net.minecraft.world.level.storage.loot.LootParams.Builder params) {
        List<ItemStack> drops = getSalvageDrops(state);
        if (state.getValue(DISARMED) && params.getLevel().getRandom().nextFloat() < 0.5F) {
            drops.add(new ItemStack(com.terrafront.item.TerrafrontItems.TACTICAL_DOCUMENTS.get(), 1));
        }
        return drops;
    }

    /**
     * Disarms the machinery block at the given position, unlocking it for harvest.
     */
    public static void disarm(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof SalvageMachineryBlock && !state.getValue(DISARMED)) {
            level.setBlock(pos, state.setValue(DISARMED, true), Block.UPDATE_ALL);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, 12, 0.3D, 0.3D, 0.3D, 0.05D);
            level.playSound(null, pos, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 0.8F, 0.8F);
            level.playSound(null, pos, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.6F, 1.4F);
        }
    }

    /**
     * Rearms the machinery block at the given position, locking it for combat.
     */
    public static void rearm(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof SalvageMachineryBlock && state.getValue(DISARMED)) {
            level.setBlock(pos, state.setValue(DISARMED, false), Block.UPDATE_ALL);
        }
    }
}
