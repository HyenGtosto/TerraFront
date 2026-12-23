package com.terrafront.core;

import java.util.Locale;
import java.util.Optional;
import net.minecraft.network.chat.Component;

/**
 * Independent Terrafront strategic difficulty levels, decoupled from Minecraft's vanilla difficulty.
 * Each level supplies an integer modifier ({@code -1}, {@code 0}, {@code +1}) consumed by
 * {@link TerrafrontDifficultyHelper} to scale war timers, AI siege limits/cooldowns, and squad sizes.
 */
public enum TerrafrontDifficulty {
    RELAXED(0, "relaxed", -1),
    NORMAL(1, "normal", 0),
    AGGRESSIVE(2, "aggressive", 1);

    private final int id;
    private final String commandName;
    private final int modifier;

    TerrafrontDifficulty(int id, String commandName, int modifier) {
        this.id = id;
        this.commandName = commandName;
        this.modifier = modifier;
    }

    public int id() {
        return id;
    }

    public String commandName() {
        return commandName;
    }

    public int modifier() {
        return modifier;
    }

    public Component displayName() {
        return Component.translatable("difficulty.terrafront." + commandName);
    }

    public static TerrafrontDifficulty byId(int id) {
        for (TerrafrontDifficulty difficulty : values()) {
            if (difficulty.id == id) {
                return difficulty;
            }
        }
        return NORMAL;
    }

    public static Optional<TerrafrontDifficulty> byCommandName(String commandName) {
        if (commandName == null) {
            return Optional.empty();
        }
        String normalized = commandName.toLowerCase(Locale.ROOT);
        for (TerrafrontDifficulty difficulty : values()) {
            if (difficulty.commandName.equals(normalized)) {
                return Optional.of(difficulty);
            }
        }
        return Optional.empty();
    }
}
