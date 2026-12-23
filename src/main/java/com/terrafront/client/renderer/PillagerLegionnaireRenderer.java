package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerLegionnaireModel;
import com.terrafront.entity.pillager.PillagerLegionnaireEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerLegionnaireRenderer extends TerrafrontGeoEntityRenderer<PillagerLegionnaireEntity> {

    public PillagerLegionnaireRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerLegionnaireModel());
        this.shadowRadius = 0.55F;
    }
}
