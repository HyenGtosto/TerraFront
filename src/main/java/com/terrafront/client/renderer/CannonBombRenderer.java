package com.terrafront.client.renderer;

import com.terrafront.client.model.CannonBombModel;
import com.terrafront.entity.projectile.CannonBombEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class CannonBombRenderer extends GeoEntityRenderer<CannonBombEntity> {

    public CannonBombRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new CannonBombModel());
        this.shadowRadius = 0.25F;
    }
}
