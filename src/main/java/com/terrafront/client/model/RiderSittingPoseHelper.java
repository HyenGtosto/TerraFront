package com.terrafront.client.model;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.model.GeoModel;

/**
 * Procedurally folds articulated GeckoLib Pillager leg bones into a seated bench pose
 * whenever riding a vehicle, preserving upper-body combat animations cleanly.
 */
public final class RiderSittingPoseHelper {

    private static final float THIGH_FORWARD_RAD = 80.0F * Mth.DEG_TO_RAD;
    private static final float THIGH_SPLAY_RAD = -12.0F * Mth.DEG_TO_RAD;
    private static final float KNEE_BEND_RAD = -65.0F * Mth.DEG_TO_RAD;

    private RiderSittingPoseHelper() {
    }

    public static <T extends LivingEntity & GeoAnimatable> void apply(
            GeoModel<T> model,
            T entity,
            boolean shouldSit
    ) {
        if (!shouldSit || entity == null) {
            return;
        }

        model.getBone("left_leg").ifPresent(b -> {
            b.setRotX(THIGH_FORWARD_RAD);
            b.setRotY(-THIGH_SPLAY_RAD);
            b.setRotZ(0.0F);
        });
        model.getBone("right_leg").ifPresent(b -> {
            b.setRotX(THIGH_FORWARD_RAD);
            b.setRotY(THIGH_SPLAY_RAD);
            b.setRotZ(0.0F);
        });
        model.getBone("left_lower_leg").ifPresent(b -> {
            b.setRotX(KNEE_BEND_RAD);
            b.setRotY(0.0F);
            b.setRotZ(0.0F);
        });
        model.getBone("right_lower_leg").ifPresent(b -> {
            b.setRotX(KNEE_BEND_RAD);
            b.setRotY(0.0F);
            b.setRotZ(0.0F);
        });
    }
}
