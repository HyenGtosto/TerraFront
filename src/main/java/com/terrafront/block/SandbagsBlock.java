package com.terrafront.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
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
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Waist-high (12px / 0.75-block) connecting defensive sandbag barricade with slight blast
 * resistance and automatic straight/90-degree corner neighbor linking.
 */
public class SandbagsBlock extends Block {

    public static final MapCodec<SandbagsBlock> CODEC = simpleCodec(SandbagsBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<SandbagShape> SHAPE = EnumProperty.create("shape", SandbagShape.class);

    private static final VoxelShape STRAIGHT_EW_SHAPE = Block.box(0.0D, 0.0D, 3.0D, 16.0D, 12.0D, 13.0D);
    private static final VoxelShape STRAIGHT_NS_SHAPE = Block.box(3.0D, 0.0D, 0.0D, 13.0D, 12.0D, 16.0D);

    // L-shaped 12px-tall corner collision boxes matching sandbags_corner.json rotations.
    private static final VoxelShape CORNER_ES_SHAPE = Shapes.or(
            Block.box(0.0D, 0.0D, 0.0D, 16.0D, 12.0D, 10.0D),
            Block.box(0.0D, 0.0D, 0.0D, 10.0D, 12.0D, 16.0D)
    );
    private static final VoxelShape CORNER_SW_SHAPE = Shapes.or(
            Block.box(6.0D, 0.0D, 0.0D, 16.0D, 12.0D, 16.0D),
            Block.box(0.0D, 0.0D, 0.0D, 16.0D, 12.0D, 10.0D)
    );
    private static final VoxelShape CORNER_WN_SHAPE = Shapes.or(
            Block.box(0.0D, 0.0D, 6.0D, 16.0D, 12.0D, 16.0D),
            Block.box(6.0D, 0.0D, 0.0D, 16.0D, 12.0D, 16.0D)
    );
    private static final VoxelShape CORNER_NE_SHAPE = Shapes.or(
            Block.box(0.0D, 0.0D, 0.0D, 10.0D, 12.0D, 16.0D),
            Block.box(0.0D, 0.0D, 6.0D, 16.0D, 12.0D, 16.0D)
    );

    public enum SandbagShape implements StringRepresentable {
        STRAIGHT,
        CORNER;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record ConnectionState(SandbagShape shape, Direction facing) {
    }

    public SandbagsBlock(BlockBehaviour.Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(SHAPE, SandbagShape.STRAIGHT));
    }

    public SandbagsBlock() {
        this(BlockBehaviour.Properties.of()
                .mapColor(MapColor.SAND)
                .strength(1.5F, 12.0F)
                .sound(SoundType.SAND)
                .noOcclusion());
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SHAPE);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Direction facing = state.getValue(FACING);
        if (state.getValue(SHAPE) == SandbagShape.CORNER) {
            return switch (facing) {
                case EAST -> CORNER_ES_SHAPE;
                case SOUTH -> CORNER_SW_SHAPE;
                case WEST -> CORNER_WN_SHAPE;
                default -> CORNER_NE_SHAPE;
            };
        }
        return (facing == Direction.EAST || facing == Direction.WEST) ? STRAIGHT_NS_SHAPE : STRAIGHT_EW_SHAPE;
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0F;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    private static boolean isSandbags(BlockState state) {
        return state.getBlock() instanceof SandbagsBlock;
    }

    /**
     * Resolves connected sandbag state at {@code pos} from its horizontal neighbors.
     */
    public static BlockState computeConnectedState(BlockGetter level, BlockPos pos, BlockState baseState) {
        return resolveConnectionState(
                baseState,
                isSandbags(level.getBlockState(pos.north())),
                isSandbags(level.getBlockState(pos.east())),
                isSandbags(level.getBlockState(pos.south())),
                isSandbags(level.getBlockState(pos.west()))
        );
    }

    public static BlockState resolveConnectionState(
            BlockState baseState,
            boolean north,
            boolean east,
            boolean south,
            boolean west
    ) {
        ConnectionState resolved = resolveShapeAndFacing(baseState.getValue(FACING), north, east, south, west);
        return baseState.setValue(SHAPE, resolved.shape()).setValue(FACING, resolved.facing());
    }

    public static final class ConnectionRules {
        private ConnectionRules() {
        }

        /**
         * Pure connection resolver (safe for headless tests without registry bootstrap).
         */
        public static ConnectionState resolveShapeAndFacing(
                Direction baseFacing,
                boolean north,
                boolean east,
                boolean south,
                boolean west
        ) {
            Direction fallback = (baseFacing != null && baseFacing.getAxis().isHorizontal()) ? baseFacing : Direction.NORTH;
            int count = (north ? 1 : 0) + (east ? 1 : 0) + (south ? 1 : 0) + (west ? 1 : 0);

            if (count == 0) {
                return new ConnectionState(SandbagShape.STRAIGHT, fallback);
            }
            if (count == 1) {
                return (north || south)
                        ? new ConnectionState(SandbagShape.STRAIGHT, Direction.EAST)
                        : new ConnectionState(SandbagShape.STRAIGHT, Direction.NORTH);
            }
            if (count == 2) {
                if (north && south) {
                    return new ConnectionState(SandbagShape.STRAIGHT, Direction.EAST);
                }
                if (east && west) {
                    return new ConnectionState(SandbagShape.STRAIGHT, Direction.NORTH);
                }
                if (north && east) {
                    return new ConnectionState(SandbagShape.CORNER, Direction.NORTH);
                }
                if (east && south) {
                    return new ConnectionState(SandbagShape.CORNER, Direction.EAST);
                }
                if (south && west) {
                    return new ConnectionState(SandbagShape.CORNER, Direction.SOUTH);
                }
                return new ConnectionState(SandbagShape.CORNER, Direction.WEST);
            }

            // 3 or 4 neighbors: keep straight aligned to current axis if both axes are connected.
            if (fallback.getAxis() == Direction.Axis.Z && east && west) {
                return new ConnectionState(SandbagShape.STRAIGHT, fallback);
            }
            if (fallback.getAxis() == Direction.Axis.X && north && south) {
                return new ConnectionState(SandbagShape.STRAIGHT, fallback);
            }
            return new ConnectionState(SandbagShape.STRAIGHT, (east && west) ? Direction.NORTH : Direction.EAST);
        }
    }

    public static ConnectionState resolveShapeAndFacing(
            Direction baseFacing,
            boolean north,
            boolean east,
            boolean south,
            boolean west
    ) {
        return ConnectionRules.resolveShapeAndFacing(baseFacing, north, east, south, west);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState base = this.defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        return resolveConnectionState(
                base,
                isSandbags(level.getBlockState(pos.north())),
                isSandbags(level.getBlockState(pos.east())),
                isSandbags(level.getBlockState(pos.south())),
                isSandbags(level.getBlockState(pos.west()))
        );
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
        if (!direction.getAxis().isHorizontal()) {
            return state;
        }
        boolean north = (direction == Direction.NORTH) ? isSandbags(neighborState) : isSandbags(level.getBlockState(pos.north()));
        boolean east = (direction == Direction.EAST) ? isSandbags(neighborState) : isSandbags(level.getBlockState(pos.east()));
        boolean south = (direction == Direction.SOUTH) ? isSandbags(neighborState) : isSandbags(level.getBlockState(pos.south()));
        boolean west = (direction == Direction.WEST) ? isSandbags(neighborState) : isSandbags(level.getBlockState(pos.west()));
        return resolveConnectionState(state, north, east, south, west);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        Direction facing = state.getValue(FACING);
        if (state.getValue(SHAPE) == SandbagShape.CORNER) {
            Direction d1 = mirror.mirror(facing);
            Direction d2 = mirror.mirror(facing.getClockWise());
            Direction newFacing = (d1.getClockWise() == d2) ? d1 : d2;
            return state.setValue(FACING, newFacing);
        }
        return state.rotate(mirror.getRotation(facing));
    }
}
