package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.vehicle.PillagerPatrolBoatEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class PillagerPatrolBoatModel extends DefaultedEntityGeoModel<PillagerPatrolBoatEntity> {

    public PillagerPatrolBoatModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "pillager_patrol_boat"));
    }
}
