package com.terrafront.client.renderer;

import com.terrafront.client.model.VillagerMarksmanModel;
import com.terrafront.entity.humanity.VillagerMarksmanEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class VillagerMarksmanRenderer extends TerrafrontGeoEntityRenderer<VillagerMarksmanEntity> {

    public VillagerMarksmanRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new VillagerMarksmanModel());
        this.shadowRadius = 0.5F;
    }
}
