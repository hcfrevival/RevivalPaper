package gg.hcfr.revival.perf.async;

import gg.hcfr.revival.perf.async.path.AsyncPathProcessor;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.MinecraftServer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class ShutdownExecutors {

    public static final Logger LOGGER = LogManager.getLogger("RevivalPaper");

    public static void shutdown(MinecraftServer server) {
        if (server.mobSpawnExecutor != null && server.mobSpawnExecutor.thread.isAlive()) {
            LOGGER.info("Waiting for mob spawning thread to shutdown...");
            try {
                server.mobSpawnExecutor.join(3000L);
            } catch (InterruptedException ignored) {
            }
        }

        if (AsyncPathProcessor.PATH_PROCESSING_EXECUTOR != null) {
            LOGGER.info("Waiting for mob pathfinding executor to shutdown...");
            AsyncPathProcessor.PATH_PROCESSING_EXECUTOR.shutdown();
            try {
                AsyncPathProcessor.PATH_PROCESSING_EXECUTOR.awaitTermination(10L, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }
    }
}
