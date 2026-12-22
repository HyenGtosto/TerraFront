package com.warfront.client.events;

import com.warfront.Warfront;
import com.warfront.client.QuickRespawnClientState;
import com.warfront.client.gui.FriendlyMortarScreen;
import com.warfront.client.hud.ActiveMissionHudOverlay;
import com.warfront.client.renderer.FriendlyArtilleryShellRenderer;
import com.warfront.client.renderer.FriendlyMortarBlockRenderer;
import com.warfront.client.renderer.PillagerAssaultBoatRenderer;
import com.warfront.client.renderer.PillagerCommanderRenderer;
import com.warfront.client.renderer.PillagerEliteRenderer;
import com.warfront.client.renderer.PillagerMarksmanRenderer;
import com.warfront.client.renderer.PillagerPatrolBoatRenderer;
import com.warfront.client.renderer.PillagerScoutRenderer;
import com.warfront.client.renderer.PillagerWarriorRenderer;
import com.warfront.client.renderer.SmokeScreenRenderer;
import com.warfront.client.renderer.SupplyWagonCartRenderer;
import com.warfront.client.renderer.SupplyWagonExtensionRenderer;
import com.warfront.client.renderer.WarfrontGeoEntityRenderer;
import com.warfront.entity.ModEntities;
import com.warfront.menu.WarfrontMenus;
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

@Mod(value = Warfront.MOD_ID, dist = Dist.CLIENT)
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
        NeoForge.EVENT_BUS.addListener(com.warfront.client.events.CryoClientHandler::onMovementInputUpdate);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.events.CryoClientHandler::onInteractionKeyMappingTriggered);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.events.TurretControlClientHandler::onClientTick);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.events.TurretControlClientHandler::onInteractionKeyMappingTriggered);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.events.TurretControlClientHandler::onMovementInputUpdate);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.events.TurretControlClientHandler::onScreenOpening);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.stim.StimClientHandler::onClientTick);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.sound.MissionMusicManager::onClientTick);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.stim.StimClientHandler::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.renderer.BeaconSignalClientRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.renderer.MissionWayfinderClientRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.map.TerminalCameraController::onClientTick);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.map.TerminalCameraController::onComputeCameraAngles);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.map.TerminalCameraController::onComputeFov);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.map.TerminalCameraController::onRenderHand);
        NeoForge.EVENT_BUS.addListener(com.warfront.client.map.TerminalCameraController::onRenderGuiLayer);
        NeoForge.EVENT_BUS.addListener(RegionClientEvents::onScreenInitPost);
    }

    public static void registerClientReloadListeners(
            net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) rm -> {
            com.warfront.client.map.MapOverlayRenderer.clearTextureCache();
            com.warfront.client.model.IsolatedGeoModelCache.clear();
        });
    }

    public static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            net.minecraft.client.renderer.item.ItemProperties.register(
                    com.warfront.item.WarfrontItems.PILLAGER_JAVELIN.get(),
                    ResourceLocation.withDefaultNamespace("throwing"),
                    (stack, level, entity, seed) ->
                            entity != null && entity.isUsingItem() && entity.getUseItem() == stack ? 1.0F : 0.0F
            );
            com.warfront.sound.MortarAudioBridge.registerClientHooks(
                    com.warfront.client.sound.MortarTurnAudioManager::tick,
                    com.warfront.client.sound.MortarTurnAudioManager::onRemoved
            );
            com.warfront.block.CommandTerminalClientBridge.registerClientHooks(
                    com.warfront.client.map.TerminalCameraController::beginTransition
            );
        });
    }

    public static void onInteractionKeyMappingTriggered(
            net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) {
            return;
        }
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player != null && mc.player.getMainHandItem().getItem() instanceof com.warfront.item.PillagerJavelinItem) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    public static void onClientLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        ActiveMissionHudOverlay.clear();
        QuickRespawnClientState.clear();
    }

    public static void onClientLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ActiveMissionHudOverlay.clear();
        QuickRespawnClientState.clear();
        WarfrontGeoEntityRenderer.clearRenderCaches();
        com.warfront.client.map.MapTerrainTextureBuilder.closeTexture();
        com.warfront.client.map.ClientCommandMapCache.clear();
        com.warfront.client.map.TerminalCameraController.forceReset();
        com.warfront.client.stim.StimClientHandler.clear();
        com.warfront.client.renderer.BeaconSignalClientRenderer.clear();
        com.warfront.client.sound.MortarTurnAudioManager.clear();
        com.warfront.client.sound.MissionMusicManager.clear();
        com.warfront.client.events.TurretControlClientHandler.clear();
        com.warfront.client.model.IsolatedGeoModelCache.clear();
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
                        net.minecraft.network.chat.Component.translatable("gui.warfront.respawn.quick_nearby"),
                        btn -> {
                            btn.active = false;
                            net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                                    new com.warfront.network.RequestQuickRespawnPayload());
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
                ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "active_mission_hud"),
                ActiveMissionHudOverlay::render
        );
        event.registerAbove(
                VanillaGuiLayers.HOTBAR,
                ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "turret_gunner_hud"),
                com.warfront.client.hud.TurretGunnerHudOverlay::render
        );
    }

    public static void registerEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.PILLAGER_ELITE.get(), PillagerEliteRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_WARRIOR.get(), PillagerWarriorRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_SCOUT.get(), PillagerScoutRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_RIFLEMAN.get(), com.warfront.client.renderer.PillagerRiflemanRenderer::new);
        event.registerEntityRenderer(ModEntities.RIFLE_BULLET.get(), com.warfront.client.renderer.RifleBulletRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_MARKSMAN.get(), PillagerMarksmanRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_COMMANDER.get(), PillagerCommanderRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_ALCHEMIST.get(), com.warfront.client.renderer.PillagerAlchemistRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_CANNONEER.get(), com.warfront.client.renderer.PillagerCannoneerRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_RAPIDBOW.get(), com.warfront.client.renderer.PillagerRapidbowRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_IRONCLAD.get(), com.warfront.client.renderer.PillagerIroncladRenderer::new);
        event.registerEntityRenderer(ModEntities.CANNON_BOMB.get(), com.warfront.client.renderer.CannonBombRenderer::new);
        event.registerEntityRenderer(ModEntities.SUPPLY_WAGON_CART.get(), SupplyWagonCartRenderer::new);
        event.registerEntityRenderer(ModEntities.SUPPLY_WAGON_EXTENSION.get(), SupplyWagonExtensionRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_PATROL_BOAT.get(), PillagerPatrolBoatRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_ASSAULT_BOAT.get(), PillagerAssaultBoatRenderer::new);
        event.registerEntityRenderer(ModEntities.ARTILLERY_SHELL.get(), com.warfront.client.renderer.ArtilleryShellRenderer::new);
        event.registerEntityRenderer(ModEntities.FRIENDLY_ARTILLERY_SHELL.get(), FriendlyArtilleryShellRenderer::new);
        event.registerEntityRenderer(ModEntities.FRIENDLY_CLUSTER_BOMBLET.get(), com.warfront.client.renderer.FriendlyClusterBombletRenderer::new);
        event.registerEntityRenderer(ModEntities.SMOKE_SCREEN.get(), SmokeScreenRenderer::new);
        event.registerEntityRenderer(ModEntities.EMPLACEMENT_SEAT.get(), com.warfront.client.renderer.EmplacementSeatRenderer::new);
        event.registerEntityRenderer(ModEntities.BALLISTA_BOLT.get(), com.warfront.client.renderer.BallistaBoltRenderer::new);
        event.registerEntityRenderer(ModEntities.PILLAGER_LEGIONNAIRE.get(), com.warfront.client.renderer.PillagerLegionnaireRenderer::new);
        event.registerEntityRenderer(ModEntities.JAVELIN_PROJECTILE.get(), com.warfront.client.renderer.JavelinProjectileRenderer::new);
        event.registerBlockEntityRenderer(com.warfront.block.entity.WarfrontBlockEntities.MORTAR.get(), context -> new com.warfront.client.renderer.MortarBlockRenderer());
        event.registerBlockEntityRenderer(com.warfront.block.entity.WarfrontBlockEntities.PILLAGER_BALLISTA.get(), context -> new com.warfront.client.renderer.PillagerBallistaBlockRenderer());
        event.registerBlockEntityRenderer(com.warfront.block.entity.WarfrontBlockEntities.AMMO_RACK.get(), context -> new com.warfront.client.renderer.AmmoRackBlockRenderer());
        event.registerBlockEntityRenderer(com.warfront.block.entity.WarfrontBlockEntities.FRIENDLY_MORTAR.get(), context -> new FriendlyMortarBlockRenderer());
        event.registerBlockEntityRenderer(com.warfront.block.entity.WarfrontBlockEntities.FRIENDLY_BALLISTA.get(), context -> new com.warfront.client.renderer.FriendlyBallistaBlockRenderer());
        event.registerBlockEntityRenderer(com.warfront.block.entity.WarfrontBlockEntities.COMMAND_TERMINAL.get(), context -> new com.warfront.client.renderer.CommandTerminalBlockRenderer());
    }

    public static void registerParticleProviders(
            net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(
                com.warfront.particle.WarfrontParticles.CRYO_SNOW_CRYSTAL.get(),
                com.warfront.client.particle.CryoSnowCrystalParticle.Provider::new
        );
    }

    public static void registerMenuScreens(RegisterMenuScreensEvent event) {
        event.register(WarfrontMenus.FRIENDLY_MORTAR_MENU.get(), FriendlyMortarScreen::new);
        event.register(WarfrontMenus.FRIENDLY_BALLISTA_MENU.get(), com.warfront.client.gui.FriendlyBallistaScreen::new);
    }
}
