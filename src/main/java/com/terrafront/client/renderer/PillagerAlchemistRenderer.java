package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerAlchemistModel;
import com.terrafront.entity.pillager.PillagerAlchemistEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerAlchemistRenderer extends TerrafrontGeoEntityRenderer<PillagerAlchemistEntity> {

    public PillagerAlchemistRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerAlchemistModel());
        this.shadowRadius = 0.5F;
    }

    @Override
    protected float getShadowRadius(PillagerAlchemistEntity entity) {
        if (entity.isInvisible()) {
            return 0.0F;
        }
        return super.getShadowRadius(entity);
    }
}
