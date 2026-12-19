package com.warfront.client.renderer;

import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;

import java.util.function.Consumer;

/**
 * Client-only renderer registration bridge for {@link com.warfront.item.PillagerJavelinItem}
 * so the common item class never references client renderer types on dedicated servers.
 */
public final class PillagerJavelinClientBridge {

    private PillagerJavelinClientBridge() {
    }

    public static void acceptGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        consumer.accept(new GeoRenderProvider() {
            private PillagerJavelinItemRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getGeoItemRenderer() {
                if (this.renderer == null) {
                    this.renderer = new PillagerJavelinItemRenderer();
                }
                return this.renderer;
            }
        });
    }
}
