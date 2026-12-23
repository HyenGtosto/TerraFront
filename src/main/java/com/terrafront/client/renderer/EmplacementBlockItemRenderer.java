package com.terrafront.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.terrafront.client.model.EmplacementBlockItemModel;
import com.terrafront.item.EmplacementBlockItem;
import net.minecraft.client.renderer.MultiBufferSource;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;

/**
 * Renders mortar and ballista {@link EmplacementBlockItem}s using their 3D block models
 * centered on the item pivot for clean inventory, hand, and world-drop display.
 */
public class EmplacementBlockItemRenderer extends GeoItemRenderer<EmplacementBlockItem> {

    public EmplacementBlockItemRenderer() {
        super(new EmplacementBlockItemModel());
        this.useAlternateGuiLighting();
    }

    @Override
    public void preRender(
            PoseStack poseStack,
            EmplacementBlockItem animatable,
            BakedGeoModel model,
            MultiBufferSource bufferSource,
            VertexConsumer buffer,
            boolean isReRender,
            float partialTick,
            int packedLight,
            int packedOverlay,
            int colour) {
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
        if (!isReRender) {
            if (animatable.isMortar()) {
                poseStack.translate(0.0F, -16.0F / 16.0F, 10.0F / 16.0F);
            } else {
                poseStack.translate(0.0F, -18.0F / 16.0F, 0.0F);
            }
        }
    }
}
