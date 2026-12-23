package com.terrafront.entity.vehicle;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 4-seat Pillager Patrol Boat spawned along river channels in low-resistance (< 50%) regions.
 */
public class PillagerPatrolBoatEntity extends AbstractPillagerBoatEntity {

    // Seat offsets mapped to pillager_patrol_boat.geo.json benches (bow +Z, port +X)
    private static final Vec3[] SEAT_OFFSETS = {
            new Vec3(0.0D, 0.45D, 2.25D),
            new Vec3(0.875D, 0.45D, 0.125D),
            new Vec3(-0.875D, 0.45D, 0.125D),
            new Vec3(0.0D, 0.45D, -2.0D)
    };

    public PillagerPatrolBoatEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 80.0D)
                .add(Attributes.ARMOR, 4.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.28D)
                .add(Attributes.FOLLOW_RANGE, 32.0D);
    }

    @Override
    public int getMaxPassengers() {
        return 4;
    }

    @Override
    protected Vec3[] getSeatOffsets() {
        return SEAT_OFFSETS;
    }

    @Override
    protected double getCruiseSpeed() {
        return 0.13D;
    }
}
