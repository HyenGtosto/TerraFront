package com.terrafront.network;

import com.terrafront.Terrafront;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class TerrafrontPayloads {
    private TerrafrontPayloads() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(RequestRegionMapPayload.TYPE, RequestRegionMapPayload.STREAM_CODEC,
                RequestRegionMapPayload::handle);
        registrar.playToServer(RequestRegionDetailsPayload.TYPE, RequestRegionDetailsPayload.STREAM_CODEC,
                RequestRegionDetailsPayload::handle);
        registrar.playToServer(LaunchAttackPayload.TYPE, LaunchAttackPayload.STREAM_CODEC,
                LaunchAttackPayload::handle);
        registrar.playToServer(CollapseRegionPayload.TYPE, CollapseRegionPayload.STREAM_CODEC,
                CollapseRegionPayload::handle);
        registrar.playToServer(AbandonClaimPayload.TYPE, AbandonClaimPayload.STREAM_CODEC,
                AbandonClaimPayload::handle);
        registrar.playToServer(CloseMapSessionPayload.TYPE, CloseMapSessionPayload.STREAM_CODEC,
                CloseMapSessionPayload::handle);
        registrar.playToServer(RequestQuickRespawnPayload.TYPE, RequestQuickRespawnPayload.STREAM_CODEC,
                RequestQuickRespawnPayload::handle);

        // Faction Payloads (C2S)
        registrar.playToServer(com.terrafront.network.faction.CreateFactionPayload.TYPE, com.terrafront.network.faction.CreateFactionPayload.STREAM_CODEC,
                com.terrafront.network.faction.CreateFactionPayload::handle);
        registrar.playToServer(com.terrafront.network.faction.JoinFactionRequestPayload.TYPE, com.terrafront.network.faction.JoinFactionRequestPayload.STREAM_CODEC,
                com.terrafront.network.faction.JoinFactionRequestPayload::handle);
        registrar.playToServer(com.terrafront.network.faction.AcceptJoinRequestPayload.TYPE, com.terrafront.network.faction.AcceptJoinRequestPayload.STREAM_CODEC,
                com.terrafront.network.faction.AcceptJoinRequestPayload::handle);
        registrar.playToServer(com.terrafront.network.faction.InvitePlayerPayload.TYPE, com.terrafront.network.faction.InvitePlayerPayload.STREAM_CODEC,
                com.terrafront.network.faction.InvitePlayerPayload::handle);
        registrar.playToServer(com.terrafront.network.faction.KickPlayerPayload.TYPE, com.terrafront.network.faction.KickPlayerPayload.STREAM_CODEC,
                com.terrafront.network.faction.KickPlayerPayload::handle);
        registrar.playToServer(com.terrafront.network.faction.LeaveFactionPayload.TYPE, com.terrafront.network.faction.LeaveFactionPayload.STREAM_CODEC,
                com.terrafront.network.faction.LeaveFactionPayload::handle);
        registrar.playToServer(com.terrafront.network.faction.DisbandFactionPayload.TYPE, com.terrafront.network.faction.DisbandFactionPayload.STREAM_CODEC,
                com.terrafront.network.faction.DisbandFactionPayload::handle);
        registrar.playToServer(com.terrafront.network.faction.UpdateFactionSettingsPayload.TYPE, com.terrafront.network.faction.UpdateFactionSettingsPayload.STREAM_CODEC,
                com.terrafront.network.faction.UpdateFactionSettingsPayload::handle);
        registrar.playToServer(com.terrafront.network.faction.SendFactionChatPayload.TYPE, com.terrafront.network.faction.SendFactionChatPayload.STREAM_CODEC,
                com.terrafront.network.faction.SendFactionChatPayload::handle);
        registrar.playToServer(com.terrafront.network.faction.RequestFactionDataPayload.TYPE, com.terrafront.network.faction.RequestFactionDataPayload.STREAM_CODEC,
                com.terrafront.network.faction.RequestFactionDataPayload::handle);

        // S2C Payloads with client-only handlers isolated behind Dist check
        if (FMLEnvironment.dist.isClient()) {
            com.terrafront.client.network.TerrafrontClientPayloadHandlers.registerClientS2CPayloads(registrar);
        } else {
            registerDedicatedServerS2CPayloads(registrar);
        }

        // Stim C2S Payload
        registrar.playToServer(com.terrafront.network.stim.TriggerStimMobilityPayload.TYPE, com.terrafront.network.stim.TriggerStimMobilityPayload.STREAM_CODEC,
                com.terrafront.network.stim.TriggerStimMobilityPayload::handle);

        // Manual Turret Control C2S Payloads
        registrar.playToServer(TurretManualAimPayload.TYPE, TurretManualAimPayload.STREAM_CODEC,
                TurretManualAimPayload::handle);
        registrar.playToServer(TurretManualFirePayload.TYPE, TurretManualFirePayload.STREAM_CODEC,
                TurretManualFirePayload::handle);
        registrar.playToServer(OpenMountedTurretMenuPayload.TYPE, OpenMountedTurretMenuPayload.STREAM_CODEC,
                OpenMountedTurretMenuPayload::handle);
        registrar.playToServer(SalvageBuildingCorePayload.TYPE, SalvageBuildingCorePayload.STREAM_CODEC,
                SalvageBuildingCorePayload::handle);
    }

    private static void registerDedicatedServerS2CPayloads(PayloadRegistrar registrar) {
        registrar.playToClient(RegionMapPayload.TYPE, RegionMapPayload.STREAM_CODEC, (payload, context) -> {});
        registrar.playToClient(RegionDetailsPayload.TYPE, RegionDetailsPayload.STREAM_CODEC, (payload, context) -> {});
        registrar.playToClient(ActiveMissionHudPayload.TYPE, ActiveMissionHudPayload.STREAM_CODEC, (payload, context) -> {});
        registrar.playToClient(SyncQuickRespawnPayload.TYPE, SyncQuickRespawnPayload.STREAM_CODEC, (payload, context) -> {});
        registrar.playToClient(SyncBeaconSignalsPayload.TYPE, SyncBeaconSignalsPayload.STREAM_CODEC, (payload, context) -> {});
        registrar.playToClient(com.terrafront.network.faction.SyncFactionDataPayload.TYPE,
                com.terrafront.network.faction.SyncFactionDataPayload.STREAM_CODEC, (payload, context) -> {});
        registrar.playToClient(com.terrafront.network.faction.FactionActionFeedbackPayload.TYPE,
                com.terrafront.network.faction.FactionActionFeedbackPayload.STREAM_CODEC, (payload, context) -> {});
        registrar.playToClient(com.terrafront.network.stim.SyncStimStatePayload.TYPE,
                com.terrafront.network.stim.SyncStimStatePayload.STREAM_CODEC, (payload, context) -> {});
    }
}
