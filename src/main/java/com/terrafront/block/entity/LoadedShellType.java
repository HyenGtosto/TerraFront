package com.terrafront.block.entity;

import com.terrafront.item.TerrafrontItems;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public enum LoadedShellType {
    NONE(0, Component.translatable("screen.terrafront.friendly_mortar.chamber_empty")),
    HE(1, Component.translatable("item.terrafront.he_artillery_shell")),
    INCENDIARY(2, Component.translatable("item.terrafront.incendiary_artillery_shell")),
    AIRBURST(3, Component.translatable("item.terrafront.airburst_artillery_shell")),
    SMOKE(4, Component.translatable("item.terrafront.smoke_artillery_shell")),
    CRYO(5, Component.translatable("item.terrafront.cryo_artillery_shell"));

    private final int id;
    private final Component displayName;

    LoadedShellType(int id, Component displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public int getId() {
        return id;
    }

    public Component getDisplayName() {
        return displayName;
    }

    public static LoadedShellType fromId(int id) {
        for (LoadedShellType type : values()) {
            if (type.id == id) {
                return type;
            }
        }
        return NONE;
    }

    public static LoadedShellType fromItem(Item item) {
        if (item == TerrafrontItems.HE_ARTILLERY_SHELL.get()) {
            return HE;
        } else if (item == TerrafrontItems.INCENDIARY_ARTILLERY_SHELL.get()) {
            return INCENDIARY;
        } else if (item == TerrafrontItems.AIRBURST_ARTILLERY_SHELL.get()) {
            return AIRBURST;
        } else if (item == TerrafrontItems.SMOKE_ARTILLERY_SHELL.get()) {
            return SMOKE;
        } else if (item == TerrafrontItems.CRYO_ARTILLERY_SHELL.get()) {
            return CRYO;
        }
        return NONE;
    }

    public ItemStack createRepresentativeStack() {
        return switch (this) {
            case HE -> new ItemStack(TerrafrontItems.HE_ARTILLERY_SHELL.get());
            case INCENDIARY -> new ItemStack(TerrafrontItems.INCENDIARY_ARTILLERY_SHELL.get());
            case AIRBURST -> new ItemStack(TerrafrontItems.AIRBURST_ARTILLERY_SHELL.get());
            case SMOKE -> new ItemStack(TerrafrontItems.SMOKE_ARTILLERY_SHELL.get());
            case CRYO -> new ItemStack(TerrafrontItems.CRYO_ARTILLERY_SHELL.get());
            case NONE -> ItemStack.EMPTY;
        };
    }
}
