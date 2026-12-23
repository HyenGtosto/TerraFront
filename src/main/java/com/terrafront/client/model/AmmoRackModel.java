package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.block.entity.AmmoRackBlockEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedBlockGeoModel;

public class AmmoRackModel extends DefaultedBlockGeoModel<AmmoRackBlockEntity> {

    public AmmoRackModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "ammo_rack"));
    }
}
