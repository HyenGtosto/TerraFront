package com.terrafront.client.events;

import com.terrafront.block.entity.AbstractPlayerFortificationBlockEntity;
import com.terrafront.block.entity.FriendlyBallistaBlockEntity;
import com.terrafront.block.entity.FriendlyMortarBlockEntity;
import com.terrafront.block.entity.TurretControlMath;
import com.terrafront.entity.EmplacementSeatEntity;
import com.terrafront.network.OpenMountedTurretMenuPayload;
import com.terrafront.network.TurretManualAimPayload;
import com.terrafront.network.TurretManualFirePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Client-side manual aiming and firing controller while seated on a Friendly Mortar or Ballista.
 * Performs parallax-safe crosshair raycasts ignoring the turret block and seat entity,
 * mirrors target angles locally for responsive turning, and sends throttled C2S packets.
 */
public final class TurretControlClientHandler {

    private static int tickCounter = 0;
    private static BlockPos lastTurretPos = null;
    private static float lastSentYaw = Float.NaN;
    private static float lastSentPitch = Float.NaN;
    private static float lastSentGroundY = Float.NaN;
    @Nullable
    private static TurretControlMath.AimSolution lastAimSolution = null;
    private static boolean wasMountedOnSeat = false;
    private static boolean waitForShiftRelease = false;

    private TurretControlClientHandler() {
    }

    public static void clear() {
        tickCounter = 0;
        lastTurretPos = null;
        lastSentYaw = Float.NaN;
        lastSentPitch = Float.NaN;
        lastSentGroundY = Float.NaN;
        lastAimSolution = null;
        wasMountedOnSeat = false;
        waitForShiftRelease = false;
    }

    @Nullable
    public static TurretControlMath.AimSolution getLastAimSolution() {
        return lastAimSolution;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || mc.isPaused()) {
            return;
        }
        if (!(player.getVehicle() instanceof EmplacementSeatEntity seat) || !seat.isAlive()) {
            if (lastTurretPos != null || wasMountedOnSeat) {
                clear();
            }
            return;
        }
        if (mc.screen != null) {
            return;
        }

        BlockPos turretPos = seat.getTurretPos();
        if (!turretPos.equals(lastTurretPos)) {
            clear();
            lastTurretPos = turretPos;
        }

        BlockEntity be = level.getBlockEntity(turretPos);
        if (!(be instanceof AbstractPlayerFortificationBlockEntity turret)) {
            lastAimSolution = null;
            return;
        }

        tickCounter++;
        boolean isMortar = seat.isMortar();
        Vec3 eyePos = player.getEyePosition(1.0F);
        Vec3 lookDir = player.getViewVector(1.0F).normalize();
        double maxDist = isMortar ? TurretControlMath.MORTAR_MAX_RAYCAST_DIST : TurretControlMath.BALLISTA_MAX_RAYCAST_DIST;
        Vec3 hitPoint = raycastCrosshair(level, player, seat, turretPos, eyePos, lookDir, maxDist, !isMortar);

        TurretControlMath.AimSolution solution;
        if (isMortar && turret instanceof FriendlyMortarBlockEntity mortar) {
            Vec3 muzzlePos = new Vec3(turretPos.getX() + 0.5D, turretPos.getY() + 1.8D, turretPos.getZ() + 0.5D);
            solution = TurretControlMath.solveMortarArcAim(muzzlePos, lookDir, hitPoint);
            mortar.mirrorClientManualAim(solution.targetYaw(), solution.targetPitch());
        } else if (!isMortar && turret instanceof FriendlyBallistaBlockEntity ballista) {
            Vec3 muzzlePos = new Vec3(turretPos.getX() + 0.5D, turretPos.getY() + 1.5625D, turretPos.getZ() + 0.5D);
            solution = TurretControlMath.solveBallistaDirectAim(muzzlePos, lookDir, hitPoint);
            ballista.mirrorClientManualAim(solution.targetYaw(), solution.targetPitch());
        } else {
            return;
        }

        lastAimSolution = solution;

        boolean firstSend = Float.isNaN(lastSentYaw);
        boolean changed = firstSend
                || Math.abs(Mth.degreesDifference(solution.targetYaw(), lastSentYaw)) > 0.25F
                || Math.abs(solution.targetPitch() - lastSentPitch) > 0.25F
                || Math.abs(solution.targetGroundY() - lastSentGroundY) > 0.5F;

        if (firstSend || (changed && tickCounter % 2 == 0)) {
            lastSentYaw = solution.targetYaw();
            lastSentPitch = solution.targetPitch();
            lastSentGroundY = solution.targetGroundY();
            PacketDistributor.sendToServer(new TurretManualAimPayload(
                    turretPos,
                    solution.targetYaw(),
                    solution.targetPitch(),
                    solution.targetGroundY()
            ));
        }
    }

    public static void onInteractionKeyMappingTriggered(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.screen != null) {
            return;
        }
        if (!(player.getVehicle() instanceof EmplacementSeatEntity seat) || !seat.isAlive()) {
            return;
        }

        event.setSwingHand(false);
        event.setCanceled(true);
        PacketDistributor.sendToServer(new TurretManualFirePayload(seat.getTurretPos()));
    }

    public static void onMovementInputUpdate(MovementInputUpdateEvent event) {
        boolean mounted = event.getEntity() != null
                && event.getEntity().getVehicle() instanceof EmplacementSeatEntity seat
                && seat.isAlive();
        if (!mounted) {
            wasMountedOnSeat = false;
            waitForShiftRelease = false;
            return;
        }

        Input input = event.getInput();
        if (!wasMountedOnSeat) {
            wasMountedOnSeat = true;
            if (input.shiftKeyDown) {
                waitForShiftRelease = true;
            }
        }

        if (waitForShiftRelease) {
            if (!input.shiftKeyDown) {
                waitForShiftRelease = false;
            } else {
                input.shiftKeyDown = false;
            }
        }
    }

    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (!(event.getNewScreen() instanceof InventoryScreen)
                && !(event.getNewScreen() instanceof CreativeModeInventoryScreen)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getVehicle() instanceof EmplacementSeatEntity seat) || !seat.isAlive()) {
            return;
        }
        event.setCanceled(true);
        PacketDistributor.sendToServer(new OpenMountedTurretMenuPayload(seat.getTurretPos()));
    }

    @Nullable
    private static Vec3 raycastCrosshair(
            Level level,
            LocalPlayer player,
            EmplacementSeatEntity seat,
            BlockPos turretPos,
            Vec3 eyePos,
            Vec3 lookDir,
            double maxDist,
            boolean includeEntities) {
        Vec3 rayEnd = eyePos.add(lookDir.scale(maxDist));
        BlockHitResult blockHit = level.clip(new TurretControlMath.IgnoringTurretClipContext(eyePos, rayEnd, turretPos, true));
        Vec3 bestHit = (blockHit.getType() != HitResult.Type.MISS) ? blockHit.getLocation() : null;
        double bestDistSq = (bestHit != null) ? eyePos.distanceToSqr(bestHit) : maxDist * maxDist;

        if (includeEntities) {
            Vec3 entityRayEnd = (bestHit != null) ? bestHit : rayEnd;
            AABB box = new AABB(eyePos, entityRayEnd).inflate(1.0D);
            EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
                    level,
                    player,
                    eyePos,
                    entityRayEnd,
                    box,
                    entity -> entity != player && entity != seat && !entity.isSpectator() && entity.isPickable(),
                    0.3F
            );
            if (entityHit != null) {
                double distSq = eyePos.distanceToSqr(entityHit.getLocation());
                if (distSq < bestDistSq) {
                    bestHit = entityHit.getLocation();
                }
            }
        }

        return bestHit;
    }
}
