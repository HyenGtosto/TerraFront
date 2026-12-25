package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.humanity.VillagerMarksmanEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class VillagerMarksmanModel extends DefaultedEntityGeoModel<VillagerMarksmanEntity> {

    public VillagerMarksmanModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "villager_marksman"));
    }
}
