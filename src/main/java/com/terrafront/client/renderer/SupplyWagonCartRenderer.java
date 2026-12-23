package com.terrafront.client.renderer;

import com.terrafront.client.model.SupplyWagonCartModel;
import com.terrafront.entity.vehicle.SupplyWagonCartEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class SupplyWagonCartRenderer extends GeoEntityRenderer<SupplyWagonCartEntity> {

    public SupplyWagonCartRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new SupplyWagonCartModel());
        this.shadowRadius = 1.2F;
    }

    @Override
    public float getMotionAnimThreshold(SupplyWagonCartEntity animatable) {
        return 0.0001f;
    }
    
    @Override
    public int getPackedOverlay(SupplyWagonCartEntity animatable, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }
}
