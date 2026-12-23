package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerEliteModel;
import com.terrafront.entity.pillager.PillagerEliteEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerEliteRenderer extends TerrafrontGeoEntityRenderer<PillagerEliteEntity> {

    public PillagerEliteRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerEliteModel());
        this.shadowRadius = 0.6F;
    }
}
