package com.terrafront.network;

import com.terrafront.Terrafront;
import com.terrafront.block.entity.AbstractPlayerFortificationBlockEntity;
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
 * Client-to-server request to open the ammo/fuel menu of the turret currently ridden by the player.
 */
public record OpenMountedTurretMenuPayload(BlockPos turretPos) implements CustomPacketPayload {

    public static final Type<OpenMountedTurretMenuPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "open_mounted_turret_menu"));

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenMountedTurretMenuPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, OpenMountedTurretMenuPayload::turretPos,
            OpenMountedTurretMenuPayload::new
    );

    public static void handle(OpenMountedTurretMenuPayload payload, IPayloadContext context) {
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
            if (be instanceof AbstractPlayerFortificationBlockEntity turret && turret.canPlayerMount(player)) {
                player.openMenu(turret, payload.turretPos());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
