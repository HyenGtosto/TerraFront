package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.pillager.PillagerMarksmanEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class PillagerMarksmanModel extends DefaultedEntityGeoModel<PillagerMarksmanEntity> {

    private final BodyPitchHelper bodyPitch = new BodyPitchHelper(45.0F);

    public PillagerMarksmanModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "pillager_marksman"));
    }

    @Override
    public void setCustomAnimations(PillagerMarksmanEntity animatable, long instanceId, AnimationState<PillagerMarksmanEntity> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        byte state = animatable.getCombatState();
        boolean trackPitch = state == PillagerMarksmanEntity.STATE_AIMING
                || state == PillagerMarksmanEntity.STATE_SHOOTING;
        this.bodyPitch.apply(this, animatable, animationState, trackPitch);
        RiderSittingPoseHelper.apply(this, animatable, animatable.isPassenger());
    }
}
