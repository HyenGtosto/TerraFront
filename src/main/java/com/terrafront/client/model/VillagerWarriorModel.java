package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.humanity.VillagerWarriorEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class VillagerWarriorModel extends DefaultedEntityGeoModel<VillagerWarriorEntity> {

    public VillagerWarriorModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "villager_warrior"));
    }
}
