package com.terrafront.core;

import com.terrafront.Terrafront;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

public class TerrafrontWorldLogger {
    private static final String LOG_FILENAME = "terrafront_war_events.log";
    private static ExecutorService logExecutor;

    private static synchronized ExecutorService getExecutor() {
        if (logExecutor == null || logExecutor.isShutdown()) {
            logExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "Terrafront-EventLogger");
                t.setDaemon(true);
                return t;
            });
        }
        return logExecutor;
    }

    public static synchronized void flushAndShutdown() {
        if (logExecutor != null && !logExecutor.isShutdown()) {
            logExecutor.shutdown();
            try {
                if (!logExecutor.awaitTermination(3, TimeUnit.SECONDS)) {
                    logExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                logExecutor.shutdownNow();
                Thread.currentThread().interrupt();
            }
            logExecutor = null;
        }
    }

    public static File getLogFile(ServerLevel level) {
        Path worldDir = level.getServer().getWorldPath(LevelResource.ROOT);
        return worldDir.resolve(LOG_FILENAME).toFile();
    }

    public static void logEvent(ServerLevel level, String logMessage) {
        if (level == null || logMessage == null || logMessage.isBlank()) {
            return;
        }

        final Path logPath = getLogFile(level).toPath();
        final String line = logMessage + System.lineSeparator();
        getExecutor().execute(() -> {
            try {
                Files.writeString(
                        logPath,
                        line,
                        java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.APPEND
                );
            } catch (Exception e) {
                Terrafront.LOGGER.error("Failed to write to Terrafront world log file", e);
            }
        });
    }
}
