package com.terrafront.client.renderer;

import com.terrafront.client.map.HandheldTerminalAnimator;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.world.InteractionHand;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;

import java.util.function.Consumer;

/**
 * Client-only renderer and animation bridge for {@link com.terrafront.item.MapTerminalItem}
 * so the common item class never references client types on dedicated servers.
 */
public final class MapTerminalClientBridge {

    private MapTerminalClientBridge() {
    }

    public static void notifyTerminalUsed(InteractionHand hand) {
        HandheldTerminalAnimator.notifyHandUsed(hand);
    }

    public static void acceptGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        consumer.accept(new GeoRenderProvider() {
            private MapTerminalItemRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getGeoItemRenderer() {
                if (this.renderer == null) {
                    this.renderer = new MapTerminalItemRenderer();
                }
                return this.renderer;
            }
        });
    }
}
