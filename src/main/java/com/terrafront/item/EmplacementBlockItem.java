package com.terrafront.item;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.function.Consumer;

/**
 * BlockItem for heavy GeckoLib emplacement blocks (mortars and ballistas)
 * rendered in 3D inside inventories, hands, and world drops.
 */
public class EmplacementBlockItem extends BlockItem implements GeoItem {

    private final String geoName;
    private final String textureName;
    private final boolean isMortar;
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public EmplacementBlockItem(
            Block block,
            String geoName,
            String textureName,
            boolean isMortar,
            Properties properties) {
        super(block, properties);
        this.geoName = geoName;
        this.textureName = textureName;
        this.isMortar = isMortar;
    }

    public String getGeoName() {
        return this.geoName;
    }

    public String getTextureName() {
        return this.textureName;
    }

    public boolean isMortar() {
        return this.isMortar;
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            com.terrafront.client.renderer.EmplacementBlockItemClientBridge.acceptGeoRenderer(consumer);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // Static 3D emplacement item model
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
