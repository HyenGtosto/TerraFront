package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerWarriorModel;
import com.terrafront.entity.pillager.PillagerWarriorEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerWarriorRenderer extends TerrafrontGeoEntityRenderer<PillagerWarriorEntity> {

    public PillagerWarriorRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerWarriorModel());
        this.shadowRadius = 0.5F;
    }
}
