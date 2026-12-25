package com.terrafront.client.events;

import com.terrafront.Terrafront;
import com.terrafront.client.QuickRespawnClientState;
import com.terrafront.client.gui.FriendlyMortarScreen;
import com.terrafront.client.hud.ActiveMissionHudOverlay;
import com.terrafront.client.renderer.FriendlyArtilleryShellRenderer;
import com.terrafront.client.renderer.FriendlyMortarBlockRenderer;
import com.terrafront.client.renderer.PillagerAssaultBoatRenderer;
import com.terrafront.client.renderer.PillagerCommanderRenderer;
import com.terrafront.client.renderer.PillagerEliteRenderer;
import com.terrafront.client.renderer.PillagerMarksmanRenderer;
import com.terrafront.client.renderer.PillagerPatrolBoatRenderer;
import com.terrafront.client.renderer.PillagerScoutRenderer;
import com.terrafront.client.renderer.PillagerWarriorRenderer;
import com.terrafront.client.renderer.SmokeScreenRenderer;
import com.terrafront.client.renderer.SupplyWagonCartRenderer;
import com.terrafront.client.renderer.SupplyWagonExtensionRenderer;
import com.terrafront.client.renderer.TerrafrontGeoEntityRenderer;
import com.terrafront.entity.ModEntities;
import com.terrafront.menu.TerrafrontMenus;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = Terrafront.MOD_ID, dist = Dist.CLIENT)
public final class RegionClientEvents {

    public RegionClientEvents(IEventBus modEventBus) {
        modEventBus.addListener(RegionClientEvents::registerGuiLayers);
        modEventBus.addListener(RegionClientEvents::registerEntityRenderers);
        modEventBus.addListener(RegionClientEvents::registerMenuScreens);
        modEventBus.addListener(RegionClientEvents::onClientSetup);
        modEventBus.addListener(RegionClientEvents::registerClientReloadListeners);
        modEventBus.addListener(RegionClientEvents::registerParticleProviders);
        NeoForge.EVENT_BUS.addListener(RegionClientEvents::onClientLoggingIn);
        NeoForge.EVENT_BUS.addListener(RegionClientEvents::onClientLoggingOut);
        NeoForge.EVENT_BUS.addListener(RegionClientEvents::onInteractionKeyMappingTriggered);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.events.CryoClientHandler::onMovementInputUpdate);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.events.CryoClientHandler::onInteractionKeyMappingTriggered);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.events.TurretControlClientHandler::onClientTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.events.TurretControlClientHandler::onInteractionKeyMappingTriggered);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.events.TurretControlClientHandler::onMovementInputUpdate);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.events.TurretControlClientHandler::onScreenOpening);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.stim.StimClientHandler::onClientTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.sound.MissionMusicManager::onClientTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.stim.StimClientHandler::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.renderer.BeaconSignalClientRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.renderer.MissionWayfinderClientRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.map.TerminalCameraController::onClientTick);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.map.TerminalCameraController::onMovementInputUpdate);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.map.TerminalCameraController::onComputeCameraAngles);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.map.TerminalCameraController::onComputeFov);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.map.TerminalCameraController::onRenderHand);
        NeoForge.EVENT_BUS.addListener(com.terrafront.client.map.TerminalCameraController::onRenderGuiLayer);
        NeoForge.EVENT_BUS.addListener(RegionClientEvents::onScreenInitPost);
    }

    public static void registerClientReloadListeners(
            net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) rm -> {
            com.terrafront.client.map.MapOverlayRenderer.clearTextureCache();
            com.terrafront.client.model.IsolatedGeoModelCache.clear();
        });
    }

    public static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            net.minecraft.client.renderer.item.ItemProperties.register(
                    com.terrafront.item.TerrafrontItems.PILLAGER_JAVELIN.get(),
                    ResourceLocation.withDefaultNamespace("throwing"),
                    (stack, level, entity, seed) ->
                            entity != null && entity.isUsingItem() && entity.getUseItem() == stack ? 1.0F : 0.0F
            );
            com.terrafront.sound.MortarAudioBridge.registerClientHooks(
                    com.terrafront.client.sound.MortarTurnAudioManager::tick,
                    com.terrafront.client.sound.MortarTurnAudioManager::onRemoved
            );
            com.terrafront.block.CommandTerminalClientBridge.registerClientHooks(
                    com.terrafront.client.map.TerminalCameraController::beginTransition
            );
        });
    }

    public static void onInteractionKeyMappingTriggered(
            net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) {
            return;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player != null && mc.player.getMainHandItem().getItem() instanceof com.terrafront.item.PillagerJavelinItem) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    public static void onClientLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        ActiveMissionHudOverlay.clear();
        QuickRespawnClientState.clear();
        com.terrafront.client.map.ClientScoutMapCache.clear();
        com.terrafront.client.map.HandheldTerminalAnimator.clear();
    }

    public static void onClientLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ActiveMissionHudOverlay.clear();
        QuickRespawnClientState.clear();
        TerrafrontGeoEntityRenderer.clearRenderCaches();
        com.terrafront.client.map.MapTerrainTextureBuilder.closeTexture();
        com.terrafront.client.map.ClientCommandMapCache.clear();
        com.terrafront.client.map.ClientScoutMapCache.clear();
        com.terrafront.client.map.HandheldTerminalAnimator.clear();
        com.terrafront.client.map.TerminalCameraController.forceReset();
        com.terrafront.client.stim.StimClientHandler.clear();
        com.terrafront.client.renderer.BeaconSignalClientRenderer.clear();
        com.terrafront.client.sound.MortarTurnAudioManager.clear();
        com.terrafront.client.sound.MissionMusicManager.clear();
        com.terrafront.client.events.TurretControlClientHandler.clear();
        com.terrafront.client.model.IsolatedGeoModelCache.clear();
    }

    public static void onScreenInitPost(net.neoforged.neoforge.client.event.ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof net.minecraft.client.gui.screens.DeathScreen deathScreen)) {
            return;
        }
        if (!QuickRespawnClientState.isAvailable()) {
            return;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.level != null && mc.level.getLevelData().isHardcore()) {
            return;
        }

        int btnX = deathScreen.width / 2 - 100;
        int btnY = deathScreen.height / 4 + 120;
        net.minecraft.client.gui.components.Button quickRespawnBtn =
                net.minecraft.client.gui.components.Button.builder(
                        net.minecraft.network.chat.Component.translatable("gui.terrafront.respawn.quick_nearby"),
                        btn -> {
                            btn.active = false;
                            net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                                    new com.terrafront.network.RequestQuickRespawnPayload());
                            if (mc.player != null) {
                                mc.player.respawn();
                            }
                        })
                        .bounds(btnX, btnY, 200, 20)
                        .build();
        event.addListener(quickRespawnBtn);
    }

    public static void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(
                VanillaGuiLayers.CHAT,
                ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "active_mission_hud"),
                ActiveMissionHudOverlay::render
        );
        event.registerAbove(
                VanillaGuiLayers.HOTBAR,
                ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "turret_gunner_hud"),
                com.terrafront.client.hud.TurretGunnerHudOverlay::render
        );
        event.registerAbove(
                VanillaGuiLayers.HOTBAR,
                ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "handheld_terminal_close"),
                com.terrafront.client.map.HandheldTerminalAnimator::renderClosingOverlay
        );
    }

    public static void registerEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.PILLAGER_ELITE.get(), PillagerEliteRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_WARRIOR.get(), PillagerWarriorRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_SCOUT.get(), PillagerScoutRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_RIFLEMAN.get(), com.terrafront.client.renderer.PillagerRiflemanRenderer::new);
        event.registerEntityRenderer(ModEntities.RIFLE_BULLET.get(), com.terrafront.client.renderer.RifleBulletRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_MARKSMAN.get(), PillagerMarksmanRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_COMMANDER.get(), PillagerCommanderRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_ALCHEMIST.get(), com.terrafront.client.renderer.PillagerAlchemistRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_CANNONEER.get(), com.terrafront.client.renderer.PillagerCannoneerRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_RAPIDBOW.get(), com.terrafront.client.renderer.PillagerRapidbowRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_IRONCLAD.get(), com.terrafront.client.renderer.PillagerIroncladRenderer::new);
        event.registerEntityRenderer(ModEntities.CANNON_BOMB.get(), com.terrafront.client.renderer.CannonBombRenderer::new);
        event.registerEntityRenderer(ModEntities.SUPPLY_WAGON_CART.get(), SupplyWagonCartRenderer::new);
        event.registerEntityRenderer(ModEntities.SUPPLY_WAGON_EXTENSION.get(), SupplyWagonExtensionRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_PATROL_BOAT.get(), PillagerPatrolBoatRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_ASSAULT_BOAT.get(), PillagerAssaultBoatRenderer::new);
        event.registerEntityRenderer(ModEntities.ARTILLERY_SHELL.get(), com.terrafront.client.renderer.ArtilleryShellRenderer::new);
        event.registerEntityRenderer(ModEntities.FRIENDLY_ARTILLERY_SHELL.get(), FriendlyArtilleryShellRenderer::new);
        event.registerEntityRenderer(ModEntities.FRIENDLY_CLUSTER_BOMBLET.get(), com.terrafront.client.renderer.FriendlyClusterBombletRenderer::new);
        event.registerEntityRenderer(ModEntities.SMOKE_SCREEN.get(), SmokeScreenRenderer::new);
        event.registerEntityRenderer(ModEntities.EMPLACEMENT_SEAT.get(), com.terrafront.client.renderer.EmplacementSeatRenderer::new);
        event.registerEntityRenderer(ModEntities.BALLISTA_BOLT.get(), com.terrafront.client.renderer.BallistaBoltRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_LEGIONNAIRE.get(), com.terrafront.client.renderer.PillagerLegionnaireRenderer::new);
        event.registerEntityRenderer(ModEntities.JAVELIN_PROJECTILE.get(), com.terrafront.client.renderer.JavelinProjectileRenderer::new);
        event.registerEntityRenderer(ModEntities.VILLAGER_SPOTTER.get(), com.terrafront.client.renderer.VillagerSpotterRenderer::new);
        event.registerEntityRenderer(ModEntities.VILLAGER_WARRIOR.get(), com.terrafront.client.renderer.VillagerWarriorRenderer::new);
        event.registerEntityRenderer(ModEntities.VILLAGER_MARKSMAN.get(), com.terrafront.client.renderer.VillagerMarksmanRenderer::new);
        event.registerEntityRenderer(ModEntities.SPOTTER_SPECTRAL_ARROW.get(), net.minecraft.client.renderer.entity.SpectralArrowRenderer::new);
        event.registerBlockEntityRenderer(com.terrafront.block.entity.TerrafrontBlockEntities.MORTAR.get(), context -> new com.terrafront.client.renderer.MortarBlockRenderer());
        event.registerBlockEntityRenderer(com.terrafront.block.entity.TerrafrontBlockEntities.PILLAGER_BALLISTA.get(), context -> new com.terrafront.client.renderer.PillagerBallistaBlockRenderer());
        event.registerBlockEntityRenderer(com.terrafront.block.entity.TerrafrontBlockEntities.AMMO_RACK.get(), context -> new com.terrafront.client.renderer.AmmoRackBlockRenderer());
        event.registerBlockEntityRenderer(com.terrafront.block.entity.TerrafrontBlockEntities.FRIENDLY_MORTAR.get(), context -> new FriendlyMortarBlockRenderer());
        event.registerBlockEntityRenderer(com.terrafront.block.entity.TerrafrontBlockEntities.FRIENDLY_BALLISTA.get(), context -> new com.terrafront.client.renderer.FriendlyBallistaBlockRenderer());
        event.registerBlockEntityRenderer(com.terrafront.block.entity.TerrafrontBlockEntities.COMMAND_TERMINAL.get(), context -> new com.terrafront.client.renderer.CommandTerminalBlockRenderer());
        event.registerBlockEntityRenderer(com.terrafront.block.entity.TerrafrontBlockEntities.CLAIM_CORE.get(), context -> new com.terrafront.client.renderer.ClaimCoreBlockRenderer());
        event.registerBlockEntityRenderer(com.terrafront.block.entity.TerrafrontBlockEntities.BUILDING_CORE.get(), com.terrafront.client.renderer.BuildingCoreOutlineRenderer::new);
    }

    public static void registerParticleProviders(
            net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(
                com.terrafront.particle.TerrafrontParticles.CRYO_SNOW_CRYSTAL.get(),
                com.terrafront.client.particle.CryoSnowCrystalParticle.Provider::new
        );
    }

    public static void registerMenuScreens(RegisterMenuScreensEvent event) {
        event.register(TerrafrontMenus.FRIENDLY_MORTAR_MENU.get(), FriendlyMortarScreen::new);
        event.register(TerrafrontMenus.FRIENDLY_BALLISTA_MENU.get(), com.terrafront.client.gui.FriendlyBallistaScreen::new);
        event.register(TerrafrontMenus.BUILDING_CORE_MENU.get(), com.terrafront.client.gui.BuildingCoreScreen::new);
    }
}
