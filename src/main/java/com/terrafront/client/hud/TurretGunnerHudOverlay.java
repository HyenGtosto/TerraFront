package com.terrafront.client.hud;

import com.terrafront.block.entity.AbstractPlayerFortificationBlockEntity;
import com.terrafront.block.entity.FriendlyBallistaBlockEntity;
import com.terrafront.block.entity.FriendlyMortarBlockEntity;
import com.terrafront.block.entity.LoadedShellType;
import com.terrafront.block.entity.TurretControlMath;
import com.terrafront.client.events.TurretControlClientHandler;
import com.terrafront.entity.EmplacementSeatEntity;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Locale;

/**
 * Compact bottom-center tactical readout rendered only while mounted on a Friendly Mortar or Ballista.
 */
public final class TurretGunnerHudOverlay {

    private TurretGunnerHudOverlay() {
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.options.hideGui) {
            return;
        }
        if (!(player.getVehicle() instanceof EmplacementSeatEntity seat) || !seat.isAlive()) {
            return;
        }

        BlockEntity be = mc.level.getBlockEntity(seat.getTurretPos());
        if (!(be instanceof AbstractPlayerFortificationBlockEntity turret)) {
            return;
        }

        Font font = mc.font;
        boolean isMortar = seat.isMortar();
        int screenWidth = graphics.guiWidth();
        int screenHeight = graphics.guiHeight();
        int centerX = screenWidth / 2;
        int baseY = screenHeight - 62;

        // Line 1: Ammo & Firing Status
        Component statusText;
        int statusColor;
        if (turret.isDeactivated()) {
            statusText = Component.translatable("hud.terrafront.turret.offline");
            statusColor = 0xFF5555;
        } else if (!turret.hasClientChamberedAmmo()) {
            statusText = Component.translatable("hud.terrafront.turret.no_ammo");
            statusColor = 0xFFAA44;
        } else if (!turret.isClientOperational()) {
            statusText = Component.translatable("hud.terrafront.turret.no_fuel");
            statusColor = 0xFFAA44;
        } else if (turret.getReloadCooldown() > 0) {
            String sec = String.format(Locale.ROOT, "%.1f", turret.getReloadCooldown() / 20.0F);
            statusText = Component.translatable("hud.terrafront.turret.reloading", sec);
            statusColor = 0xFFCC55;
        } else if (isMortar && turret instanceof FriendlyMortarBlockEntity mortar) {
            LoadedShellType shell = mortar.getCurrentLoadedShell();
            statusText = Component.translatable("hud.terrafront.turret.ready", shell.getDisplayName());
            statusColor = 0x66FF88;
        } else {
            statusText = Component.translatable("hud.terrafront.turret.ready", Component.translatable("item.terrafront.ballista_bolt"));
            statusColor = 0x66FF88;
        }

        // Line 2: Alignment & Range / Pitch Limit
        float yawDiff = Math.abs(Mth.degreesDifference(turret.getCurrentYaw(), turret.getTargetYaw()));
        float pitchDiff = Math.abs(turret.getCurrentPitch() - turret.getTargetPitch());
        float maxDiff = Math.max(yawDiff, pitchDiff);
        Component alignText = (maxDiff <= 1.2F)
                ? Component.translatable("hud.terrafront.turret.aligned")
                : Component.translatable("hud.terrafront.turret.turning", Math.round(maxDiff));
        int alignColor = (maxDiff <= 1.2F) ? 0x66FF88 : 0xFFE066;

        TurretControlMath.AimSolution sol = TurretControlClientHandler.getLastAimSolution();
        Component rangeText = Component.empty();
        int rangeColor = 0xDDDDDD;
        if (sol != null) {
            if (isMortar) {
                switch (sol.rangeStatus()) {
                    case IN_RANGE -> {
                        rangeText = Component.translatable("hud.terrafront.turret.in_range", Math.round(sol.horizontalDistance()));
                        rangeColor = 0x88EEFF;
                    }
                    case TOO_CLOSE -> {
                        rangeText = Component.translatable("hud.terrafront.turret.too_close");
                        rangeColor = 0xFF7766;
                    }
                    case TOO_FAR -> {
                        rangeText = Component.translatable("hud.terrafront.turret.too_far");
                        rangeColor = 0xFF7766;
                    }
                    case NO_TARGET -> {
                        rangeText = Component.translatable("hud.terrafront.turret.no_target");
                        rangeColor = 0xBBBBBB;
                    }
                }
            } else if (sol.pitchClamped() && turret instanceof FriendlyBallistaBlockEntity) {
                rangeText = Component.translatable("hud.terrafront.turret.pitch_limit");
                rangeColor = 0xFFAA44;
            }
        }

        Component line2 = rangeText.getString().isEmpty()
                ? alignText
                : Component.empty().append(alignText).append(Component.literal("  |  ")).append(rangeText);

        Component hintText = Component.translatable("hud.terrafront.turret.controls_hint");

        int w1 = font.width(statusText);
        int w2 = font.width(line2);
        int w3 = font.width(hintText);
        int boxWidth = Math.max(w1, Math.max(w2, w3)) + 16;
        int boxHeight = 36;
        int left = centerX - boxWidth / 2;
        int top = baseY - 12;

        graphics.fill(left, top, left + boxWidth, top + boxHeight, 0x88000000);
        graphics.drawCenteredString(font, statusText, centerX, top + 4, statusColor);

        if (rangeText.getString().isEmpty()) {
            graphics.drawCenteredString(font, alignText, centerX, top + 14, alignColor);
        } else {
            int totalW = w2;
            int drawX = centerX - totalW / 2;
            graphics.drawString(font, alignText, drawX, top + 14, alignColor, true);
            drawX += font.width(alignText);
            graphics.drawString(font, "  |  ", drawX, top + 14, 0x888888, true);
            drawX += font.width("  |  ");
            graphics.drawString(font, rangeText, drawX, top + 14, rangeColor, true);
        }

        graphics.drawCenteredString(font, hintText, centerX, top + 24, 0xCCCCCC);
    }
}
