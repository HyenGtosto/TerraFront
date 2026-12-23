package com.terrafront.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.terrafront.client.model.ArtilleryShellItemModel;
import com.terrafront.item.ArtilleryShellItem;
import net.minecraft.client.renderer.MultiBufferSource;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoItemRenderer;

/**
 * Renders {@link ArtilleryShellItem} using the 3D shell geometry pitched upright
 * and centered on the item pivot for clean inventory, hand, and ground display.
 */
public class ArtilleryShellItemRenderer extends GeoItemRenderer<ArtilleryShellItem> {

    public ArtilleryShellItemRenderer() {
        super(new ArtilleryShellItemModel());
        this.useAlternateGuiLighting();
    }

    @Override
    public void preRender(
            PoseStack poseStack,
            ArtilleryShellItem animatable,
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
            poseStack.mulPose(Axis.XP.rotationDegrees(90.0F));
            poseStack.translate(0.0F, -3.0F / 16.0F, 4.5F / 16.0F);
        }
    }
}
