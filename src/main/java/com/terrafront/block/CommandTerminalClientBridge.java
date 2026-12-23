package com.terrafront.block;

import net.minecraft.core.BlockPos;

import java.util.function.Consumer;

/**
 * Dedicated-server-safe client callback bridge for Command Terminal interactions.
 * Keeps client camera/screen classes out of shared block classloading.
 */
public final class CommandTerminalClientBridge {
    private static volatile Consumer<BlockPos> onTerminalOpened = pos -> {};

    private CommandTerminalClientBridge() {
    }

    public static void registerClientHooks(Consumer<BlockPos> onOpened) {
        onTerminalOpened = onOpened != null ? onOpened : pos -> {};
    }

    public static void notifyTerminalOpened(BlockPos masterPos) {
        if (masterPos != null) {
            onTerminalOpened.accept(masterPos);
        }
    }
}
