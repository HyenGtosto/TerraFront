package com.terrafront.client.renderer;

import com.terrafront.client.model.PillagerPatrolBoatModel;
import com.terrafront.entity.vehicle.PillagerPatrolBoatEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class PillagerPatrolBoatRenderer extends GeoEntityRenderer<PillagerPatrolBoatEntity> {

    public PillagerPatrolBoatRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new PillagerPatrolBoatModel());
        this.shadowRadius = 1.1F;
    }

    @Override
    public float getMotionAnimThreshold(PillagerPatrolBoatEntity animatable) {
        return 0.0001f;
    }

    @Override
    public int getPackedOverlay(PillagerPatrolBoatEntity animatable, float u, float partialTick) {
        return OverlayTexture.NO_OVERLAY;
    }
}
