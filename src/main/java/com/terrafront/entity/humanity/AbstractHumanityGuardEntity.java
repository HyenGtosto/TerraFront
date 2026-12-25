package com.terrafront.entity.humanity;

import com.terrafront.entity.AlliedFactionHelper;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.event.entity.living.MobDespawnEvent;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Shared base class for friendly Humanity villager guards spawned by Watcher Towers and Patrol Barracks.
 */
public abstract class AbstractHumanityGuardEntity extends PathfinderMob implements GeoEntity {

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private UUID ownerFactionId = null;
    @Nullable
    private BlockPos homeCorePos = null;
    private int homeRegionX = 0;
    private int homeRegionZ = 0;
    @Nullable
    private BlockPos postPos = null;

    protected AbstractHumanityGuardEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.xpReward = 0;
    }

    public void initGuard(@Nullable UUID ownerFactionId, BlockPos corePos, int regionX, int regionZ, BlockPos postPos) {
        this.ownerFactionId = ownerFactionId;
        this.homeCorePos = corePos.immutable();
        this.homeRegionX = regionX;
        this.homeRegionZ = regionZ;
        this.postPos = postPos.immutable();
    }

    @Nullable
    public UUID getOwnerFactionId() {
        return ownerFactionId;
    }

    @Nullable
    public BlockPos getHomeCorePos() {
        return homeCorePos;
    }

    public int getHomeRegionX() {
        return homeRegionX;
    }

    public int getHomeRegionZ() {
        return homeRegionZ;
    }

    @Nullable
    public BlockPos getPostPos() {
        return postPos;
    }

    public boolean isHostileTarget(@Nullable LivingEntity candidate) {
        if (candidate == null || !candidate.isAlive() || candidate == this) {
            return false;
        }
        if (candidate instanceof AbstractHumanityGuardEntity) {
            return false;
        }
        if (candidate instanceof Player player) {
            if (player.isCreative() || player.isSpectator()) {
                return false;
            }
            if (this.level() instanceof ServerLevel sl && this.ownerFactionId != null) {
                PlayerFaction pf = PlayerFactionData.get(sl).getFactionByPlayer(player.getUUID());
                if (pf != null && this.ownerFactionId.equals(pf.getId())) {
                    return false;
                }
            }
            // Do not attack neutral players unprovoked
            return this.getLastHurtByMob() == player;
        }
        return (candidate instanceof Enemy) || AlliedFactionHelper.isPillager(candidate) || AlliedFactionHelper.isUndead(candidate);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean isAlliedTo(net.minecraft.world.entity.Entity other) {
        if (AlliedFactionHelper.isAllied(this, other)) {
            return true;
        }
        return super.isAlliedTo(other);
    }

    /**
     * Prevents despawning while any player is within 160m (avoids setPersistenceRequired bloat).
     */
    public static void onMobDespawn(MobDespawnEvent event) {
        if (!(event.getEntity() instanceof AbstractHumanityGuardEntity guard)) {
            return;
        }
        if (guard.level().getNearestPlayer(guard, 160.0D) != null) {
            event.setResult(MobDespawnEvent.Result.DENY);
        }
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (ownerFactionId != null) {
            tag.putUUID("owner_faction", ownerFactionId);
        }
        if (homeCorePos != null) {
            tag.putLong("home_core", homeCorePos.asLong());
        }
        tag.putInt("home_rx", homeRegionX);
        tag.putInt("home_rz", homeRegionZ);
        if (postPos != null) {
            tag.putLong("post_pos", postPos.asLong());
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        ownerFactionId = tag.hasUUID("owner_faction") ? tag.getUUID("owner_faction") : null;
        homeCorePos = tag.contains("home_core") ? BlockPos.of(tag.getLong("home_core")).immutable() : null;
        homeRegionX = tag.getInt("home_rx");
        homeRegionZ = tag.getInt("home_rz");
        postPos = tag.contains("post_pos") ? BlockPos.of(tag.getLong("post_pos")).immutable() : null;
    }
}
