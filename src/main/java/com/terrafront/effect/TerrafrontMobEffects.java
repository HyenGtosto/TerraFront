package com.terrafront.effect;

import com.terrafront.Terrafront;
import com.terrafront.stim.StimConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registry of custom MobEffects for Terrafront bio-stims.
 */
public final class TerrafrontMobEffects {

    public static final DeferredRegister<MobEffect> MOB_EFFECTS =
            DeferredRegister.create(Registries.MOB_EFFECT, Terrafront.MOD_ID);

    public static final DeferredHolder<MobEffect, MobEffect> COMBAT_STIM = MOB_EFFECTS.register(
            "combat_stim",
            () -> new StimMobEffect(MobEffectCategory.BENEFICIAL, 0xD93838)
                    .addAttributeModifier(
                            Attributes.MAX_HEALTH,
                            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "combat_stim_max_health"),
                            StimConstants.STIM_MAX_HEALTH_COST,
                            AttributeModifier.Operation.ADD_VALUE
                    )
    );

    public static final DeferredHolder<MobEffect, MobEffect> ACROBATICS_STIM = MOB_EFFECTS.register(
            "acrobatics_stim",
            () -> new StimMobEffect(MobEffectCategory.BENEFICIAL, 0x22D3EE)
                    .addAttributeModifier(
                            Attributes.MAX_HEALTH,
                            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "acrobatics_stim_max_health"),
                            StimConstants.STIM_MAX_HEALTH_COST,
                            AttributeModifier.Operation.ADD_VALUE
                    )
    );

    public static final DeferredHolder<MobEffect, MobEffect> HEALING_STIM = MOB_EFFECTS.register(
            "healing_stim",
            () -> new StimMobEffect(MobEffectCategory.BENEFICIAL, 0x22C55E)
    );

    public static final DeferredHolder<MobEffect, MobEffect> STIM_USAGE = MOB_EFFECTS.register(
            "stim_usage",
            () -> new StimMobEffect(MobEffectCategory.NEUTRAL, 0xF59E0B)
    );

    public static final DeferredHolder<MobEffect, MobEffect> CRYO_FROZEN = MOB_EFFECTS.register(
            "cryo_frozen",
            () -> new CryoMobEffect(MobEffectCategory.HARMFUL, 0x7DD3FC)
                    .addAttributeModifier(
                            Attributes.MOVEMENT_SPEED,
                            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "cryo_frozen_speed"),
                            -1.0D,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    )
                    .addAttributeModifier(
                            Attributes.FLYING_SPEED,
                            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "cryo_frozen_flying_speed"),
                            -1.0D,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    )
                    .addAttributeModifier(
                            Attributes.JUMP_STRENGTH,
                            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "cryo_frozen_jump"),
                            -1.0D,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    )
                    .addAttributeModifier(
                            Attributes.ATTACK_SPEED,
                            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "cryo_frozen_attack_speed"),
                            -1.0D,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    )
    );

    public static final DeferredHolder<MobEffect, MobEffect> CRYO_CHILLED = MOB_EFFECTS.register(
            "cryo_chilled",
            () -> new CryoMobEffect(MobEffectCategory.HARMFUL, 0xBAE6FD)
                    .addAttributeModifier(
                            Attributes.MOVEMENT_SPEED,
                            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "cryo_chilled_speed"),
                            CryoFreezeHandler.CHILL_SPEED_MODIFIER,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    )
                    .addAttributeModifier(
                            Attributes.FLYING_SPEED,
                            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "cryo_chilled_flying_speed"),
                            CryoFreezeHandler.CHILL_SPEED_MODIFIER,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                    )
    );

    private TerrafrontMobEffects() {
    }
}
