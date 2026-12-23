package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.projectile.FriendlyClusterBombletEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class FriendlyClusterBombletModel extends DefaultedEntityGeoModel<FriendlyClusterBombletEntity> {

    public FriendlyClusterBombletModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "cannon_bomb"));
    }
}
