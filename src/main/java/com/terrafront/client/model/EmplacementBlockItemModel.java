package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.item.EmplacementBlockItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.model.DefaultedBlockGeoModel;

/**
 * Resolves isolated 3D GeckoLib block geometry clones, textures, and animation resources for
 * mortar and ballista {@link EmplacementBlockItem}s so placed blocks never affect item poses.
 */
public class EmplacementBlockItemModel extends DefaultedBlockGeoModel<EmplacementBlockItem> {

    private BakedGeoModel activeClone;

    public EmplacementBlockItemModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "pillager_mortar"));
    }

    @Override
    public ResourceLocation getModelResource(EmplacementBlockItem animatable) {
        return ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "geo/block/" + animatable.getGeoName() + ".geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(EmplacementBlockItem animatable) {
        return ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "textures/block/" + animatable.getTextureName() + ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(EmplacementBlockItem animatable) {
        return ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "animations/block/" + animatable.getGeoName() + ".animation.json");
    }

    @Override
    public BakedGeoModel getBakedModel(ResourceLocation location) {
        BakedGeoModel source = GeckoLibCache.getBakedModels().get(location);
        if (source == null) {
            return super.getBakedModel(location);
        }

        boolean isMortar = location.getPath().contains("mortar");
        BakedGeoModel clone = IsolatedGeoModelCache.getOrClone(
                location,
                source,
                isMortar
                        ? model -> model.getBone("Cannon").ifPresent(cannon -> {
                            cannon.setRotX((float) Math.toRadians(45.0F));
                            cannon.saveInitialSnapshot();
                        })
                        : null
        );

        if (clone != this.activeClone) {
            getAnimationProcessor().setActiveModel(clone);
            this.activeClone = clone;
        }
        return clone;
    }
}
