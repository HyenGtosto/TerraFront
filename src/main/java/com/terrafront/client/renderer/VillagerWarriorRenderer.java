package com.terrafront.client.renderer;

import com.terrafront.client.model.VillagerWarriorModel;
import com.terrafront.entity.humanity.VillagerWarriorEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class VillagerWarriorRenderer extends TerrafrontGeoEntityRenderer<VillagerWarriorEntity> {

    public VillagerWarriorRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new VillagerWarriorModel());
        this.shadowRadius = 0.5F;
    }
}
