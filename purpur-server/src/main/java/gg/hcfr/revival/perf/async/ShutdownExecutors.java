package gg.hcfr.revival.perf.async;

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
    }
}
