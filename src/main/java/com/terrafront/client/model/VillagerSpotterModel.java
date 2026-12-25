package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.humanity.VillagerSpotterEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class VillagerSpotterModel extends DefaultedEntityGeoModel<VillagerSpotterEntity> {

    public VillagerSpotterModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "villager_spotter"));
    }

    @Override
    public void setCustomAnimations(VillagerSpotterEntity animatable, long instanceId, AnimationState<VillagerSpotterEntity> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        byte action = animatable.getActionState();
        getBone("spyglass_held").ifPresent(b -> b.setHidden(action != VillagerSpotterEntity.ACTION_LOOK));
        getBone("horn").ifPresent(b -> b.setHidden(action != VillagerSpotterEntity.ACTION_ALERT));

        boolean bowDrawn = !animatable.isWarhornSentry() && animatable.isBowDrawn();
        getBone("bow").ifPresent(b -> b.setHidden(!bowDrawn));
        getBone("bow_body").ifPresent(b -> b.setHidden(bowDrawn));

        byte arrowMask = animatable.isWarhornSentry() ? 0 : animatable.getArrowVisibilityMask();
        getBone("arrow_1").ifPresent(b -> b.setHidden((arrowMask & 0b001) == 0));
        getBone("arrow_2").ifPresent(b -> b.setHidden((arrowMask & 0b010) == 0));
        getBone("arrow_3").ifPresent(b -> b.setHidden((arrowMask & 0b100) == 0));
    }
}
