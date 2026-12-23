package com.terrafront.client.renderer;

import com.terrafront.block.entity.PillagerBallistaBlockEntity;
import com.terrafront.client.model.PillagerBallistaModel;
import software.bernie.geckolib.renderer.GeoBlockRenderer;

public class PillagerBallistaBlockRenderer extends GeoBlockRenderer<PillagerBallistaBlockEntity> {

    public PillagerBallistaBlockRenderer() {
        super(new PillagerBallistaModel());
    }

    @Override
    public int getViewDistance() {
        return 256;
    }

    @Override
    public boolean shouldRenderOffScreen(PillagerBallistaBlockEntity blockEntity) {
        return true;
    }
}
