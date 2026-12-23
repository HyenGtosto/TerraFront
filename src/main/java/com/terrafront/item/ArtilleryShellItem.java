package com.terrafront.item;

import com.terrafront.block.entity.LoadedShellType;
import net.minecraft.world.item.Item;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.function.Consumer;

/**
 * Artillery shell item rendered in 3D via GeckoLib using the projectile geometry and per-shell texture.
 */
public class ArtilleryShellItem extends Item implements GeoItem {

    private final LoadedShellType shellType;
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public ArtilleryShellItem(LoadedShellType shellType, Properties properties) {
        super(properties);
        this.shellType = shellType;
    }

    public LoadedShellType getShellType() {
        return this.shellType;
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            com.terrafront.client.renderer.ArtilleryShellClientBridge.acceptGeoRenderer(consumer);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // Static 3D artillery shell model
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
