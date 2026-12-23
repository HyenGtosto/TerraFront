package com.terrafront.client.events;

import com.terrafront.effect.TerrafrontMobEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;

/**
 * Client-side input locks for survival/adventure players affected by {@link TerrafrontMobEffects#CRYO_FROZEN}.
 * Leaves camera look free while blocking movement, jumping, sneaking, attacks, and interactions.
 */
public final class CryoClientHandler {

    private CryoClientHandler() {
    }

    private static boolean isPlayerFrozen(Player player) {
        return player != null
                && !player.isCreative()
                && !player.isSpectator()
                && player.hasEffect(TerrafrontMobEffects.CRYO_FROZEN);
    }

    public static void onMovementInputUpdate(MovementInputUpdateEvent event) {
        if (!isPlayerFrozen(event.getEntity())) {
            return;
        }
        Input input = event.getInput();
        input.forwardImpulse = 0.0F;
        input.leftImpulse = 0.0F;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
    }

    public static void onInteractionKeyMappingTriggered(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!isPlayerFrozen(mc.player)) {
            return;
        }
        event.setSwingHand(false);
        event.setCanceled(true);
    }
}
