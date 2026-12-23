package com.terrafront.block.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.Animation;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * Drives the Claim Core's timed ground-merge animation and self-removal.
 * Persists {@code merge_ticks} so chunk unloads/restarts mid-merge still complete cleanly.
 */
public class ClaimCoreBlockEntity extends BlockEntity implements GeoBlockEntity {
    public static final int MERGE_DURATION_TICKS = 60;
    private static final RawAnimation MERGE_ANIM =
            RawAnimation.begin().then("merge", Animation.LoopType.HOLD_ON_LAST_FRAME);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int mergeTicksRemaining = MERGE_DURATION_TICKS;

    public ClaimCoreBlockEntity(BlockPos pos, BlockState state) {
        super(TerrafrontBlockEntities.CLAIM_CORE.get(), pos, state);
    }

    public int getMergeTicksRemaining() {
        return mergeTicksRemaining;
    }

    public void serverTick() {
        if (!(this.level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (this.mergeTicksRemaining % 4 == 0) {
            double cx = this.worldPosition.getX() + 0.5D;
            double cy = this.worldPosition.getY() + 0.35D;
            double cz = this.worldPosition.getZ() + 0.5D;
            serverLevel.sendParticles(ParticleTypes.END_ROD, cx, cy, cz, 2, 0.25D, 0.20D, 0.25D, 0.01D);
            serverLevel.sendParticles(ParticleTypes.PORTAL, cx, cy, cz, 4, 0.30D, 0.15D, 0.30D, 0.08D);
        }
        this.mergeTicksRemaining--;
        if (this.mergeTicksRemaining <= 0) {
            serverLevel.playSound(null, this.worldPosition, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.9F, 1.1F);
            serverLevel.sendParticles(ParticleTypes.END_ROD,
                    this.worldPosition.getX() + 0.5D,
                    this.worldPosition.getY() + 0.2D,
                    this.worldPosition.getZ() + 0.5D,
                    12, 0.35D, 0.1D, 0.35D, 0.04D);
            serverLevel.removeBlock(this.worldPosition, false);
            return;
        }
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("merge_ticks", this.mergeTicksRemaining);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.mergeTicksRemaining = tag.contains("merge_ticks")
                ? Math.max(1, tag.getInt("merge_ticks"))
                : MERGE_DURATION_TICKS;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "merge_controller", 0, state -> {
            state.setAnimation(MERGE_ANIM);
            return PlayState.CONTINUE;
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
