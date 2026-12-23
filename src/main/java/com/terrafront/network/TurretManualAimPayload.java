package com.terrafront.network;

import com.terrafront.Terrafront;
import com.terrafront.block.entity.FriendlyBallistaBlockEntity;
import com.terrafront.block.entity.FriendlyMortarBlockEntity;
import com.terrafront.entity.EmplacementSeatEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-to-server manual aim update for the turret currently ridden by the player.
 */
public record TurretManualAimPayload(
        BlockPos turretPos,
        float targetYaw,
        float targetPitch,
        float targetGroundY
) implements CustomPacketPayload {

    public static final Type<TurretManualAimPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "turret_manual_aim"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TurretManualAimPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, TurretManualAimPayload::turretPos,
            ByteBufCodecs.FLOAT, TurretManualAimPayload::targetYaw,
            ByteBufCodecs.FLOAT, TurretManualAimPayload::targetPitch,
            ByteBufCodecs.FLOAT, TurretManualAimPayload::targetGroundY,
            TurretManualAimPayload::new
    );

    private static final Map<UUID, Long> LAST_AIM_TICK = new ConcurrentHashMap<>();

    public static void clearRateLimits() {
        LAST_AIM_TICK.clear();
    }

    public static void clearPlayer(UUID playerUuid) {
        if (playerUuid != null) {
            LAST_AIM_TICK.remove(playerUuid);
        }
    }

    public static void handle(TurretManualAimPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        context.enqueueWork(() -> {
            if (!player.isAlive() || player.isSpectator()) {
                return;
            }
            if (!(player.getVehicle() instanceof EmplacementSeatEntity seat) || !seat.isAlive()) {
                return;
            }
            if (!seat.getTurretPos().equals(payload.turretPos())) {
                return;
            }
            if (!Float.isFinite(payload.targetYaw())
                    || !Float.isFinite(payload.targetPitch())
                    || !Float.isFinite(payload.targetGroundY())) {
                return;
            }

            ServerLevel level = player.serverLevel();
            long gameTime = level.getGameTime();
            Long lastTick = LAST_AIM_TICK.get(player.getUUID());
            if (lastTick != null && gameTime - lastTick < 1L) {
                return;
            }
            LAST_AIM_TICK.put(player.getUUID(), gameTime);

            if (!level.isLoaded(payload.turretPos())) {
                return;
            }
            BlockEntity be = level.getBlockEntity(payload.turretPos());
            if (be instanceof FriendlyMortarBlockEntity mortar && seat.isMortar()) {
                if (mortar.canPlayerMount(player)) {
                    mortar.applyManualAim(payload.targetYaw(), payload.targetPitch(), payload.targetGroundY());
                }
            } else if (be instanceof FriendlyBallistaBlockEntity ballista && !seat.isMortar()) {
                if (ballista.canPlayerMount(player)) {
                    ballista.applyManualAim(payload.targetYaw(), payload.targetPitch());
                }
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
