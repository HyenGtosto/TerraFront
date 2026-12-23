package com.terrafront.client.renderer;

import com.terrafront.client.model.SupplyWagonExtensionModel;
import com.terrafront.entity.vehicle.SupplyWagonExtensionEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class SupplyWagonExtensionRenderer extends GeoEntityRenderer<SupplyWagonExtensionEntity> {

    public SupplyWagonExtensionRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new SupplyWagonExtensionModel());
        this.shadowRadius = 1.2F;
    }

    @Override
    public float getMotionAnimThreshold(SupplyWagonExtensionEntity animatable) {
        return 0.0001f;
    }

    @Override
    public int getPackedOverlay(SupplyWagonExtensionEntity animatable, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }
}
