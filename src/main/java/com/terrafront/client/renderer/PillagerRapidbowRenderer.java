package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerRapidbowModel;
import com.terrafront.entity.pillager.PillagerRapidbowEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerRapidbowRenderer extends TerrafrontGeoEntityRenderer<PillagerRapidbowEntity> {

    public PillagerRapidbowRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerRapidbowModel());
        this.shadowRadius = 0.65F;
    }
}
