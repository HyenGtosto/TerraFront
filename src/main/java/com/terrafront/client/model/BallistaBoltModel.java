package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.projectile.BallistaBoltEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class BallistaBoltModel extends DefaultedEntityGeoModel<BallistaBoltEntity> {

    public BallistaBoltModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "ballista_bolt"));
    }
}
