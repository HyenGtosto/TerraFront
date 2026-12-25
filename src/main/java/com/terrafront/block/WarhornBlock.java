package com.terrafront.block;

import com.mojang.serialization.MapCodec;
import com.terrafront.claim.PlayerBuildingBlockTracker;
import com.terrafront.item.TerrafrontItems;
import com.terrafront.mission.biome.BiomeMissionSiteHelper;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Directional mounted brass-and-iron Warhorn objective block.
 * Faces horizontally outward (default North / -Z) to orient properly on Warhorn Towers.
 */
public class WarhornBlock extends Block {

    public static final MapCodec<WarhornBlock> CODEC = simpleCodec(WarhornBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    private static final VoxelShape SHAPE_NORTH = Shapes.or(
            Block.box(3.0D, 0.0D, 3.0D, 13.0D, 2.0D, 13.0D),
            Block.box(2.0D, 2.0D, 0.0D, 14.0D, 14.0D, 15.0D)
    );
    private static final VoxelShape SHAPE_SOUTH = Shapes.or(
            Block.box(3.0D, 0.0D, 3.0D, 13.0D, 2.0D, 13.0D),
            Block.box(2.0D, 2.0D, 1.0D, 14.0D, 14.0D, 16.0D)
    );
    private static final VoxelShape SHAPE_EAST = Shapes.or(
            Block.box(3.0D, 0.0D, 3.0D, 13.0D, 2.0D, 13.0D),
            Block.box(1.0D, 2.0D, 2.0D, 16.0D, 14.0D, 14.0D)
    );
    private static final VoxelShape SHAPE_WEST = Shapes.or(
            Block.box(3.0D, 0.0D, 3.0D, 13.0D, 2.0D, 13.0D),
            Block.box(0.0D, 2.0D, 2.0D, 15.0D, 14.0D, 14.0D)
    );

    public WarhornBlock(BlockBehaviour.Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    public WarhornBlock() {
        this(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(2.5F, 1.5F)
                .sound(SoundType.METAL)
                .noOcclusion());
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> SHAPE_SOUTH;
            case EAST -> SHAPE_EAST;
            case WEST -> SHAPE_WEST;
            default -> SHAPE_NORTH;
        };
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public void onBlockExploded(BlockState state, Level level, BlockPos pos, Explosion explosion) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel
                && !PlayerBuildingBlockTracker.isTrackedPlayerBuildingBlock(serverLevel, pos)) {
            BiomeMissionSiteHelper.dropProtectedChestLoot(
                    serverLevel, pos, List.of(new ItemStack(TerrafrontItems.ACOUSTIC_HORN.get(), 1)));
        }
        super.onBlockExploded(state, level, pos, explosion);
    }

    @Override
    public void playerDestroy(
            Level level,
            Player player,
            BlockPos pos,
            BlockState state,
            @Nullable BlockEntity blockEntity,
            ItemStack tool
    ) {
        super.playerDestroy(level, player, pos, state, blockEntity, tool);
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel
                && !player.isCreative()
                && !PlayerBuildingBlockTracker.isTrackedPlayerBuildingBlock(serverLevel, pos)) {
            popResource(serverLevel, pos, new ItemStack(TerrafrontItems.ACOUSTIC_HORN.get(), 1));
        }
    }
}
