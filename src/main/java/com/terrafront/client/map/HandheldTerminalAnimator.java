package com.terrafront.client.map;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.terrafront.client.model.MapTerminalItemModel;
import com.terrafront.client.renderer.MapTerminalItemRenderer;
import com.terrafront.item.TerrafrontItems;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.opengl.GL11;

/**
 * Animates the 3D handheld {@code map_terminal_handheld} flying smoothly from the active hand
 * to screen center, extending 1:1 to 16:9 ({@code easeOutBack}), pressing physical top-bezel
 * buttons, and retracting back to hand on close.
 */
public final class HandheldTerminalAnimator {
    public enum TabButton {
        MAP,
        INTEL,
        FACTION
    }

    private static final long FLY_MS = 280L;
    private static final long EXTEND_START_MS = 210L;
    private static final long EXTEND_MS = 500L;
    private static final float UI_READY_THRESHOLD = 0.72F;

    private static final long RETRACT_MS = 380L;
    private static final long FLY_BACK_START_MS = 220L;
    private static final long FLY_BACK_MS = 260L;
    private static final long CLOSE_TOTAL_MS = FLY_BACK_START_MS + FLY_BACK_MS;
    private static final float CLOSE_RESTORE_SCREEN_THRESHOLD = 0.45F;

    private static final long BUTTON_PRESS_DOWN_MS = 125L;
    private static final long BUTTON_PRESS_TOTAL_MS = 333L;

    private static final float HAND_SCALE = 0.42F;

    private static InteractionHand activeHand = InteractionHand.MAIN_HAND;
    private static boolean closing = false;
    private static long closeStartMs = 0L;
    private static final long[] buttonPressStartMs = new long[3];

    private static ItemStack renderStack;
    private static MapTerminalItemRenderer itemRenderer;

    private HandheldTerminalAnimator() {
    }

    public static void notifyHandUsed(InteractionHand hand) {
        activeHand = hand != null ? hand : InteractionHand.MAIN_HAND;
        closing = false;
    }

    public static void triggerButtonPress(TabButton button) {
        if (button != null) {
            buttonPressStartMs[button.ordinal()] = System.currentTimeMillis();
        }
    }

    public static float getButtonPressProgress(TabButton button) {
        if (button == null) {
            return 0.0F;
        }
        return computeButtonPressFactor(button, System.currentTimeMillis());
    }

    public static void beginClose() {
        closing = true;
        closeStartMs = System.currentTimeMillis();
    }

    public static boolean shouldHideFirstPersonHand() {
        Minecraft mc = Minecraft.getInstance();
        return closing || (mc.screen instanceof RegionMapScreen screen && screen.isHandheldTerminalMode());
    }

    public static void clear() {
        closing = false;
        closeStartMs = 0L;
        activeHand = InteractionHand.MAIN_HAND;
        buttonPressStartMs[0] = 0L;
        buttonPressStartMs[1] = 0L;
        buttonPressStartMs[2] = 0L;
    }

    /**
     * Renders the open/opening handheld terminal model inside {@link RegionMapScreen}.
     *
     * @return {@code true} once extended far enough for the 16:9 interactive UI to appear.
     */
    public static boolean renderOpen(GuiGraphics graphics, int width, int height, long openStartMs) {
        closing = false;
        long now = System.currentTimeMillis();
        long elapsed = Math.max(0L, now - openStartMs);
        float flyT = Mth.clamp(elapsed / (float) FLY_MS, 0.0F, 1.0F);
        float flyFactor = easeOutCubic(flyT);

        float extendT = Mth.clamp((elapsed - EXTEND_START_MS) / (float) EXTEND_MS, 0.0F, 1.0F);
        float extendFactor = extendT <= 0.0F ? 0.0F : easeOutBack(extendT);
        boolean uiReady = extendFactor >= UI_READY_THRESHOLD;

        HandheldTerminalLayout.Layout layout = HandheldTerminalLayout.computeLayout(width, height);
        renderModel(graphics, layout, width, height, flyFactor, extendFactor, uiReady, now);
        return uiReady;
    }

    /**
     * GUI layer callback that renders the terminal retracting and flying back to hand after screen close.
     */
    public static void renderClosingOverlay(GuiGraphics graphics, DeltaTracker deltaTracker) {
        if (!closing) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            closing = false;
            return;
        }
        if (mc.screen instanceof RegionMapScreen screen && screen.isHandheldTerminalMode()) {
            return;
        }
        long now = System.currentTimeMillis();
        long elapsed = Math.max(0L, now - closeStartMs);
        if (elapsed >= CLOSE_TOTAL_MS) {
            closing = false;
            return;
        }
        float retractT = Mth.clamp(elapsed / (float) RETRACT_MS, 0.0F, 1.0F);
        float extendFactor = retractT >= 1.0F ? 0.0F : 1.0F - easeInBack(retractT);

        float flyBackT = Mth.clamp((elapsed - FLY_BACK_START_MS) / (float) FLY_BACK_MS, 0.0F, 1.0F);
        float flyFactor = 1.0F - easeInCubic(flyBackT);

        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        HandheldTerminalLayout.Layout layout = HandheldTerminalLayout.computeLayout(width, height);
        renderModel(graphics, layout, width, height, flyFactor, extendFactor,
                extendFactor >= CLOSE_RESTORE_SCREEN_THRESHOLD, now);
    }

    private static float computeButtonPressFactor(TabButton button, long nowMs) {
        long start = buttonPressStartMs[button.ordinal()];
        if (start <= 0L) {
            return 0.0F;
        }
        long elapsed = nowMs - start;
        if (elapsed < 0L || elapsed >= BUTTON_PRESS_TOTAL_MS) {
            buttonPressStartMs[button.ordinal()] = 0L;
            return 0.0F;
        }
        if (elapsed <= BUTTON_PRESS_DOWN_MS) {
            float t = elapsed / (float) BUTTON_PRESS_DOWN_MS;
            return easeOutBack(t);
        }
        float t = (elapsed - BUTTON_PRESS_DOWN_MS) / (float) (BUTTON_PRESS_TOTAL_MS - BUTTON_PRESS_DOWN_MS);
        return 1.0F - easeOutCirc(t);
    }

    private static void renderModel(
            GuiGraphics graphics,
            HandheldTerminalLayout.Layout layout,
            int width,
            int height,
            float flyFactor,
            float extendFactor,
            boolean suppressEmbeddedScreen,
            long nowMs
    ) {
        if (itemRenderer == null) {
            itemRenderer = new MapTerminalItemRenderer();
        }
        if (renderStack == null) {
            renderStack = new ItemStack(TerrafrontItems.MAP_TERMINAL.get());
        }

        float handSign = activeHandSideSign();
        float away = 1.0F - flyFactor;
        double offsetX = away * handSign * width * 0.34D;
        double offsetY = away * height * 0.36D;
        float scaleMul = Mth.lerp(flyFactor, HAND_SCALE, 1.0F);
        float scalePxPerBlock = (float) (layout.scalePxPerUnit() * scaleMul * 16.0D);
        float rotX = away * 14.0F;
        float rotY = 180.0F + away * (handSign * -18.0F);
        float rotZ = away * (handSign * -8.0F);

        double modelCenterY = height * 0.5D;

        PoseStack pose = graphics.pose();
        graphics.flush();
        pose.pushPose();
        pose.translate(layout.centerX() + offsetX, modelCenterY + offsetY, -400.0D);
        pose.scale(scalePxPerBlock, -scalePxPerBlock, scalePxPerBlock);
        pose.mulPose(Axis.XP.rotationDegrees(rotX));
        pose.mulPose(Axis.YP.rotationDegrees(rotY));
        pose.mulPose(Axis.ZP.rotationDegrees(rotZ));
        // Cancel GeoItemRenderer.preRender's automatic (+0.5, +0.51, +0.5) shift so
        // MapTerminalItemRenderer.preRender's (0, -12/16, 0) centers Y=12 dead-on screen center.
        pose.translate(-0.5D, -0.51D, -0.5D);

        RenderSystem.enableDepthTest();
        Lighting.setupForFlatItems();
        MapTerminalItemModel.setExtendFactor(extendFactor);
        MapTerminalItemModel.setButtonPressProgress(
                computeButtonPressFactor(TabButton.MAP, nowMs),
                computeButtonPressFactor(TabButton.INTEL, nowMs),
                computeButtonPressFactor(TabButton.FACTION, nowMs)
        );
        MapTerminalItemRenderer.setSuppressEmbeddedScreen(suppressEmbeddedScreen);
        try {
            itemRenderer.renderByItem(
                    renderStack,
                    ItemDisplayContext.NONE,
                    pose,
                    graphics.bufferSource(),
                    LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY
            );
            graphics.flush();
        } finally {
            MapTerminalItemModel.setExtendFactor(0.0F);
            MapTerminalItemModel.setButtonPressProgress(0.0F, 0.0F, 0.0F);
            MapTerminalItemRenderer.setSuppressEmbeddedScreen(false);
            Lighting.setupFor3DItems();
            pose.popPose();
        }
        RenderSystem.disableDepthTest();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    private static float activeHandSideSign() {
        Minecraft mc = Minecraft.getInstance();
        boolean mainRight = mc.options.mainHand().get() == HumanoidArm.RIGHT;
        boolean onRight = (activeHand == InteractionHand.MAIN_HAND) == mainRight;
        return onRight ? 1.0F : -1.0F;
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0F - t;
        return 1.0F - inv * inv * inv;
    }

    private static float easeInCubic(float t) {
        return t * t * t;
    }

    private static float easeOutBack(float t) {
        float c1 = 1.70158F;
        float c3 = c1 + 1.0F;
        float x = t - 1.0F;
        return 1.0F + c3 * x * x * x + c1 * x * x;
    }

    private static float easeInBack(float t) {
        float c1 = 1.70158F;
        float c3 = c1 + 1.0F;
        return c3 * t * t * t - c1 * t * t;
    }

    private static float easeOutCirc(float t) {
        float x = t - 1.0F;
        return (float) Math.sqrt(Math.max(0.0D, 1.0D - x * x));
    }
}
