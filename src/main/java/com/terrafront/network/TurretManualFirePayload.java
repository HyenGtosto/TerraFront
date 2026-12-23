package com.terrafront.network;

import com.terrafront.Terrafront;
import com.terrafront.block.entity.FriendlyBallistaBlockEntity;
import com.terrafront.block.entity.FriendlyMortarBlockEntity;
import com.terrafront.entity.EmplacementSeatEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client-to-server fire trigger for the turret currently ridden by the player.
 * Fires immediately along the turret's current barrel rotation if fueled, loaded, and off cooldown.
 */
public record TurretManualFirePayload(BlockPos turretPos) implements CustomPacketPayload {

    public static final Type<TurretManualFirePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "turret_manual_fire"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TurretManualFirePayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, TurretManualFirePayload::turretPos,
            TurretManualFirePayload::new
    );

    public static void handle(TurretManualFirePayload payload, IPayloadContext context) {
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

            ServerLevel level = player.serverLevel();
            if (!level.isLoaded(payload.turretPos())) {
                return;
            }
            BlockEntity be = level.getBlockEntity(payload.turretPos());
            if (be instanceof FriendlyMortarBlockEntity mortar && seat.isMortar()) {
                if (mortar.canPlayerMount(player)) {
                    mortar.tryManualFire(level, player);
                }
            } else if (be instanceof FriendlyBallistaBlockEntity ballista && !seat.isMortar()) {
                if (ballista.canPlayerMount(player)) {
                    ballista.tryManualFire(level, player);
                }
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
