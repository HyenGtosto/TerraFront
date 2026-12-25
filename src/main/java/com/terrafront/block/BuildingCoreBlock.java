package com.terrafront.block;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.terrafront.block.entity.BuildingCoreBlockEntity;
import com.terrafront.block.entity.TerrafrontBlockEntities;
import com.terrafront.claim.PlayerConstructionTracker;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Unbreakable underground Building Core block that previews a Create-style blueprint outline,
 * builds its native NBT structure starting at coreY + 1 on redstone signal, auto-repairs via
 * a 1-slot UI, and can only be removed cleanly via the UI Salvage button.
 */
public class BuildingCoreBlock extends Block implements EntityBlock {

    public static final MapCodec<BuildingCoreBlock> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    com.mojang.serialization.Codec.INT.fieldOf("core_type_ordinal")
                            .forGetter(b -> b.coreType.ordinal()),
                    propertiesCodec()
            ).apply(instance, (ord, props) -> new BuildingCoreBlock(BuildingCoreType.byOrdinal(ord), props)));

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    private final BuildingCoreType coreType;

    public BuildingCoreBlock(BuildingCoreType coreType, BlockBehaviour.Properties properties) {
        super(properties);
        this.coreType = coreType;
        registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.SOUTH));
    }

    public BuildingCoreBlock(BuildingCoreType coreType) {
        this(coreType, BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(-1.0F, 3600000.0F)
                .sound(SoundType.NETHERITE_BLOCK)
                .noLootTable());
    }

    public BuildingCoreType getCoreType() {
        return coreType;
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
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        return 0.0F;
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
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            if (level.getBlockEntity(pos) instanceof BuildingCoreBlockEntity coreBe) {
                coreBe.setCoreType(this.coreType);
                if (placer instanceof ServerPlayer player) {
                    PlayerFaction pf = PlayerFactionData.get(serverLevel).getFactionByPlayer(player.getUUID());
                    if (pf != null) {
                        coreBe.setOwnerFactionId(pf.getId());
                    }
                }
                coreBe.refreshBlueprintValidation(serverLevel);
                coreBe.setChanged();
                serverLevel.sendBlockUpdated(pos, state, state, Block.UPDATE_ALL);
            }
            PlayerConstructionTracker.getInstance().onBlockPlaced(serverLevel, pos, state);
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighborBlock, BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && level.hasNeighborSignal(pos)) {
            if (level.getBlockEntity(pos) instanceof BuildingCoreBlockEntity coreBe) {
                coreBe.tryStartBuilding(serverLevel);
            }
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hitResult) {
        return openCoreMenu(level, pos, player)
                ? ItemInteractionResult.sidedSuccess(level.isClientSide())
                : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        openCoreMenu(level, pos, player);
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    private boolean openCoreMenu(Level level, BlockPos pos, Player player) {
        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof BuildingCoreBlockEntity coreBe) {
            if (!coreBe.canPlayerAccess(serverPlayer)) {
                com.terrafront.util.TerrafrontMessages.sendActionBar(serverPlayer, "actionbar.terrafront.building_core.not_owner");
                return true;
            }
            serverPlayer.openMenu(coreBe, pos);
        }
        return true;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BuildingCoreBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != TerrafrontBlockEntities.BUILDING_CORE.get()) {
            return null;
        }
        return (lvl, pos, st, be) -> {
            if (be instanceof BuildingCoreBlockEntity coreBe && lvl instanceof ServerLevel serverLevel) {
                coreBe.serverTick(serverLevel);
            }
        };
    }
}
