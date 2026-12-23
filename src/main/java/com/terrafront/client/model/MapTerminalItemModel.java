package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.item.MapTerminalItem;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.GeoModel;

/**
 * Isolated GeckoLib model for the 3D handheld {@link MapTerminalItem} with programmatically
 * animated 1:1 to 16:9 {@code main_body} scale, {@code left_edge}/{@code right_edge} slide,
 * and physical top-bezel button press depth applied strictly in floating UI context.
 */
public class MapTerminalItemModel extends GeoModel<MapTerminalItem> {
    public static final float EDGE_SLIDE_DISTANCE = 4.62F;
    public static final float BODY_EXTEND_SCALE_DELTA = 0.77F;
    public static final float BUTTON_PRESS_DEPTH_Z = 0.2F;
    public static final float BUTTON_PRESS_SINK_Y = 0.08F;
    public static final float BUTTON_PRESS_SCALE_DELTA = 0.06F;

    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "geo/item/map_terminal_handheld.geo.json");
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "textures/item/map_terminal_handheld.png");
    private static final ResourceLocation ANIMATION =
            ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "animations/item/map_terminal_handheld.animation.json");

    private static float extendFactor = 0.0F;
    private static float mapButtonPress = 0.0F;
    private static float intelButtonPress = 0.0F;
    private static float factionButtonPress = 0.0F;

    private BakedGeoModel activeClone;

    /** Sets the raw extend factor (unclamped so {@code easeOutBack}/{@code easeInBack} overshoot cleanly). */
    public static void setExtendFactor(float factor) {
        extendFactor = factor;
    }

    public static float getExtendFactor() {
        return extendFactor;
    }

    public static void setButtonPressProgress(float mapPress, float intelPress, float factionPress) {
        mapButtonPress = mapPress;
        intelButtonPress = intelPress;
        factionButtonPress = factionPress;
    }

    @Override
    public ResourceLocation getModelResource(MapTerminalItem animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(MapTerminalItem animatable) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(MapTerminalItem animatable) {
        return ANIMATION;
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

    @Override
    public void setCustomAnimations(MapTerminalItem animatable, long instanceId, AnimationState<MapTerminalItem> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);
        ItemDisplayContext perspective = animationState.getData(DataTickets.ITEM_RENDER_PERSPECTIVE);
        boolean isFloatingUi = (perspective == ItemDisplayContext.NONE);
        float factor = isFloatingUi ? extendFactor : 0.0F;

        GeoBone mainBody = getAnimationProcessor().getBone("main_body");
        if (mainBody != null) {
            mainBody.setScaleX(1.0F + BODY_EXTEND_SCALE_DELTA * factor);
        }
        float slide = EDGE_SLIDE_DISTANCE * factor;
        GeoBone leftEdge = getAnimationProcessor().getBone("left_edge");
        if (leftEdge != null) {
            // In GeckoLib RenderedSpace, left_edge sits at +X; RenderUtil translates by -bone.getPosX()/16.
            leftEdge.setPosX(-slide);
        }
        GeoBone rightEdge = getAnimationProcessor().getBone("right_edge");
        if (rightEdge != null) {
            rightEdge.setPosX(slide);
        }

        applyButtonPress("map_button", isFloatingUi ? mapButtonPress : 0.0F);
        applyButtonPress("intel_button", isFloatingUi ? intelButtonPress : 0.0F);
        applyButtonPress("faction_button", isFloatingUi ? factionButtonPress : 0.0F);
    }

    private void applyButtonPress(String boneName, float press) {
        GeoBone bone = getAnimationProcessor().getBone(boneName);
        if (bone != null) {
            bone.setPosZ(BUTTON_PRESS_DEPTH_Z * press);
            bone.setPosY(-BUTTON_PRESS_SINK_Y * press);
            float s = 1.0F - BUTTON_PRESS_SCALE_DELTA * press;
            bone.setScaleX(s);
            bone.setScaleY(s);
        }
    }
}
