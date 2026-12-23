package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.block.entity.ClaimCoreBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedBlockGeoModel;

public class ClaimCoreModel extends DefaultedBlockGeoModel<ClaimCoreBlockEntity> {
    public ClaimCoreModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "claim_core"));
    }
}
