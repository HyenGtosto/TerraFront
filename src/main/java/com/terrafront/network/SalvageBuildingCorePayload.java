package com.terrafront.network;

import com.terrafront.Terrafront;
import com.terrafront.block.entity.BuildingCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S payload triggered by the Building Core UI "Salvage Building" button.
 */
public record SalvageBuildingCorePayload(BlockPos pos) implements CustomPacketPayload {

    public static final Type<SalvageBuildingCorePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "salvage_building_core"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SalvageBuildingCorePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    SalvageBuildingCorePayload::pos,
                    SalvageBuildingCorePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(SalvageBuildingCorePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            ServerLevel level = player.serverLevel();
            BlockPos pos = payload.pos();
            if (!level.hasChunkAt(pos)) {
                return;
            }
            if (player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) > 100.0D) {
                return;
            }
            if (level.getBlockEntity(pos) instanceof BuildingCoreBlockEntity coreBe
                    && coreBe.canPlayerAccess(player)) {
                player.closeContainer();
                coreBe.salvageCleanly(level, player, true);
            }
        });
    }
}
