package com.terrafront.claim;

import com.terrafront.Terrafront;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;

/**
 * Suppresses natural hostile monster spawns across the full vertical column inside
 * {@link ClaimStage#FULL_CLAIM} player regions based on effective Resistance:
 * 20R -> 50% suppression, scaling linearly to 80R -> 100% suppression.
 * Leaves spawners, trial spawners, raids, structure spawns, and Terrafront mobs untouched.
 */
public final class NaturalSpawnSuppressionHandler {
    private NaturalSpawnSuppressionHandler() {
    }

    /**
     * Pure suppression probability curve:
     * 0R -> 0%, 20R -> 50%, 50R -> 75%, 80R+ -> 100%.
     */
    public static float calculateSuppressionChance(float effectiveResistance) {
        if (effectiveResistance >= 80.0F) {
            return 1.0F;
        }
        if (effectiveResistance >= 20.0F) {
            return 0.50F + ((effectiveResistance - 20.0F) / 60.0F) * 0.50F;
        }
        if (effectiveResistance > 0.0F) {
            return (effectiveResistance / 20.0F) * 0.50F;
        }
        return 0.0F;
    }

    public static void onSpawnPositionCheck(MobSpawnEvent.PositionCheck event) {
        if (event.getSpawnType() != MobSpawnType.NATURAL) {
            return;
        }
        ServerLevel level = event.getLevel().getLevel();
        if (level == null || level.dimension() != Level.OVERWORLD) {
            return;
        }
        Mob mob = event.getEntity();
        if (mob == null) {
            return;
        }
        boolean isHostile = mob.getType().getCategory() == MobCategory.MONSTER || mob instanceof Enemy;
        if (!isHostile) {
            return;
        }
        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        if (key != null && Terrafront.MOD_ID.equals(key.getNamespace())) {
            return;
        }

        int rx = Math.floorDiv((int) Math.floor(event.getX()), RegionData.REGION_SIZE_BLOCKS);
        int rz = Math.floorDiv((int) Math.floor(event.getZ()), RegionData.REGION_SIZE_BLOCKS);
        RegionData regions = RegionData.get(level);
        RegionData.RegionState state = regions.getSavedRegionState(rx, rz);
        if (state == null || state.owner() != Faction.HUMANITY || state.claimStage() != ClaimStage.FULL_CLAIM) {
            return;
        }

        float chance = calculateSuppressionChance(regions.calculateEffectiveResistance(rx, rz));
        if (chance >= 1.0F || level.getRandom().nextFloat() < chance) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
        }
    }
}
