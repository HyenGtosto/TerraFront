package com.warfront.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.warfront.block.entity.CommandTerminalBlockEntity;
import com.warfront.client.map.ClientCommandMapCache;
import com.warfront.client.map.RegionMapCamera;
import com.warfront.client.map.RegionMapScreen;
import com.warfront.client.map.RegionMapState;
import com.warfront.client.map.TerminalCameraController;
import com.warfront.client.model.CommandTerminalModel;
import com.warfront.network.RegionMapPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

/**
 * Renders the formed 2x2 circular Command Terminal table centered over its 2x2 footprint
 * (master block is NW corner) plus a live fullbright circular map disc and pulsing war markers.
 */
public class CommandTerminalBlockRenderer extends GeoBlockRenderer<CommandTerminalBlockEntity> {
    private static final float SCREEN_Y = 13.06F / 16.0F;
    private static final float WAR_ICON_Y = 13.10F / 16.0F;
    private static final float DISC_RADIUS = 12.08F / 16.0F;
    private static final int DISC_SEGMENTS = 24;
    private static final double SYNC_REQUEST_DIST_SQ = 48.0D * 48.0D;

    private static final ResourceLocation WAR_ATTACK_TEX =
            ResourceLocation.fromNamespaceAndPath("warfront", "textures/gui/map/war_attack.png");
    private static final ResourceLocation WAR_DEFENSE_TEX =
            ResourceLocation.fromNamespaceAndPath("warfront", "textures/gui/map/war_defense.png");

    public CommandTerminalBlockRenderer() {
        super(new CommandTerminalModel());
    }

    @Override
    public boolean shouldRenderOffScreen(CommandTerminalBlockEntity blockEntity) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    @Override
    public void render(
            CommandTerminalBlockEntity animatable,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            int packedOverlay
    ) {
        // GeoBlockRenderer starts translated to (0.5, 0.0, 0.5); shift (+0.5, 0, +0.5) to center over 2x2 [0..2, 0..2].
        poseStack.pushPose();
        poseStack.translate(0.5D, 0.0D, 0.5D);
        super.render(animatable, partialTick, poseStack, bufferSource, packedLight, packedOverlay);
        poseStack.popPose();

        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            double cx = animatable.getBlockPos().getX() + 1.0D;
            double cy = animatable.getBlockPos().getY() + 0.5D;
            double cz = animatable.getBlockPos().getZ() + 1.0D;
            if (mc.player.distanceToSqr(cx, cy, cz) <= SYNC_REQUEST_DIST_SQ) {
                ClientCommandMapCache.requestBackgroundSyncIfNeeded();
            }
        }

        ResourceLocation mapTex = ClientCommandMapCache.getOrUploadTexture();
        RegionMapState state = ClientCommandMapCache.getState();
        if (mapTex == null || state == null || !state.hasIntel()) {
            return;
        }

        float uCenter = 0.5F;
        float vCenter = 0.5F;
        float halfUv = 0.5F;

        if (mc.screen instanceof RegionMapScreen screen
                && screen.isCommandTerminalMap()
                && TerminalCameraController.isViewingTerminal(animatable.getBlockPos())) {
            int diameter = Math.max(1, state.mapChunkDiameter());
            RegionMapCamera cam = screen.getCamera();
            uCenter = Mth.clamp((float) ((cam.getViewCenterX() - state.getOriginChunkX()) / diameter), 0.0F, 1.0F);
            vCenter = Mth.clamp((float) ((cam.getViewCenterZ() - state.getOriginChunkZ()) / diameter), 0.0F, 1.0F);
        }

        poseStack.pushPose();
        poseStack.translate(1.0D, 0.0D, 1.0D);
        Matrix4f mat = poseStack.last().pose();

        renderCircularMapDisc(bufferSource.getBuffer(RenderType.entityTranslucent(mapTex)), mat, uCenter, vCenter, halfUv);
        renderActiveWarMarkers(bufferSource, mat, state, uCenter, vCenter, halfUv, mc.level != null ? mc.level.getGameTime() : 0L, partialTick);

        poseStack.popPose();
    }

    private static void renderCircularMapDisc(
            VertexConsumer consumer,
            Matrix4f mat,
            float uCenter,
            float vCenter,
            float halfUv
    ) {
        for (int i = 0; i < DISC_SEGMENTS; i++) {
            float a0 = (float) (i * (Math.PI * 2.0D) / DISC_SEGMENTS);
            float a1 = (float) ((i + 1) * (Math.PI * 2.0D) / DISC_SEGMENTS);

            float cos0 = Mth.cos(a0);
            float sin0 = Mth.sin(a0);
            float cos1 = Mth.cos(a1);
            float sin1 = Mth.sin(a1);

            float x0 = cos0 * DISC_RADIUS;
            float z0 = sin0 * DISC_RADIUS;
            float x1 = cos1 * DISC_RADIUS;
            float z1 = sin1 * DISC_RADIUS;

            float u0 = Mth.clamp(uCenter + cos0 * halfUv, 0.0F, 1.0F);
            float v0 = Mth.clamp(vCenter + sin0 * halfUv, 0.0F, 1.0F);
            float u1 = Mth.clamp(uCenter + cos1 * halfUv, 0.0F, 1.0F);
            float v1 = Mth.clamp(vCenter + sin1 * halfUv, 0.0F, 1.0F);

            // Emit triangle as degenerate quad (vCenter -> p1 -> p0 -> vCenter) facing +Y
            emitDiscVertex(consumer, mat, 0.0F, SCREEN_Y, 0.0F, uCenter, vCenter);
            emitDiscVertex(consumer, mat, x1, SCREEN_Y, z1, u1, v1);
            emitDiscVertex(consumer, mat, x0, SCREEN_Y, z0, u0, v0);
            emitDiscVertex(consumer, mat, 0.0F, SCREEN_Y, 0.0F, uCenter, vCenter);
        }
    }

    private static void emitDiscVertex(VertexConsumer consumer, Matrix4f mat, float x, float y, float z, float u, float v) {
        consumer.addVertex(mat, x, y, z)
                .setColor(255, 255, 255, 255)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0F, 1.0F, 0.0F);
    }

    private static void renderActiveWarMarkers(
            MultiBufferSource bufferSource,
            Matrix4f mat,
            RegionMapState state,
            float uCenter,
            float vCenter,
            float halfUv,
            long gameTime,
            float partialTick
    ) {
        if (state.getActiveWars().isEmpty()) {
            return;
        }
        int diameter = Math.max(1, state.mapChunkDiameter());
        float pulse = 0.65F + 0.35F * Mth.sin((gameTime + partialTick) * 0.25F);
        float halfSize = 0.048F * (0.9F + 0.15F * pulse);
        int alpha = Math.clamp(Math.round(pulse * 255.0F), 90, 255);

        for (RegionMapPayload.ActiveWarData war : state.getActiveWars()) {
            float warChunkX = war.regionX() * 8.0F + 4.0F;
            float warChunkZ = war.regionZ() * 8.0F + 4.0F;
            float u = (warChunkX - state.getOriginChunkX()) / diameter;
            float v = (warChunkZ - state.getOriginChunkZ()) / diameter;

            float nx = (u - uCenter) / halfUv;
            float nz = (v - vCenter) / halfUv;
            if (nx * nx + nz * nz > 0.90F * 0.90F) {
                continue;
            }

            float lx = nx * DISC_RADIUS;
            float lz = nz * DISC_RADIUS;
            ResourceLocation iconTex = war.isDefense() ? WAR_DEFENSE_TEX : WAR_ATTACK_TEX;
            VertexConsumer consumer = bufferSource.getBuffer(RenderType.entityTranslucent(iconTex));

            emitWarVertex(consumer, mat, lx - halfSize, WAR_ICON_Y, lz - halfSize, 0.0F, 0.0F, alpha);
            emitWarVertex(consumer, mat, lx - halfSize, WAR_ICON_Y, lz + halfSize, 0.0F, 1.0F, alpha);
            emitWarVertex(consumer, mat, lx + halfSize, WAR_ICON_Y, lz + halfSize, 1.0F, 1.0F, alpha);
            emitWarVertex(consumer, mat, lx + halfSize, WAR_ICON_Y, lz - halfSize, 1.0F, 0.0F, alpha);
        }
    }

    private static void emitWarVertex(
            VertexConsumer consumer,
            Matrix4f mat,
            float x, float y, float z,
            float u, float v,
            int alpha
    ) {
        consumer.addVertex(mat, x, y, z)
                .setColor(255, 255, 255, alpha)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0F, 1.0F, 0.0F);
    }
}
