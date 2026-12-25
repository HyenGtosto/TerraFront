package com.terrafront;

import com.mojang.logging.LogUtils;
import com.terrafront.block.TerrafrontBlocks;
import com.terrafront.claim.ClaimCoreEvents;
import com.terrafront.event.RegionTriggerEvents;
import com.terrafront.item.TerrafrontItems;
import com.terrafront.map.BiomeMapColorReloadListener;
import com.terrafront.network.TerrafrontPayloads;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(Terrafront.MOD_ID)
public final class Terrafront {
    public static final String MOD_ID = "terrafront";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Terrafront(IEventBus modEventBus, net.neoforged.fml.ModContainer modContainer) {
        modEventBus.addListener(TerrafrontPayloads::register);
        TerrafrontBlocks.BLOCKS.register(modEventBus);
        TerrafrontItems.ITEMS.register(modEventBus);
        TerrafrontBlocks.CREATIVE_MODE_TABS.register(modEventBus);
        com.terrafront.block.entity.TerrafrontBlockEntities.BLOCK_ENTITIES.register(modEventBus);
        com.terrafront.menu.TerrafrontMenus.MENUS.register(modEventBus);
        com.terrafront.entity.ModEntities.register(modEventBus);
        com.terrafront.effect.TerrafrontMobEffects.MOB_EFFECTS.register(modEventBus);
        com.terrafront.particle.TerrafrontParticles.PARTICLE_TYPES.register(modEventBus);
        com.terrafront.stim.TerrafrontAttachments.ATTACHMENT_TYPES.register(modEventBus);
        com.terrafront.sound.TerrafrontSounds.SOUND_EVENTS.register(modEventBus);
        NeoForge.EVENT_BUS.addListener(ClaimCoreEvents::onBlockPlaced);
        NeoForge.EVENT_BUS.addListener(com.terrafront.claim.PlayerClaimActivityTracker.placementListenerPriority(), com.terrafront.claim.PlayerClaimActivityTracker::onBlockPlaced);
        NeoForge.EVENT_BUS.addListener(com.terrafront.claim.PlayerClaimActivityTracker::onBlockBroken);
        NeoForge.EVENT_BUS.addListener(com.terrafront.claim.PlayerClaimActivityTracker::onEntityKilled);
        NeoForge.EVENT_BUS.addListener(com.terrafront.claim.PlayerClaimManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.claim.NaturalSpawnSuppressionHandler::onSpawnPositionCheck);
        NeoForge.EVENT_BUS.addListener(com.terrafront.stim.StimServerEvents::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.stim.StimServerEvents::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(com.terrafront.stim.StimServerEvents::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(com.terrafront.stim.StimServerEvents::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(com.terrafront.stim.StimServerEvents::onPlayerClone);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
                com.terrafront.faction.PlayerFactionData.get(player.serverLevel()).syncToPlayer(player);
                if (player.serverLevel().dimension() == net.minecraft.world.level.Level.OVERWORLD) {
                    com.terrafront.region.RegionData.get(player.serverLevel()).updateOwnerLocation(player);
                }
                com.terrafront.event.RegionTriggerEvents.syncPlayerHud(player.serverLevel(), player, true);
            }
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
                TerrafrontSessionLifecycle.onPlayerLoggedOut(player);
            }
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
                com.terrafront.map.MapViewType activeType = com.terrafront.network.RequestRegionMapPayload.getActiveSession(player);
                if (activeType != null) {
                    com.terrafront.network.RequestRegionMapPayload.sendSnapshot(player, activeType, false);
                }
                com.terrafront.event.RegionTriggerEvents.syncPlayerHud(player.serverLevel(), player, true);
            }
        });
        NeoForge.EVENT_BUS.addListener(BiomeMapColorReloadListener::register);
        NeoForge.EVENT_BUS.addListener(RegionTriggerEvents::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(RegionTriggerEvents::onEntityJoin);
        NeoForge.EVENT_BUS.addListener(RegionTriggerEvents::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.terrafront.region.base.BasePlacementManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.claim.PlayerConstructionTracker::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.region.base.PersistentBaseProtectionManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.event.MissionDeathEventHandler::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(com.terrafront.mission.QuickRespawnManager::onPlayerDeath);
        NeoForge.EVENT_BUS.addListener(com.terrafront.mission.QuickRespawnManager::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(com.terrafront.event.MissionBlockEventHandler::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(com.terrafront.event.MissionBlockEventHandler::onExplosionDetonate);
        NeoForge.EVENT_BUS.addListener(com.terrafront.event.MissionBlockEventHandler::onPistonPre);
        NeoForge.EVENT_BUS.addListener(com.terrafront.mission.site.snapshot.PendingSalvageManager::onContainerClose);
        NeoForge.EVENT_BUS.addListener(com.terrafront.ai.AIAttackManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.region.army.ArmyEncampmentManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.region.army.FieldArmyDirectorManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.region.army.FieldArmyDirectorManager::onMobDespawn);
        NeoForge.EVENT_BUS.addListener(com.terrafront.ai.GarrisonAlertManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.ai.WallBreakerDistressManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.mission.FieldBattleManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.mission.ActiveCampaignMissionManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.RoamingEntityTracker::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.MissionEntityTracker::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.mission.site.snapshot.MissionSiteSnapshotManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.AttackRoamerManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.AttackRoamerManager::onLivingChangeTarget);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.AttackRoamerManager::onMobDespawn);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.AttackRoamerManager::onEntityLeaveLevel);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.SubregionPatrolManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.SubregionPatrolManager::onLivingChangeTarget);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.SubregionPatrolManager::onMobDespawn);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.SubregionPatrolManager::onEntityLeaveLevel);
        NeoForge.EVENT_BUS.addListener(com.terrafront.region.base.hq.HQSquadPatrolManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.region.base.hq.HQSquadPatrolManager::onLivingChangeTarget);
        NeoForge.EVENT_BUS.addListener(com.terrafront.region.base.hq.HQSquadPatrolManager::onMobDespawn);
        NeoForge.EVENT_BUS.addListener(com.terrafront.region.base.hq.HQSquadPatrolManager::onEntityLeaveLevel);
        NeoForge.EVENT_BUS.addListener(com.terrafront.entity.humanity.AbstractHumanityGuardEntity::onMobDespawn);
        NeoForge.EVENT_BUS.addListener(com.terrafront.region.bridge.SubregionBridgeManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.spawn.WinterHazardHelper::onEntityTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.effect.CryoFreezeHandler::onEntityTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.effect.CryoFreezeHandler::onMobEffectExpired);
        NeoForge.EVENT_BUS.addListener(com.terrafront.effect.CryoFreezeHandler::onMobEffectRemoved);
        NeoForge.EVENT_BUS.addListener(com.terrafront.effect.CryoFreezeHandler::onLivingDeath);
        NeoForge.EVENT_BUS.addListener(com.terrafront.effect.CryoFreezeHandler::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.terrafront.effect.CryoFreezeHandler::onEntityJoinLevel);
        NeoForge.EVENT_BUS.addListener(com.terrafront.effect.CryoFreezeHandler::onLivingChangeTarget);
        NeoForge.EVENT_BUS.addListener(com.terrafront.entity.EmplacementSeatEntity::onEntityMount);
        NeoForge.EVENT_BUS.addListener(com.terrafront.entity.AlliedFactionHelper::onLivingChangeTarget);
        NeoForge.EVENT_BUS.addListener(com.terrafront.entity.AlliedFactionHelper::onProjectileImpact);
        NeoForge.EVENT_BUS.addListener(com.terrafront.entity.AlliedFactionHelper::onLivingIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.terrafront.entity.AlliedFactionHelper::onLivingKnockBack);
        com.terrafront.mission.biome.SupplyConvoyMissionHandler.registerCartCallbacks();
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.AttackEntityEvent event) -> {
            net.minecraft.world.entity.Entity target = event.getTarget();
            if (target instanceof com.terrafront.entity.pillager.PillagerLegionnaireEntity legionnaire) {
                legionnaire.recordPlayerAttackAttempt(event.getEntity());
            } else if (target instanceof com.terrafront.entity.part.LegionnaireShieldPart shieldPart) {
                shieldPart.getParent().recordPlayerAttackAttempt(event.getEntity());
            }
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.level.LevelEvent.Load event) -> {
            if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel serverLevel
                    && serverLevel.dimension() == net.minecraft.world.level.Level.OVERWORLD) {
                TerrafrontSessionLifecycle.onOverworldLoad();
            }
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.level.LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel serverLevel
                    && serverLevel.dimension() == net.minecraft.world.level.Level.OVERWORLD) {
                TerrafrontSessionLifecycle.onServerStoppingOrUnload();
            }
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStartedEvent event) -> {
            TerrafrontSessionLifecycle.onServerStarted();

            net.minecraft.server.level.ServerLevel overworld = event.getServer().overworld();
            if (overworld != null) {
                long startNs = System.nanoTime();
                com.terrafront.region.RegionData regionData = com.terrafront.region.RegionData.get(overworld);
                net.minecraft.world.level.ChunkPos ownerCenter = regionData.resolveOwnerCenterChunk(overworld);
                int centerRegionX = Math.floorDiv(ownerCenter.x, 8);
                int centerRegionZ = Math.floorDiv(ownerCenter.z, 8);
                int regionRadius = 12; // 25x25 regions (200x200 chunks) centered on world owner's last location

                // Pass 0: Parallel lock-free pre-bake of 4x4 quart biome & elevation tiles across the 25x25 strategic theatre
                com.terrafront.region.terrain.RegionBiomeCache.preBakeRegions(
                        overworld,
                        centerRegionX - regionRadius, centerRegionX + regionRadius,
                        centerRegionZ - regionRadius, centerRegionZ + regionRadius);

                // Pass 1: Pre-bake raw procedural region states and warm terrain classification
                for (int rx = centerRegionX - regionRadius; rx <= centerRegionX + regionRadius; rx++) {
                    for (int rz = centerRegionZ - regionRadius; rz <= centerRegionZ + regionRadius; rz++) {
                        regionData.getRawOrSavedRegionState(rx, rz);
                        com.terrafront.region.terrain.TerrainClassifier.getRegionTerrainName(overworld, rx, rz);
                    }
                }

                // Pass 2: Pre-bake full region states (validated base anchors & bordering boosts),
                // then initialize HQ armies strictly for terrain-validated BASE_TIER_2 regions.
                for (int rx = centerRegionX - regionRadius; rx <= centerRegionX + regionRadius; rx++) {
                    for (int rz = centerRegionZ - regionRadius; rz <= centerRegionZ + regionRadius; rz++) {
                        com.terrafront.region.RegionData.Region reg = regionData.regionAt(rx, rz);
                        if (reg.baseTier() == com.terrafront.region.BaseTier.BASE_TIER_2
                                && reg.owner() != null && reg.owner().isAI()) {
                            com.terrafront.region.RegionData.RegionState state = regionData.getSavedRegionState(rx, rz);
                            if (state != null) {
                                com.terrafront.region.army.ClusterArmyManager.ensureBaseTier2ArmyInitialized(overworld, regionData, rx, rz, state);
                            }
                        }
                    }
                }

                long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                LOGGER.info("[Terrafront] Pre-baked 25x25 region theatre (200x200 chunks) around owner chunk ({}, {}) in {} ms.",
                        ownerCenter.x, ownerCenter.z, elapsedMs);
            }
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppedEvent event) -> {
            TerrafrontSessionLifecycle.onServerStoppingOrUnload();
        });
    }
}
