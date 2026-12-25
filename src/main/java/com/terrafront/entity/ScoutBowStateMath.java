package com.terrafront.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Pure headless constants and math shared by Pillager Scout and Villager Spotter bow combat.
 */
public final class ScoutBowStateMath {

    public static final byte ARROW_MASK_NONE = 0;
    public static final byte ARROW_MASK_ALL = 0b111;

    public static final int PICK_UP_BOW_TICKS = 13;
    public static final int PICK_UP_BOW_GRAB_TICK = 5;
    public static final int PUT_BACK_BOW_TICKS = 13;
    public static final int PUT_BACK_BOW_STOW_TICK = 7;
    public static final int PUT_BACK_BOW_FAST_TICKS = 8;
    public static final int PUT_BACK_BOW_FAST_STOW_TICK = 4;
    public static final int PICK_ARROWS_TICKS = 11;
    public static final int PICK_ARROWS_SHOW_TICK = 4;
    public static final int SHOOT_SEQUENTIAL_TICKS = 42;
    public static final int SEQ_SHOT_1_TICK = 5;
    public static final int SEQ_SHOT_2_TICK = 19;
    public static final int SEQ_SHOT_3_TICK = 33;
    public static final int SHOOT_VOLLEY_TICKS = 20;
    public static final int VOLLEY_SHOT_TICK = 10;
    public static final float SEQUENTIAL_CHANCE = 0.75F;

    public static final double MELEE_ENTER_RANGE = 5.0D;
    public static final double BOW_REENTER_RANGE = 8.0D;
    public static final double BOW_MAX_RANGE = 24.0D;

    public static final float[] SCOUT_VOLLEY_PITCH_OFFSETS_DEG = {4.0F, 0.0F, -4.0F};
    public static final float[] SPOTTER_VOLLEY_PITCH_OFFSETS_DEG = {3.5F, 0.0F, -3.5F};

    private ScoutBowStateMath() {
    }

    public static byte arrowMaskAfterSequentialTick(int elapsedTick) {
        if (elapsedTick >= SEQ_SHOT_3_TICK) return 0b000;
        if (elapsedTick >= SEQ_SHOT_2_TICK) return 0b100;
        if (elapsedTick >= SEQ_SHOT_1_TICK) return 0b110;
        return ARROW_MASK_ALL;
    }

    public static boolean shouldPreferBow(double distance, boolean currentlyUsingBow) {
        if (distance <= MELEE_ENTER_RANGE) return false;
        if (distance >= BOW_REENTER_RANGE) return true;
        return currentlyUsingBow;
    }

    public static Vec3 rotateDirectionPitch(Vec3 dir, float pitchOffsetDeg) {
        double len = dir.length();
        if (len < 1.0E-6D) return new Vec3(0.0D, 0.0D, 1.0D);
        Vec3 n = dir.scale(1.0D / len);
        double horiz = Math.sqrt(n.x * n.x + n.z * n.z);
        double pitch = Math.atan2(n.y, horiz) + Math.toRadians(pitchOffsetDeg);
        pitch = Mth.clamp(pitch, -Math.toRadians(80.0D), Math.toRadians(80.0D));
        double cosP = Math.cos(pitch);
        if (horiz < 1.0E-6D) {
            return new Vec3(0.0D, Math.sin(pitch), cosP);
        }
        return new Vec3((n.x / horiz) * cosP, Math.sin(pitch), (n.z / horiz) * cosP);
    }
}
