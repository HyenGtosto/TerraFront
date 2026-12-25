package com.terrafront.menu;

import com.terrafront.block.BuildingCoreType;
import com.terrafront.block.entity.BuildingCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 5-slot dynamic food-fuel and salvage UI menu for player Building Cores.
 */
public class BuildingCoreMenu extends AbstractContainerMenu {

    public static final int FOOD_SLOT_COUNT = BuildingCoreBlockEntity.FOOD_SLOTS;

    private final Container container;
    private final ContainerData data;
    private final BlockPos corePos;

    public BuildingCoreMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf data) {
        this(containerId, playerInventory, new SimpleContainer(FOOD_SLOT_COUNT), new SimpleContainerData(11), data.readBlockPos());
    }

    public BuildingCoreMenu(int containerId, Inventory playerInventory) {
        this(containerId, playerInventory, new SimpleContainer(FOOD_SLOT_COUNT), new SimpleContainerData(11), BlockPos.ZERO);
    }

    public BuildingCoreMenu(int containerId, Inventory playerInventory, BuildingCoreBlockEntity be, ContainerData data) {
        this(containerId, playerInventory, be, data, be.getBlockPos());
    }

    public BuildingCoreMenu(int containerId, Inventory playerInventory, Container container, ContainerData data, BlockPos corePos) {
        super(TerrafrontMenus.BUILDING_CORE_MENU.get(), containerId);
        checkContainerSize(container, FOOD_SLOT_COUNT);
        checkContainerDataCount(data, 11);
        this.container = container;
        this.data = data;
        this.corePos = corePos;

        // 5 food-fuel slots in a horizontal row
        for (int i = 0; i < FOOD_SLOT_COUNT; i++) {
            this.addSlot(new Slot(container, i, 44 + i * 18, 34) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return BuildingCoreBlockEntity.isValidFoodFuel(stack);
                }
            });
        }

        // Player inventory (3x9)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(playerInventory, col + row * 9 + 9, 8 + col * 18, 84 + row * 18));
            }
        }
        // Hotbar
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInventory, col, 8 + col * 18, 142));
        }

        this.addDataSlots(data);
    }

    public BlockPos getCorePos() {
        return corePos;
    }

    public int getPhase() { return data.get(0); }

    public int getOperationTicksRemaining() {
        int low = data.get(1) & 0xFFFF;
        int high = data.get(2);
        return (high << 16) | low;
    }

    public int getMaxOperationTicks() {
        int low = data.get(3) & 0xFFFF;
        int high = data.get(4);
        return (high << 16) | low;
    }

    public boolean isDeactivated() { return data.get(5) == 1; }
    public boolean isPlacementValid() { return data.get(6) == 1; }
    public int getRespawnTicksRemaining() { return data.get(7); }
    public int getAliveGuards() { return data.get(8); }
    public int getExpectedGuards() { return data.get(9); }
    public BuildingCoreType getCoreType() { return BuildingCoreType.byOrdinal(data.get(10)); }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack result = ItemStack.EMPTY;
        Slot slot = this.slots.get(index);
        if (slot != null && slot.hasItem()) {
            ItemStack stack = slot.getItem();
            result = stack.copy();
            if (index < FOOD_SLOT_COUNT) {
                if (!this.moveItemStackTo(stack, FOOD_SLOT_COUNT, this.slots.size(), true)) {
                    return ItemStack.EMPTY;
                }
            } else {
                if (BuildingCoreBlockEntity.isValidFoodFuel(stack)) {
                    if (!this.moveItemStackTo(stack, 0, FOOD_SLOT_COUNT, false)) {
                        return ItemStack.EMPTY;
                    }
                } else {
                    return ItemStack.EMPTY;
                }
            }
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
        }
        return result;
    }

    @Override
    public boolean stillValid(Player player) {
        return container.stillValid(player);
    }
}
