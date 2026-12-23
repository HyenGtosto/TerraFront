package com.terrafront.client.network;

import com.terrafront.Terrafront;
import com.terrafront.client.QuickRespawnClientState;
import com.terrafront.client.faction.FactionClientState;
import com.terrafront.client.hud.ActiveMissionHudOverlay;
import com.terrafront.client.map.ClientRegionTerrainCache;
import com.terrafront.client.map.RegionMapScreen;
import com.terrafront.client.renderer.BeaconSignalClientRenderer;
import com.terrafront.network.ActiveMissionHudPayload;
import com.terrafront.network.RegionDetailsPayload;
import com.terrafront.network.RegionMapPayload;
import com.terrafront.network.SyncBeaconSignalsPayload;
import com.terrafront.network.SyncQuickRespawnPayload;
import com.terrafront.network.faction.FactionActionFeedbackPayload;
import com.terrafront.network.faction.SyncFactionDataPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Client-only payload handlers and S2C registration bridge.
 * Never loaded or referenced by dedicated server codepaths.
 */
public final class TerrafrontClientPayloadHandlers {

    private TerrafrontClientPayloadHandlers() {
    }

    public static void registerClientS2CPayloads(PayloadRegistrar registrar) {
        registrar.playToClient(RegionMapPayload.TYPE, RegionMapPayload.STREAM_CODEC,
                TerrafrontClientPayloadHandlers::handleRegionMap);
        registrar.playToClient(RegionDetailsPayload.TYPE, RegionDetailsPayload.STREAM_CODEC,
                TerrafrontClientPayloadHandlers::handleRegionDetails);
        registrar.playToClient(ActiveMissionHudPayload.TYPE, ActiveMissionHudPayload.STREAM_CODEC,
                TerrafrontClientPayloadHandlers::handleActiveMissionHud);
        registrar.playToClient(SyncQuickRespawnPayload.TYPE, SyncQuickRespawnPayload.STREAM_CODEC,
                TerrafrontClientPayloadHandlers::handleSyncQuickRespawn);
        registrar.playToClient(SyncBeaconSignalsPayload.TYPE, SyncBeaconSignalsPayload.STREAM_CODEC,
                TerrafrontClientPayloadHandlers::handleSyncBeaconSignals);
        registrar.playToClient(SyncFactionDataPayload.TYPE, SyncFactionDataPayload.STREAM_CODEC,
                TerrafrontClientPayloadHandlers::handleSyncFactionData);
        registrar.playToClient(FactionActionFeedbackPayload.TYPE, FactionActionFeedbackPayload.STREAM_CODEC,
                TerrafrontClientPayloadHandlers::handleFactionActionFeedback);
        registrar.playToClient(com.terrafront.network.stim.SyncStimStatePayload.TYPE,
                com.terrafront.network.stim.SyncStimStatePayload.STREAM_CODEC,
                TerrafrontClientPayloadHandlers::handleSyncStimState);
    }

    public static void handleRegionMap(RegionMapPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            ClientRegionTerrainCache.ingest(payload);
            if (payload.viewType() == com.terrafront.map.MapViewType.COMMAND) {
                com.terrafront.client.map.ClientCommandMapCache.updateFromPayload(payload);
            } else if (payload.viewType() == com.terrafront.map.MapViewType.SCOUT) {
                com.terrafront.client.map.ClientScoutMapCache.updateFromPayload(payload);
            }
            if (Minecraft.getInstance().screen instanceof RegionMapScreen screen) {
                if (screen.getViewType() != payload.viewType()) {
                    return;
                }
                screen.updateMapData(payload);
            } else if (payload.isExplicitRequest()) {
                if (payload.viewType() == com.terrafront.map.MapViewType.COMMAND
                        && !com.terrafront.client.map.TerminalCameraController.shouldAllowTerminalScreenOpen()) {
                    if (Minecraft.getInstance().getConnection() != null) {
                        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                                new com.terrafront.network.CloseMapSessionPayload());
                    }
                    return;
                }
                Minecraft.getInstance().setScreen(new RegionMapScreen(payload));
            }
        });
    }

    public static void handleRegionDetails(RegionDetailsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (Minecraft.getInstance().screen instanceof RegionMapScreen screen) {
                Terrafront.LOGGER.debug("Received details for region {}, {}", payload.identity().regionX(), payload.identity().regionZ());
                screen.selectRegion(payload);
            }
        });
    }

    public static void handleActiveMissionHud(ActiveMissionHudPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ActiveMissionHudOverlay.updateHud(payload));
    }

    public static void handleSyncQuickRespawn(SyncQuickRespawnPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> QuickRespawnClientState.setAvailable(payload.available()));
    }

    public static void handleSyncBeaconSignals(SyncBeaconSignalsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> BeaconSignalClientRenderer.updateActiveBeacons(payload.beacons()));
    }

    public static void handleSyncFactionData(SyncFactionDataPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> FactionClientState.get().updateFromPayload(payload));
    }

    public static void handleFactionActionFeedback(FactionActionFeedbackPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> FactionClientState.get().setFeedback(payload.success(), payload.message()));
    }

    public static void handleSyncStimState(com.terrafront.network.stim.SyncStimStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> com.terrafront.client.stim.StimClientState.update(
                payload.recentStimCount(),
                payload.decayTicksRemaining(),
                payload.overdoseLocked(),
                payload.doubleJumpCooldownTicks(),
                payload.dashCooldownTicks()
        ));
    }
}
