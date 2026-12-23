package com.terrafront.client.renderer;

import com.terrafront.client.model.FriendlyClusterBombletModel;
import com.terrafront.entity.projectile.FriendlyClusterBombletEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class FriendlyClusterBombletRenderer extends GeoEntityRenderer<FriendlyClusterBombletEntity> {

    public FriendlyClusterBombletRenderer(EntityRendererProvider.Context renderManager) {
        super(renderManager, new FriendlyClusterBombletModel());
        this.shadowRadius = 0.20F;
    }
}
