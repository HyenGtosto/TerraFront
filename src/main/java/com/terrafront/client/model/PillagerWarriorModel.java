package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.pillager.PillagerWarriorEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class PillagerWarriorModel extends DefaultedEntityGeoModel<PillagerWarriorEntity> {

    public PillagerWarriorModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "pillager_warrior"));
    }
}
