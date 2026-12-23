package com.terrafront.entity.vehicle;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 6-seat Pillager Assault Boat spawned along river channels in high-resistance (>= 50%) regions.
 * Slot 0 (bow) mounts a permanently-deployed Rapidbow; slots 1-4 hold flanking Marksmen;
 * slot 5 (stern) holds an elevated Cannoneer.
 */
public class PillagerAssaultBoatEntity extends AbstractPillagerBoatEntity {

    private static final Vec3[] SEAT_OFFSETS = {
            new Vec3(0.0D, 1.05D, 2.625D),
            new Vec3(0.9375D, 0.45D, 0.875D),
            new Vec3(-0.9375D, 0.45D, 0.875D),
            new Vec3(0.9375D, 0.45D, -0.875D),
            new Vec3(-0.9375D, 0.45D, -0.875D),
            new Vec3(0.0D, 0.45D, -2.4375D)
    };

    public PillagerAssaultBoatEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 120.0D)
                .add(Attributes.ARMOR, 6.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.24D)
                .add(Attributes.FOLLOW_RANGE, 36.0D);
    }

    @Override
    public int getMaxPassengers() {
        return 6;
    }

    @Override
    protected Vec3[] getSeatOffsets() {
        return SEAT_OFFSETS;
    }

    @Override
    protected double getCruiseSpeed() {
        return 0.11D;
    }
}
