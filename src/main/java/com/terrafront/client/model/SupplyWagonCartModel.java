package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.vehicle.SupplyWagonCartEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class SupplyWagonCartModel extends DefaultedEntityGeoModel<SupplyWagonCartEntity> {

    public SupplyWagonCartModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "supply_wagon_cart"));
    }
}
