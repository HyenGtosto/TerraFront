package com.warfront.effect;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/**
 * Custom MobEffect subclass exposing the protected vanilla constructor for Warfront cryo effects.
 */
public class CryoMobEffect extends MobEffect {

    public CryoMobEffect(MobEffectCategory category, int color) {
        super(category, color);
    }
}
