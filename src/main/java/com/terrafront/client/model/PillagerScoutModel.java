package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.pillager.PillagerScoutEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class PillagerScoutModel extends DefaultedEntityGeoModel<PillagerScoutEntity> {

    public PillagerScoutModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "pillager_scout"));
    }

    @Override
    public void setCustomAnimations(PillagerScoutEntity animatable, long instanceId, AnimationState<PillagerScoutEntity> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);

        byte action = animatable.getActionState();
        boolean isLooking = action == PillagerScoutEntity.ACTION_LOOK;
        getBone("spyglass_held").ifPresent(b -> b.setHidden(!isLooking));

        boolean isAlerting = action == PillagerScoutEntity.ACTION_ALERT;
        getBone("horn").ifPresent(b -> b.setHidden(!isAlerting));

        boolean bowDrawn = animatable.isBowDrawn();
        getBone("bow").ifPresent(b -> b.setHidden(!bowDrawn));
        getBone("bow_body").ifPresent(b -> b.setHidden(bowDrawn));

        byte arrowMask = animatable.getArrowVisibilityMask();
        getBone("arrow_1").ifPresent(b -> b.setHidden((arrowMask & 0b001) == 0));
        getBone("arrow_2").ifPresent(b -> b.setHidden((arrowMask & 0b010) == 0));
        getBone("arrow_3").ifPresent(b -> b.setHidden((arrowMask & 0b100) == 0));

        if (action == PillagerScoutEntity.ACTION_UNSHEATHE || action == PillagerScoutEntity.ACTION_SHEATHE) {
            getBone("kniferightheld").ifPresent(b -> b.setHidden(false));
            getBone("knifeleftheld").ifPresent(b -> b.setHidden(false));
            getBone("kniferightsheathed").ifPresent(b -> b.setHidden(false));
            getBone("knifeleftsheathed").ifPresent(b -> b.setHidden(false));
        } else {
            boolean drawn = animatable.areDaggersDrawn();
            getBone("kniferightheld").ifPresent(b -> b.setHidden(!drawn));
            getBone("knifeleftheld").ifPresent(b -> b.setHidden(!drawn));
            getBone("kniferightsheathed").ifPresent(b -> b.setHidden(drawn));
            getBone("knifeleftsheathed").ifPresent(b -> b.setHidden(drawn));
        }
    }
}
