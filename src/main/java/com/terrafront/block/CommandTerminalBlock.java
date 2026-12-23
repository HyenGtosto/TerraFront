package com.terrafront.block;

import com.terrafront.block.entity.CommandTerminalBlockEntity;
import com.terrafront.map.MapViewType;
import com.terrafront.network.RequestRegionMapPayload;
import com.terrafront.util.TerrafrontMessages;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * 2x2 multiblock Command Terminal table.
 * Placing 4 unformed quarter modules in a 2x2 horizontal square assembles the circular table
 * with the NW block acting as master holding {@link CommandTerminalBlockEntity}.
 * Breaking any single block unforms the remaining 3 back into unformed quarter modules.
 */
public class CommandTerminalBlock extends Block implements EntityBlock {
    public static final EnumProperty<TerminalPart> PART = EnumProperty.create("part", TerminalPart.class);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape TABLE_SHAPE = Block.box(0.0D, 0.0D, 0.0D, 16.0D, 15.0D, 16.0D);
    private static final double SYNC_NOTIFY_RADIUS_SQ = 48.0D * 48.0D;

    public enum TerminalPart implements StringRepresentable {
        UNFORMED("unformed", 0, 0),
        NW("nw", 0, 0),
        NE("ne", 1, 0),
        SW("sw", 0, 1),
        SE("se", 1, 1);

        /**
         * Candidate master (NW) origin offsets checked when a module is placed.
         */
        public static final int[][] CANDIDATE_MASTER_OFFSETS = {
                {0, 0}, {-1, 0}, {0, -1}, {-1, -1}
        };

        private final String serializedName;
        private final int offsetX;
        private final int offsetZ;

        TerminalPart(String serializedName, int offsetX, int offsetZ) {
            this.serializedName = serializedName;
            this.offsetX = offsetX;
            this.offsetZ = offsetZ;
        }

        @Override
        public String getSerializedName() {
            return this.serializedName;
        }

        public boolean isFormed() {
            return this != UNFORMED;
        }

        public boolean isMaster() {
            return this == NW;
        }

        public int offsetX() {
            return this.offsetX;
        }

        public int offsetZ() {
            return this.offsetZ;
        }

        public BlockPos masterPos(BlockPos pos) {
            if (!isFormed()) {
                return pos;
            }
            return pos.offset(-this.offsetX, 0, -this.offsetZ);
        }

        public static TerminalPart forOffset(int dx, int dz) {
            if (dx == 0 && dz == 0) return NW;
            if (dx == 1 && dz == 0) return NE;
            if (dx == 0 && dz == 1) return SW;
            if (dx == 1 && dz == 1) return SE;
            throw new IllegalArgumentException("Invalid 2x2 terminal offset: (" + dx + ", " + dz + ")");
        }

        public static Direction unformedFacingForPart(TerminalPart part) {
            return switch (part) {
                case NE -> Direction.EAST;
                case SE -> Direction.SOUTH;
                case SW -> Direction.WEST;
                default -> Direction.NORTH;
            };
        }
    }

    public CommandTerminalBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(PART, TerminalPart.UNFORMED)
                .setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART, FACING);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(PART, TerminalPart.UNFORMED)
                .setValue(FACING, context.getHorizontalDirection().getOpposite());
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
    protected RenderShape getRenderShape(BlockState state) {
        return switch (state.getValue(PART)) {
            case UNFORMED -> RenderShape.MODEL;
            case NW -> RenderShape.ENTITYBLOCK_ANIMATED;
            case NE, SW, SE -> RenderShape.INVISIBLE;
        };
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART).isMaster() ? new CommandTerminalBlockEntity(pos, state) : null;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide() && !oldState.is(this) && state.getValue(PART) == TerminalPart.UNFORMED && level instanceof ServerLevel serverLevel) {
            tryFormMultiblock(serverLevel, pos);
        }
    }

    private void tryFormMultiblock(ServerLevel level, BlockPos placedPos) {
        for (int[] offset : TerminalPart.CANDIDATE_MASTER_OFFSETS) {
            BlockPos master = placedPos.offset(offset[0], 0, offset[1]);
            if (!canFormAt(level, master)) {
                continue;
            }
            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) {
                    BlockPos partPos = master.offset(dx, 0, dz);
                    BlockState partState = this.defaultBlockState()
                            .setValue(PART, TerminalPart.forOffset(dx, dz))
                            .setValue(FACING, Direction.NORTH);
                    level.setBlock(partPos, partState, Block.UPDATE_ALL);
                }
            }
            CommandTerminalRegistry.register(level, master);
            level.playSound(null, master.getX() + 1.0D, master.getY() + 0.5D, master.getZ() + 1.0D,
                    SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.9F, 0.85F);
            level.playSound(null, master.getX() + 1.0D, master.getY() + 0.5D, master.getZ() + 1.0D,
                    SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.45F, 1.35F);

            for (ServerPlayer player : level.players()) {
                double dx = player.getX() - (master.getX() + 1.0D);
                double dy = player.getY() - (master.getY() + 0.5D);
                double dz = player.getZ() - (master.getZ() + 1.0D);
                if (dx * dx + dy * dy + dz * dz <= SYNC_NOTIFY_RADIUS_SQ) {
                    RequestRegionMapPayload.sendBackgroundSnapshot(player, MapViewType.COMMAND);
                }
            }
            return;
        }
    }

    private boolean canFormAt(ServerLevel level, BlockPos master) {
        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                BlockPos checkPos = master.offset(dx, 0, dz);
                if (!level.isLoaded(checkPos)) {
                    return false;
                }
                BlockState checkState = level.getBlockState(checkPos);
                if (!checkState.is(this) || checkState.getValue(PART) != TerminalPart.UNFORMED) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && state.getValue(PART).isFormed()) {
            TerminalPart removedPart = state.getValue(PART);
            BlockPos master = removedPart.masterPos(pos);
            if (level instanceof ServerLevel serverLevel) {
                CommandTerminalRegistry.unregister(serverLevel, master);
            }
            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) {
                    BlockPos otherPos = master.offset(dx, 0, dz);
                    if (otherPos.equals(pos)) {
                        continue;
                    }
                    TerminalPart expectedPart = TerminalPart.forOffset(dx, dz);
                    BlockState otherState = level.getBlockState(otherPos);
                    if (otherState.is(this) && otherState.getValue(PART) == expectedPart) {
                        BlockState unformedState = this.defaultBlockState()
                                .setValue(PART, TerminalPart.UNFORMED)
                                .setValue(FACING, TerminalPart.unformedFacingForPart(expectedPart));
                        level.setBlock(otherPos, unformedState, Block.UPDATE_ALL);
                    }
                }
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        TerminalPart part = state.getValue(PART);
        if (!part.isFormed()) {
            if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
                TerrafrontMessages.sendActionBar(serverPlayer, "actionbar.terrafront.command_terminal.incomplete");
            }
            return InteractionResult.sidedSuccess(level.isClientSide());
        }
        BlockPos master = part.masterPos(pos);
        if (level.isClientSide()) {
            CommandTerminalClientBridge.notifyTerminalOpened(master);
        } else if (player instanceof ServerPlayer serverPlayer) {
            RequestRegionMapPayload.sendSnapshot(serverPlayer, MapViewType.COMMAND, true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
