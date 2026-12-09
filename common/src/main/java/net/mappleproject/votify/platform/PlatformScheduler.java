package net.mappleproject.votify.platform;

import java.util.UUID;

/**
 * Unified scheduler abstraction supporting Folia region/entity threads,
 * Paper/Spigot/CraftBukkit, Velocity, and BungeeCord.
 */
public interface PlatformScheduler {

    void runAsync(Runnable task);

    CancellableTask runAsyncRepeating(Runnable task, long delayTicks, long periodTicks);

    void runGlobal(Runnable task);

    void runForPlayer(UUID playerUuid, Runnable task);

    void runForPlayerDelayed(UUID playerUuid, Runnable task, long delayTicks);
}
