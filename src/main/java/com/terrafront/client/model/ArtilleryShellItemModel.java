package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.item.ArtilleryShellItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/**
 * Reuses an isolated clone of {@code high_explosive_shell.geo.json} and selects the matching
 * entity shell texture so flying artillery projectiles never rotate inventory/dropped shell items.
 */
public class ArtilleryShellItemModel extends DefaultedEntityGeoModel<ArtilleryShellItem> {

    private static final ResourceLocation HE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "textures/entity/high_explosive_shell.png");
    private static final ResourceLocation INCENDIARY_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "textures/entity/incendiary_shell.png");
    private static final ResourceLocation AIRBURST_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "textures/entity/airburst_shell.png");
    private static final ResourceLocation SMOKE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "textures/entity/smoke_shell.png");
    private static final ResourceLocation CRYO_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "textures/entity/cryo_shell.png");

    private BakedGeoModel activeClone;

    public ArtilleryShellItemModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "high_explosive_shell"));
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

    @Override
    public BakedGeoModel getBakedModel(ResourceLocation location) {
        BakedGeoModel source = GeckoLibCache.getBakedModels().get(location);
        if (source == null) {
            return super.getBakedModel(location);
        }

        BakedGeoModel clone = IsolatedGeoModelCache.getOrClone(location, source, null);
        if (clone != this.activeClone) {
            getAnimationProcessor().setActiveModel(clone);
            this.activeClone = clone;
        }
        return clone;
    }
}
