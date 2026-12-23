package com.terrafront.client.renderer;

import com.terrafront.entity.EmplacementSeatEntity;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/**
 * No-op renderer for the invisible {@link EmplacementSeatEntity}.
 */
public class EmplacementSeatRenderer extends EntityRenderer<EmplacementSeatEntity> {

    public EmplacementSeatRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(EmplacementSeatEntity entity, Frustum camera, double camX, double camY, double camZ) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(EmplacementSeatEntity entity) {
        return null;
    }
}
