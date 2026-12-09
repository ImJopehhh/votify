package net.mappleproject.votify.bukkit.scheduler;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.mappleproject.votify.platform.CancellableTask;
import net.mappleproject.votify.platform.PlatformScheduler;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Region-safe unified scheduler for Folia and modern Paper/Purpur (1.21.6+).
 */
public class FoliaSchedulerAdapter implements PlatformScheduler {

    private final Plugin plugin;

    public FoliaSchedulerAdapter(Plugin plugin) {
        this.plugin = plugin;
    }

    public static boolean isSupported() {
        try {
            Bukkit.class.getMethod("getGlobalRegionScheduler");
            Bukkit.class.getMethod("getAsyncScheduler");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public void runAsync(Runnable task) {
        Bukkit.getAsyncScheduler().runNow(plugin, scheduledTask -> task.run());
    }

    @Override
    public CancellableTask runAsyncRepeating(Runnable task, long delayTicks, long periodTicks) {
        long delayMs = Math.max(50L, delayTicks * 50L);
        long periodMs = Math.max(50L, periodTicks * 50L);
        ScheduledTask handle = Bukkit.getAsyncScheduler().runAtFixedRate(
                plugin, scheduledTask -> task.run(), delayMs, periodMs, TimeUnit.MILLISECONDS);
        return new FoliaHandle(handle);
    }

    @Override
    public void runGlobal(Runnable task) {
        Bukkit.getGlobalRegionScheduler().execute(plugin, task);
    }

    @Override
    public void runForPlayer(UUID playerUuid, Runnable task) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null || !player.isOnline()) {
            return;
        }
        player.getScheduler().run(plugin, scheduledTask -> task.run(), null);
    }

    @Override
    public void runForPlayerDelayed(UUID playerUuid, Runnable task, long delayTicks) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null || !player.isOnline()) {
            return;
        }
        player.getScheduler().runDelayed(plugin, scheduledTask -> task.run(), null, Math.max(1L, delayTicks));
    }

    private record FoliaHandle(ScheduledTask task) implements CancellableTask {
        @Override
        public void cancel() {
            task.cancel();
        }

        @Override
        public boolean isCancelled() {
            return task.isCancelled();
        }
    }
}
