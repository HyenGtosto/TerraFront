package com.warfront.client.model;

import com.warfront.Warfront;
import com.warfront.item.ArtilleryShellItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * Reuses {@code high_explosive_shell.geo.json} and selects the matching entity shell texture
 * for each {@link ArtilleryShellItem} variant rendered in inventory, hand, and world drops.
 */
public class ArtilleryShellItemModel extends DefaultedEntityGeoModel<ArtilleryShellItem> {

    private static final ResourceLocation HE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "textures/entity/high_explosive_shell.png");
    private static final ResourceLocation INCENDIARY_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "textures/entity/incendiary_shell.png");
    private static final ResourceLocation AIRBURST_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "textures/entity/airburst_shell.png");
    private static final ResourceLocation SMOKE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "textures/entity/smoke_shell.png");
    private static final ResourceLocation CRYO_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "textures/entity/cryo_shell.png");

    public ArtilleryShellItemModel() {
        super(ResourceLocation.fromNamespaceAndPath(Warfront.MOD_ID, "high_explosive_shell"));
    }

    @Override
    public ResourceLocation getTextureResource(ArtilleryShellItem animatable) {
        return switch (animatable.getShellType()) {
            case HE -> HE_TEXTURE;
            case INCENDIARY -> INCENDIARY_TEXTURE;
            case AIRBURST -> AIRBURST_TEXTURE;
            case SMOKE -> SMOKE_TEXTURE;
            case CRYO -> CRYO_TEXTURE;
            case NONE -> HE_TEXTURE;
        };
    }
}
