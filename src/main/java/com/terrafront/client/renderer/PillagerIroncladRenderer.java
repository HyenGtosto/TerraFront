package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerIroncladModel;
import com.terrafront.entity.pillager.PillagerIroncladEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerIroncladRenderer extends TerrafrontGeoEntityRenderer<PillagerIroncladEntity> {

    public PillagerIroncladRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerIroncladModel());
        this.shadowRadius = 0.9F;
    }
}
