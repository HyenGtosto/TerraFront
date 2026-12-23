package com.terrafront.network;

import com.terrafront.Terrafront;
import com.terrafront.claim.ClaimStage;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.util.TerrafrontMessages;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * C2S request allowing a faction member to voluntarily abandon an own-faction,
 * non-sieged {@link ClaimStage#SEMI_OWNED} region back to {@link Faction#UNCLAIMED}.
 */
public record AbandonClaimPayload(int regionX, int regionZ) implements CustomPacketPayload {
    public static final Type<AbandonClaimPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "abandon_claim"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AbandonClaimPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, AbandonClaimPayload::regionX,
            ByteBufCodecs.VAR_INT, AbandonClaimPayload::regionZ,
            AbandonClaimPayload::new);

    public static void handle(AbandonClaimPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            ServerLevel level = player.serverLevel();
            if (level.dimension() != Level.OVERWORLD) {
                TerrafrontMessages.sendChat(player, "chat.terrafront.claim.overworld_only");
                return;
            }
            PlayerFaction pf = PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
            if (pf == null) {
                TerrafrontMessages.sendChat(player, "chat.terrafront.claim.must_be_in_faction");
                return;
            }
            RegionData regions = RegionData.get(level);
            RegionData.Region region = regions.regionAt(payload.regionX(), payload.regionZ());
            if (region.owner() != Faction.HUMANITY
                    || region.playerFactionId() == null
                    || !region.playerFactionId().equals(pf.getId())) {
                TerrafrontMessages.sendChat(player, "chat.terrafront.claim.not_own_region");
                return;
            }
            if (region.claimStage() != ClaimStage.SEMI_OWNED) {
                TerrafrontMessages.sendChat(player, "chat.terrafront.claim.cannot_abandon_full");
                return;
            }
            if (regions.getSiege(payload.regionX(), payload.regionZ()) != null) {
                TerrafrontMessages.sendChat(player, "chat.terrafront.claim.cannot_abandon_sieged");
                return;
            }
            regions.abandonSemiOwnedRegion(level, payload.regionX(), payload.regionZ(), pf.getId());
        });
    }

    @Override
    public Type<AbandonClaimPayload> type() {
        return TYPE;
    }
}
