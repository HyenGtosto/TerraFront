package com.terrafront.claim;

import net.minecraft.network.chat.Component;

import java.util.Optional;

/**
 * Two-stage player claim progression state stored on {@code RegionData.RegionState}.
 */
public enum ClaimStage {
    NONE(0, "none"),
    SEMI_OWNED(1, "semi_owned"),
    FULL_CLAIM(2, "full_claim");

    private final int id;
    private final String commandName;

    ClaimStage(int id, String commandName) {
        this.id = id;
        this.commandName = commandName;
    }

    public int id() {
        return id;
    }

    public String commandName() {
        return commandName;
    }

    public boolean isOwned() {
        return this != NONE;
    }

    public boolean isFullClaim() {
        return this == FULL_CLAIM;
    }

    public boolean isSemiOwned() {
        return this == SEMI_OWNED;
    }

    public Component displayName() {
        return Component.translatable("claim_stage.terrafront." + commandName);
    }

    public static ClaimStage byId(int id) {
        for (ClaimStage stage : values()) {
            if (stage.id == id) {
                return stage;
            }
        }
        return NONE;
    }

    public static Optional<ClaimStage> byCommandName(String name) {
        if (name == null) {
            return Optional.empty();
        }
        String normalized = name.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (normalized) {
            case "none", "unclaimed" -> Optional.of(NONE);
            case "semi", "semi_owned", "semi-owned" -> Optional.of(SEMI_OWNED);
            case "full", "full_claim", "full-claim" -> Optional.of(FULL_CLAIM);
            default -> Optional.empty();
        };
    }
}
