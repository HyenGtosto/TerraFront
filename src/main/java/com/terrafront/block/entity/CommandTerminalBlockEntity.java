package com.terrafront.block.entity;

import com.terrafront.block.CommandTerminalBlock;
import com.terrafront.block.CommandTerminalRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Master (NW) block entity for a formed 2x2 circular Command Terminal table.
 * Drives GeckoLib table rendering, live circular map screen projection, and server registry tracking.
 */
public class CommandTerminalBlockEntity extends BlockEntity implements GeoBlockEntity {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public CommandTerminalBlockEntity(BlockPos pos, BlockState blockState) {
        super(TerrafrontBlockEntities.COMMAND_TERMINAL.get(), pos, blockState);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level instanceof ServerLevel serverLevel
                && this.getBlockState().hasProperty(CommandTerminalBlock.PART)
                && this.getBlockState().getValue(CommandTerminalBlock.PART).isMaster()) {
            CommandTerminalRegistry.register(serverLevel, this.worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        if (this.level instanceof ServerLevel serverLevel) {
            CommandTerminalRegistry.unregister(serverLevel, this.worldPosition);
        }
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        if (this.level instanceof ServerLevel serverLevel) {
            CommandTerminalRegistry.unregister(serverLevel, this.worldPosition);
        }
        super.onChunkUnloaded();
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
