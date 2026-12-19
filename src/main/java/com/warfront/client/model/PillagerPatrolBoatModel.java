package com.warfront.client.model;

import com.warfront.Warfront;
import com.warfront.entity.vehicle.PillagerPatrolBoatEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class PillagerPatrolBoatModel extends DefaultedEntityGeoModel<PillagerPatrolBoatEntity> {

    public PillagerPatrolBoatModel() {
        super(ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "pillager_patrol_boat"));
    }
}
