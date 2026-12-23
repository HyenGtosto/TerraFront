package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerCommanderModel;
import com.terrafront.entity.pillager.PillagerCommanderEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerCommanderRenderer extends TerrafrontGeoEntityRenderer<PillagerCommanderEntity> {

    public PillagerCommanderRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerCommanderModel());
        this.shadowRadius = 0.5F;
    }
}
