package com.warfront.client.model;

import com.warfront.Warfront;
import com.warfront.entity.pillager.PillagerCannoneerEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class PillagerCannoneerModel extends DefaultedEntityGeoModel<PillagerCannoneerEntity> {

    public PillagerCannoneerModel() {
        super(ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "pillager_cannoneer"));
    }

    @Override
    public void setCustomAnimations(PillagerCannoneerEntity animatable, long instanceId, AnimationState<PillagerCannoneerEntity> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        RiderSittingPoseHelper.apply(this, animatable, animatable.isPassenger());
    }
}
