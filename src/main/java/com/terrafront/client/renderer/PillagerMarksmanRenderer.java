package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerMarksmanModel;
import com.terrafront.entity.pillager.PillagerMarksmanEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerMarksmanRenderer extends TerrafrontGeoEntityRenderer<PillagerMarksmanEntity> {

    public PillagerMarksmanRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerMarksmanModel());
        this.shadowRadius = 0.5F;
    }
}
