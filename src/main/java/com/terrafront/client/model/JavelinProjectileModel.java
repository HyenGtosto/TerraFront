package com.terrafront.client.model;

import com.terrafront.Terrafront;
import com.terrafront.entity.projectile.JavelinProjectileEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

public class JavelinProjectileModel extends DefaultedEntityGeoModel<JavelinProjectileEntity> {

    public JavelinProjectileModel() {
        super(ResourceLocation.fromNamespaceAndPath(Terrafront.MOD_ID, "javelin_projectile"));
    }
}
