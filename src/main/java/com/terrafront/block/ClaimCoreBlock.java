package com.terrafront.block;

import com.terrafront.block.entity.ClaimCoreBlockEntity;
import com.terrafront.block.entity.TerrafrontBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.Nullable;

/**
 * Self-destructing Claim Core block. Upon valid placement, claim ownership/core state is applied
 * immediately while this block plays its GeckoLib ground-merge animation and removes itself.
 */
public class ClaimCoreBlock extends Block implements EntityBlock {
    public ClaimCoreBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(-1.0F, 3600000.0F)
                .sound(SoundType.NETHERITE_BLOCK)
                .noOcclusion()
                .noLootTable());
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ClaimCoreBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != TerrafrontBlockEntities.CLAIM_CORE.get()) {
            return null;
        }
        return (lvl, pos, st, be) -> {
            if (be instanceof ClaimCoreBlockEntity coreBe) {
                coreBe.serverTick();
            }
        };
    }
}
