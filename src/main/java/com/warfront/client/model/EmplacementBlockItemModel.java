package com.warfront.client.model;

import com.warfront.Warfront;
import com.warfront.item.EmplacementBlockItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.model.DefaultedBlockGeoModel;

/**
 * Resolves the 3D GeckoLib block geometry, texture, and animation resources for
 * mortar and ballista {@link EmplacementBlockItem}s rendered in inventory, hand, and world drops.
 */
public class EmplacementBlockItemModel extends DefaultedBlockGeoModel<EmplacementBlockItem> {

    public EmplacementBlockItemModel() {
        super(ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "pillager_mortar"));
    }

    @Override
    public ResourceLocation getModelResource(EmplacementBlockItem animatable) {
        return ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "geo/block/" + animatable.getGeoName() + ".geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(EmplacementBlockItem animatable) {
        return ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "textures/block/" + animatable.getTextureName() + ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(EmplacementBlockItem animatable) {
        return ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "animations/block/" + animatable.getGeoName() + ".animation.json");
    }

    @Override
    public void setCustomAnimations(
            EmplacementBlockItem animatable,
            long instanceId,
            AnimationState<EmplacementBlockItem> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        if (animatable.isMortar()) {
            getBone("Cannon").ifPresent(cannon -> cannon.setRotX((float) Math.toRadians(45.0F)));
        }
    }
}
