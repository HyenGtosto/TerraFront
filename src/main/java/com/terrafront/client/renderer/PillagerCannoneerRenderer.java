package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerCannoneerModel;
import com.terrafront.entity.pillager.PillagerCannoneerEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerCannoneerRenderer extends TerrafrontGeoEntityRenderer<PillagerCannoneerEntity> {

    public PillagerCannoneerRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerCannoneerModel());
        this.shadowRadius = 0.55F;
    }
}
