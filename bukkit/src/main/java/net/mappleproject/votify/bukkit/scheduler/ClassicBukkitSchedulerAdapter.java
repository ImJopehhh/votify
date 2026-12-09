package net.mappleproject.votify.bukkit.scheduler;

import net.mappleproject.votify.platform.CancellableTask;
import net.mappleproject.votify.platform.PlatformScheduler;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.UUID;

/**
 * Fallback scheduler for Spigot and CraftBukkit servers without Paper/Folia threaded schedulers.
 */
public class ClassicBukkitSchedulerAdapter implements PlatformScheduler {

    private final Plugin plugin;

    public ClassicBukkitSchedulerAdapter(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void runAsync(Runnable task) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
    }

    @Override
    public CancellableTask runAsyncRepeating(Runnable task, long delayTicks, long periodTicks) {
        BukkitTask bukkitTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task, delayTicks, periodTicks);
        return new BukkitHandle(bukkitTask);
    }

    @Override
    public void runGlobal(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    @Override
    public void runForPlayer(UUID playerUuid, Runnable task) {
        runGlobal(task);
    }

    @Override
    public void runForPlayerDelayed(UUID playerUuid, Runnable task, long delayTicks) {
        Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(1L, delayTicks));
    }

    private record BukkitHandle(BukkitTask task) implements CancellableTask {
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
