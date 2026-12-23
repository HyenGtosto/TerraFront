package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerRiflemanModel;
import com.terrafront.entity.pillager.PillagerRiflemanEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;

public class PillagerRiflemanRenderer extends TerrafrontGeoEntityRenderer<PillagerRiflemanEntity> {

    public PillagerRiflemanRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerRiflemanModel());
        this.shadowRadius = 0.5F;
    }
}
