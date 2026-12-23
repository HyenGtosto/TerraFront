package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerScoutModel;
import com.terrafront.entity.pillager.PillagerScoutEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerScoutRenderer extends TerrafrontGeoEntityRenderer<PillagerScoutEntity> {

    public PillagerScoutRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerScoutModel());
        this.shadowRadius = 0.5F;
    }
}
