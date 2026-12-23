package com.terrafront.item;

import com.terrafront.map.MapViewType;
import com.terrafront.network.RequestRegionMapPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.client.GeoRenderProvider;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.function.Consumer;

/**
 * 3D handheld scout Map Terminal with a live embedded radar screen and animated side-wing UI.
 */
public class MapTerminalItem extends Item implements GeoItem {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public MapTerminalItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide() && net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            com.terrafront.client.renderer.MapTerminalClientBridge.notifyTerminalUsed(hand);
        }
        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
            RequestRegionMapPayload.sendSnapshot(serverPlayer, MapViewType.SCOUT, true);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override
    public void createGeoRenderer(Consumer<GeoRenderProvider> consumer) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            com.terrafront.client.renderer.MapTerminalClientBridge.acceptGeoRenderer(consumer);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // Side-wing slide animation is driven programmatically inside MapTerminalItemModel.
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }
}
