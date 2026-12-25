package com.terrafront.client.gui;

import com.terrafront.block.entity.BuildingCoreBlockEntity;
import com.terrafront.menu.BuildingCoreMenu;
import com.terrafront.network.SalvageBuildingCorePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 5-slot food-fuel operation timer and salvage screen for player Building Cores.
 */
public class BuildingCoreScreen extends AbstractContainerScreen<BuildingCoreMenu> {

    private Button salvageButton;

    public BuildingCoreScreen(BuildingCoreMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 176;
        this.imageHeight = 166;
        this.titleLabelX = 8;
        this.titleLabelY = 6;
        this.inventoryLabelX = 8;
        this.inventoryLabelY = 72;
    }

    @Override
    protected void init() {
        super.init();
        this.salvageButton = Button.builder(
                        Component.translatable("gui.terrafront.building_core.salvage"),
                        btn -> {
                            btn.active = false;
                            PacketDistributor.sendToServer(new SalvageBuildingCorePayload(this.menu.getCorePos()));
                        })
                .bounds(this.leftPos + 104, this.topPos + 53, 64, 18)
                .build();
        this.addRenderableWidget(this.salvageButton);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // Outer beveled panel
        g.fill(x, y, x + this.imageWidth, y + this.imageHeight, 0xFF2B2F36);
        g.fill(x + 1, y + 1, x + this.imageWidth - 1, y + this.imageHeight - 1, 0xFF3E444D);
        g.fill(x + 2, y + 2, x + this.imageWidth - 2, y + this.imageHeight - 2, 0xFFC6C6C6);
        // Header strip
        g.fill(x + 4, y + 4, x + this.imageWidth - 4, y + 17, 0xFF263238);

        // 5 food-fuel slot frames (matches menu slots at 44 + i*18, 34)
        for (int i = 0; i < BuildingCoreMenu.FOOD_SLOT_COUNT; i++) {
            int sx = x + 43 + i * 18;
            int sy = y + 33;
            g.fill(sx, sy, sx + 18, sy + 18, 0xFF373737);
            g.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0xFF8B8B8B);
        }

        // Player inventory slots background
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int sx = x + 7 + col * 18;
                int sy = y + 83 + row * 18;
                g.fill(sx, sy, sx + 18, sy + 18, 0xFF373737);
                g.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0xFF8B8B8B);
            }
        }
        for (int col = 0; col < 9; col++) {
            int sx = x + 7 + col * 18;
            int sy = y + 141;
            g.fill(sx, sy, sx + 18, sy + 18, 0xFF373737);
            g.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0xFF8B8B8B);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(this.font, this.title, this.titleLabelX, this.titleLabelY, 0xFFEFEFEF, false);
        g.drawString(this.font, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY, 0xFF404040, false);

        int phase = this.menu.getPhase();
        int maxOpTicks = Math.max(0, this.menu.getMaxOperationTicks());
        Component status;
        int statusColor;
        if (phase == BuildingCoreBlockEntity.PHASE_BLUEPRINT) {
            boolean valid = this.menu.isPlacementValid();
            status = Component.translatable(valid
                    ? "gui.terrafront.building_core.status.blueprint_ready"
                    : "gui.terrafront.building_core.status.blueprint_blocked");
            statusColor = valid ? 0xFF1E7E5F : 0xFFA62626;
        } else if (phase == BuildingCoreBlockEntity.PHASE_BUILDING) {
            status = Component.translatable("gui.terrafront.building_core.status.building");
            statusColor = 0xFF1C6BA0;
        } else if (this.menu.isDeactivated()) {
            status = Component.translatable("gui.terrafront.building_core.status.deactivated");
            statusColor = 0xFFA62626;
        } else if (maxOpTicks <= 0) {
            status = Component.translatable("gui.terrafront.building_core.status.offline_no_food");
            statusColor = 0xFFA62626;
        } else {
            status = Component.translatable("gui.terrafront.building_core.status.operational");
            statusColor = 0xFF217A3C;
        }
        g.drawString(this.font, status, 8, 20, statusColor, false);

        String timeStr = formatDuration(maxOpTicks);
        Component timeComp = Component.translatable("gui.terrafront.building_core.time_remaining", timeStr);
        g.drawString(this.font, timeComp, 168 - this.font.width(timeComp), 20,
                maxOpTicks > 0 ? 0xFF217A3C : 0xFF555555, false);

        int expected = this.menu.getExpectedGuards();
        if (expected > 0 && phase == BuildingCoreBlockEntity.PHASE_BUILT) {
            int respawn = this.menu.getRespawnTicksRemaining();
            if (respawn > 0) {
                g.drawString(this.font,
                        Component.translatable("gui.terrafront.building_core.respawn", (respawn + 19) / 20),
                        8, 57, 0xFF8C3B00, false);
            } else {
                g.drawString(this.font,
                        Component.translatable("gui.terrafront.building_core.guards", this.menu.getAliveGuards(), expected),
                        8, 57, 0xFF217A3C, false);
            }
        } else {
            g.drawString(this.font,
                    Component.translatable("gui.terrafront.building_core.food_hint"),
                    8, 57, 0xFF555555, false);
        }
    }

    private static String formatDuration(int ticks) {
        int totalSec = Math.max(0, ticks / 20);
        int hours = totalSec / 3600;
        int minutes = (totalSec % 3600) / 60;
        int seconds = totalSec % 60;
        if (hours > 0) {
            return String.format("%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format("%02d:%02d", minutes, seconds);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        this.renderTooltip(g, mouseX, mouseY);
    }
}
