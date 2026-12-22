package com.warfront.client.map;

import com.warfront.block.CommandTerminalBlock;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Smooth client-only overhead camera controller for formed 2x2 Command Terminals.
 * Uses a local {@link Marker} camera entity (zero Mixins/AccessTransformers) so NeoForge's
 * LevelRenderer automatically renders the player standing beside the table.
 */
public final class TerminalCameraController {
    private static final float ENTER_DURATION_SEC = 0.35F;
    private static final float EXIT_DURATION_SEC = 0.28F;
    private static final double OVERHEAD_HEIGHT = 2.35D;
    private static final float OVERHEAD_YAW = 180.0F;
    private static final float OVERHEAD_PITCH = 89.5F;
    private static final double TARGET_FOV = 55.0D;
    private static final double MAX_USE_DISTANCE_SQ = 6.5D * 6.5D;
    private static final int OPEN_SCREEN_GRACE_TICKS = 10;

    @Nullable
    private static BlockPos activeMasterPos;
    @Nullable
    private static CameraType savedCameraType;
    @Nullable
    private static Marker cameraMarker;
    private static boolean returning = false;
    private static float progress = 0.0F;
    private static long lastFrameNanos = 0L;
    private static int openTicks = 0;

    private static Vec3 startPos = Vec3.ZERO;
    private static float startYaw = 0.0F;
    private static float startPitch = 0.0F;

    private TerminalCameraController() {
    }

    public static boolean isActive() {
        return activeMasterPos != null && cameraMarker != null;
    }

    public static boolean isViewingTerminal(BlockPos masterPos) {
        return isActive() && activeMasterPos != null && activeMasterPos.equals(masterPos);
    }

    public static void beginTransition(BlockPos masterPos) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || masterPos == null) {
            return;
        }
        if (savedCameraType == null) {
            savedCameraType = mc.options.getCameraType();
        }
        mc.options.setCameraType(CameraType.FIRST_PERSON);

        startPos = player.getEyePosition(1.0F);
        startYaw = player.getYRot();
        startPitch = player.getXRot();
        activeMasterPos = masterPos.immutable();
        returning = false;
        progress = 0.0F;
        openTicks = 0;
        lastFrameNanos = System.nanoTime();

        if (cameraMarker == null || cameraMarker.level() != mc.level) {
            cameraMarker = new Marker(EntityType.MARKER, mc.level);
        }
        cameraMarker.setPos(startPos.x, startPos.y, startPos.z);
        cameraMarker.xo = startPos.x;
        cameraMarker.yo = startPos.y;
        cameraMarker.zo = startPos.z;
        cameraMarker.setYRot(startYaw);
        cameraMarker.setXRot(startPitch);
        mc.setCameraEntity(cameraMarker);
    }

    public static void beginReturn() {
        if (!isActive() || returning) {
            return;
        }
        returning = true;
        lastFrameNanos = System.nanoTime();
    }

    public static void forceReset() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.getCameraEntity() == cameraMarker) {
            mc.setCameraEntity(mc.player);
        }
        if (savedCameraType != null) {
            mc.options.setCameraType(savedCameraType);
            savedCameraType = null;
        }
        activeMasterPos = null;
        cameraMarker = null;
        returning = false;
        progress = 0.0F;
        openTicks = 0;
        lastFrameNanos = 0L;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        if (!isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !player.isAlive() || player.hurtTime > 0) {
            forceReset();
            return;
        }
        BlockState masterState = mc.level.getBlockState(activeMasterPos);
        if (!(masterState.getBlock() instanceof CommandTerminalBlock)
                || !masterState.getValue(CommandTerminalBlock.PART).isMaster()) {
            forceReset();
            return;
        }
        double cx = activeMasterPos.getX() + 1.0D;
        double cy = activeMasterPos.getY() + 0.5D;
        double cz = activeMasterPos.getZ() + 1.0D;
        if (player.distanceToSqr(cx, cy, cz) > MAX_USE_DISTANCE_SQ) {
            forceReset();
            return;
        }
        if (!returning) {
            openTicks++;
            if (openTicks > OPEN_SCREEN_GRACE_TICKS && !(mc.screen instanceof RegionMapScreen)) {
                beginReturn();
            }
        }
    }

    public static void onComputeCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!isActive() || activeMasterPos == null || cameraMarker == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            forceReset();
            return;
        }
        long now = System.nanoTime();
        float dt = lastFrameNanos > 0L ? (float) Math.min(0.1D, (now - lastFrameNanos) / 1_000_000_000.0D) : 0.0F;
        lastFrameNanos = now;

        if (returning) {
            progress -= dt / EXIT_DURATION_SEC;
            if (progress <= 0.0F) {
                forceReset();
                return;
            }
        } else {
            progress = Math.min(1.0F, progress + dt / ENTER_DURATION_SEC);
        }

        float eased = easeInOutCubic(progress);
        Vec3 playerEye = player.getEyePosition(1.0F);
        Vec3 anchor = returning ? playerEye : startPos;
        Vec3 targetPos = new Vec3(
                activeMasterPos.getX() + 1.0D,
                activeMasterPos.getY() + (13.06D / 16.0D) + OVERHEAD_HEIGHT,
                activeMasterPos.getZ() + 1.0D
        );

        double x = Mth.lerp(eased, anchor.x, targetPos.x);
        double y = Mth.lerp(eased, anchor.y, targetPos.y);
        double z = Mth.lerp(eased, anchor.z, targetPos.z);
        cameraMarker.xo = x;
        cameraMarker.yo = y;
        cameraMarker.zo = z;
        cameraMarker.setPos(x, y, z);

        float baseYaw = returning ? player.getYRot() : startYaw;
        float basePitch = returning ? player.getXRot() : startPitch;
        float yaw = baseYaw + Mth.wrapDegrees(OVERHEAD_YAW - baseYaw) * eased;
        float pitch = Mth.lerp(eased, basePitch, OVERHEAD_PITCH);
        cameraMarker.setYRot(yaw);
        cameraMarker.setXRot(pitch);

        event.setYaw(yaw);
        event.setPitch(pitch);
        event.setRoll(0.0F);
    }

    public static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (!isActive() || !event.usedConfiguredFov()) {
            return;
        }
        float eased = easeInOutCubic(progress);
        event.setFOV(Mth.lerp(eased, event.getFOV(), TARGET_FOV));
    }

    public static void onRenderHand(RenderHandEvent event) {
        if (isActive()) {
            event.setCanceled(true);
        }
    }

    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (isActive() && progress > 0.15F) {
            event.setCanceled(true);
        }
    }

    private static float easeInOutCubic(float t) {
        float c = Mth.clamp(t, 0.0F, 1.0F);
        return c < 0.5F
                ? 4.0F * c * c * c
                : 1.0F - (float) Math.pow(-2.0D * c + 2.0D, 3.0D) / 2.0F;
    }
}
