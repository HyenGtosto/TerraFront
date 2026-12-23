package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.vehicle.PillagerAssaultBoatEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * GeckoLib model for the 6-seat armored Pillager Assault Boat.
 */
public class PillagerAssaultBoatModel extends DefaultedEntityGeoModel<PillagerAssaultBoatEntity> {

    public PillagerAssaultBoatModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "pillager_assault_boat"));
    }
}
