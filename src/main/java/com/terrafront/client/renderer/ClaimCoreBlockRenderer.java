package com.terrafront.client.renderer;

import com.terrafront.block.entity.ClaimCoreBlockEntity;
import com.terrafront.client.model.ClaimCoreModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

public class ClaimCoreBlockRenderer extends GeoBlockRenderer<ClaimCoreBlockEntity> {
    public ClaimCoreBlockRenderer() {
        super(new ClaimCoreModel());
    }

    @Override
    public boolean shouldRenderOffScreen(ClaimCoreBlockEntity blockEntity) {
        return true;
    }
}
