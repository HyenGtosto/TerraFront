package com.terrafront.event;

import com.terrafront.mission.ActiveCampaignMissionManager;
import com.terrafront.mission.biome.MountainBeaconBastionMissionHandler;
import com.terrafront.region.SubRegionPos;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;

import java.util.Iterator;

/**
 * Event listener intercepting block break, explosion, and piston events to attribute
 * destruction of mission objective blocks and suppress invalid drops or bypasses.
 */
public final class MissionBlockEventHandler {

    private MissionBlockEventHandler() {
    }

    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }

        if (!(event.getPlayer() instanceof ServerPlayer player) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }

        if (level.dimension() != Level.OVERWORLD) {
            return;
        }

        BlockPos pos = event.getPos();
        BlockState state = event.getState();

        int chunkX = pos.getX() >> 4;
        int chunkZ = pos.getZ() >> 4;
        SubRegionPos subPos = SubRegionPos.fromChunk(chunkX, chunkZ);

        int rx = subPos.regionX();
        int rz = subPos.regionZ();
        int sx = subPos.subX();
        int sz = subPos.subZ();

        com.terrafront.region.base.PersistentBaseProtectionManager.markBasePotentiallyDamaged(rx, rz);
        if (state.is(Blocks.IRON_BARS)) {
            com.terrafront.region.base.hq.HQGatePortcullisController.onBlockBroken(level, pos);
        }

        // Player Building Core structures are strictly zero-drop (auto-patched by core)
        if (com.terrafront.claim.PlayerBuildingBlockTracker.isTrackedPlayerBuildingBlock(level, pos)) {
            event.setCanceled(true);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.levelEvent(null, 2001, pos, Block.getId(state));
            if (!player.isCreative()) {
                player.getMainHandItem().mineBlock(level, state, pos, player);
            }
            com.terrafront.claim.PlayerBuildingBlockTracker.get(level).untrackBlock(pos);
            return;
        }

        // Signal Beacon redstone cores must never drop actual redstone blocks
        if (state.is(Blocks.REDSTONE_BLOCK)
                && MountainBeaconBastionMissionHandler.isTrackedBeaconCore(level, rx, rz, sx, sz, pos)) {
            event.setCanceled(true);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.levelEvent(null, 2001, pos, Block.getId(state));
            if (!player.isCreative()) {
                player.getMainHandItem().mineBlock(level, state, pos, player);
            }
            ActiveCampaignMissionManager.onBlockBroken(level, rx, rz, sx, sz, pos, state, player);
            com.terrafront.mission.site.snapshot.PendingSalvageManager.onBlockBroken(level, pos, player);
            com.terrafront.claim.PlayerConstructionTracker.getInstance().onBlockBroken(level, pos, state);
            return;
        }

        if (ActiveCampaignMissionManager.hasActiveMission(rx, rz, sx, sz)) {
            ActiveCampaignMissionManager.onBlockBroken(level, rx, rz, sx, sz, pos, state, player);
        }

        // Pillager Mobile Field Army tactical structure neutralization
        com.terrafront.region.army.ArmyEncampmentManager.onBlockBroken(level, rx, rz, pos, state, player);

        // Post-war salvage tracking (Scenario 3)
        com.terrafront.mission.site.snapshot.PendingSalvageManager.onBlockBroken(level, pos, player);

        // Tracked player construction cleanup
        com.terrafront.claim.PlayerConstructionTracker.getInstance().onBlockBroken(level, pos, state);
    }

    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }

        if (level.dimension() != Level.OVERWORLD) {
            return;
        }

        com.terrafront.region.base.hq.HQGatePortcullisController.onBlocksDestroyed(level, event.getAffectedBlocks());
        com.terrafront.region.army.ArmyEncampmentManager.onExplosionDetonate(
                level, event.getExplosion().center(), event.getExplosion().radius(), event.getAffectedBlocks());

        Iterator<BlockPos> it = event.getAffectedBlocks().iterator();
        while (it.hasNext()) {
            BlockPos pos = it.next();
            int chunkX = pos.getX() >> 4;
            int chunkZ = pos.getZ() >> 4;
            SubRegionPos subPos = SubRegionPos.fromChunk(chunkX, chunkZ);

            int rx = subPos.regionX();
            int rz = subPos.regionZ();
            int sx = subPos.subX();
            int sz = subPos.subZ();

            com.terrafront.region.base.PersistentBaseProtectionManager.markBasePotentiallyDamaged(rx, rz);

            BlockState state = level.getBlockState(pos);
            if (com.terrafront.claim.PlayerBuildingBlockTracker.isTrackedPlayerBuildingBlock(level, pos)) {
                it.remove();
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                level.levelEvent(null, 2001, pos, Block.getId(state));
                com.terrafront.claim.PlayerBuildingBlockTracker.get(level).untrackBlock(pos);
                continue;
            }
            if (state.is(Blocks.REDSTONE_BLOCK)
                    && MountainBeaconBastionMissionHandler.isTrackedBeaconCore(level, rx, rz, sx, sz, pos)) {
                it.remove();
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                level.levelEvent(null, 2001, pos, Block.getId(state));
                ActiveCampaignMissionManager.onBlockBroken(level, rx, rz, sx, sz, pos, state, null);
                com.terrafront.mission.site.snapshot.PendingSalvageManager.onBlockBroken(level, pos, null);
                com.terrafront.claim.PlayerConstructionTracker.getInstance().onBlockBroken(level, pos, state);
                continue;
            }

            if (ActiveCampaignMissionManager.hasActiveMission(rx, rz, sx, sz)) {
                ActiveCampaignMissionManager.onBlockBroken(level, rx, rz, sx, sz, pos, state, null);
            }

            com.terrafront.mission.site.snapshot.PendingSalvageManager.onBlockBroken(level, pos, null);
            com.terrafront.claim.PlayerConstructionTracker.getInstance().onBlockBroken(level, pos, state);
        }
    }

    public static void onPistonPre(PistonEvent.Pre event) {
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (level.dimension() != Level.OVERWORLD) {
            return;
        }

        PistonStructureResolver resolver = event.getStructureHelper();
        if (resolver == null || !resolver.resolve()) {
            return;
        }

        for (BlockPos pos : resolver.getToPush()) {
            if (isTrackedBeaconRedstone(level, pos)) {
                event.setCanceled(true);
                return;
            }
        }
        for (BlockPos pos : resolver.getToDestroy()) {
            if (isTrackedBeaconRedstone(level, pos)) {
                event.setCanceled(true);
                return;
            }
        }
    }

    private static boolean isTrackedBeaconRedstone(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) {
            return false;
        }
        BlockState st = level.getBlockState(pos);
        if (st.getBlock() instanceof com.terrafront.block.BuildingCoreBlock
                || com.terrafront.claim.PlayerBuildingBlockTracker.isTrackedPlayerBuildingBlock(level, pos)) {
            return true;
        }
        if (!st.is(Blocks.REDSTONE_BLOCK)) {
            return false;
        }
        SubRegionPos subPos = SubRegionPos.fromChunk(pos.getX() >> 4, pos.getZ() >> 4);
        return MountainBeaconBastionMissionHandler.isTrackedBeaconCore(
                level, subPos.regionX(), subPos.regionZ(), subPos.subX(), subPos.subZ(), pos);
    }
}
