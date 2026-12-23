package com.terrafront.client.renderer;

import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;

import java.util.function.Consumer;

/**
 * Client-only renderer registration bridge for {@link com.terrafront.item.EmplacementBlockItem}
 * so the common item class never references client renderer types on dedicated servers.
 */
public final class EmplacementBlockItemClientBridge {

    private EmplacementBlockItemClientBridge() {
    }

    public static void acceptGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        consumer.accept(new GeoRenderProvider() {
            private EmplacementBlockItemRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getGeoItemRenderer() {
                if (this.renderer == null) {
                    this.renderer = new EmplacementBlockItemRenderer();
                }
                return this.renderer;
            }
        });
    }
}
