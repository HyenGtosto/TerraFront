package com.warfront.client.model;

import com.warfront.Warfront;
import com.warfront.entity.vehicle.PillagerAssaultBoatEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * GeckoLib model for the 6-seat armored Pillager Assault Boat.
 */
public class PillagerAssaultBoatModel extends DefaultedEntityGeoModel<PillagerAssaultBoatEntity> {

    public PillagerAssaultBoatModel() {
        super(ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "pillager_assault_boat"));
    }
}
