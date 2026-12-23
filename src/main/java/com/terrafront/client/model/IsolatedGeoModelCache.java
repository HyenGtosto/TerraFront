package com.terrafront.client.model;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animation.state.BoneSnapshot;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Maintains isolated {@link BakedGeoModel} clones with independent mutable {@link GeoBone} trees
 * for 3D {@code GeoItem} renderers so placed blocks and flying projectiles never bleed bone
 * rotations or visibility flags into inventory or world-drop items.
 *
 * <p>Reuses immutable {@code GeoCube} geometry lists and automatically rebuilds whenever
 * {@code GeckoLibCache} replaces the source {@link BakedGeoModel} instance (e.g. {@code F3+T}).
 */
public final class IsolatedGeoModelCache {

    private record Entry(BakedGeoModel source, BakedGeoModel isolated) {
    }

    private static final Map<ResourceLocation, Entry> CACHE = new HashMap<>();

    private IsolatedGeoModelCache() {
    }

    public static void clear() {
        CACHE.clear();
    }

    public static BakedGeoModel getOrClone(
            ResourceLocation location,
            BakedGeoModel source,
            @Nullable Consumer<BakedGeoModel> onCloned) {
        Entry existing = CACHE.get(location);
        if (existing != null && existing.source() == source) {
            return existing.isolated();
        }

        List<GeoBone> topLevelClones = new ArrayList<>(source.topLevelBones().size());
        for (GeoBone root : source.topLevelBones()) {
            topLevelClones.add(cloneBoneTree(root, null));
        }

        BakedGeoModel clone = new BakedGeoModel(topLevelClones, source.properties());
        if (onCloned != null) {
            onCloned.accept(clone);
        }
        CACHE.put(location, new Entry(source, clone));
        return clone;
    }

    private static GeoBone cloneBoneTree(GeoBone src, @Nullable GeoBone parent) {
        GeoBone copy = new GeoBone(
                parent,
                src.getName(),
                src.getMirror(),
                src.getInflate(),
                src.shouldNeverRender(),
                src.getReset()
        );
        copy.getCubes().addAll(src.getCubes());
        copy.updatePivot(src.getPivotX(), src.getPivotY(), src.getPivotZ());

        BoneSnapshot init = src.getInitialSnapshot();
        if (init != null) {
            copy.updateRotation(init.getRotX(), init.getRotY(), init.getRotZ());
            copy.updatePosition(init.getOffsetX(), init.getOffsetY(), init.getOffsetZ());
            copy.updateScale(init.getScaleX(), init.getScaleY(), init.getScaleZ());
        } else {
            copy.updateRotation(src.getRotX(), src.getRotY(), src.getRotZ());
            copy.updatePosition(src.getPosX(), src.getPosY(), src.getPosZ());
            copy.updateScale(src.getScaleX(), src.getScaleY(), src.getScaleZ());
        }

        copy.setHidden(false);
        copy.setChildrenHidden(false);
        copy.saveInitialSnapshot();

        for (GeoBone child : src.getChildBones()) {
            copy.getChildBones().add(cloneBoneTree(child, copy));
        }
        return copy;
    }
}
