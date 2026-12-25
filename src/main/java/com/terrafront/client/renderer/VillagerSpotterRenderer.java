package com.terrafront.client.renderer;

import com.terrafront.client.model.VillagerSpotterModel;
import com.terrafront.entity.humanity.VillagerSpotterEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class VillagerSpotterRenderer extends TerrafrontGeoEntityRenderer<VillagerSpotterEntity> {

    public VillagerSpotterRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new VillagerSpotterModel());
        this.shadowRadius = 0.5F;
    }
}
