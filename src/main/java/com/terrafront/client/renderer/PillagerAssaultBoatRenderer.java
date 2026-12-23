package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerAssaultBoatModel;
import com.terrafront.entity.vehicle.PillagerAssaultBoatEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class PillagerAssaultBoatRenderer extends GeoEntityRenderer<PillagerAssaultBoatEntity> {

    public PillagerAssaultBoatRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerAssaultBoatModel());
        this.shadowRadius = 1.25F;
    }

    @Override
    public float getMotionAnimThreshold(PillagerAssaultBoatEntity animatable) {
        return 0.0001f;
    }
    @Override
    public int getPackedOverlay(PillagerAssaultBoatEntity animatable, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }
}
