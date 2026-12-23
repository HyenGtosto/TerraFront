package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.projectile.CannonBombEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class CannonBombModel extends DefaultedEntityGeoModel<CannonBombEntity> {

    public CannonBombModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "cannon_bomb"));
    }
}
