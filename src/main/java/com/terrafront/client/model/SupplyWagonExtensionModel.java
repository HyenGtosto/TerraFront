package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.vehicle.SupplyWagonExtensionEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class SupplyWagonExtensionModel extends DefaultedEntityGeoModel<SupplyWagonExtensionEntity> {

    public SupplyWagonExtensionModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "supply_wagon_extension"));
    }
}
