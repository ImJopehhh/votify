package net.mappleproject.votify.bungee.platform;

import net.mappleproject.votify.platform.CancellableTask;
import net.mappleproject.votify.platform.PlatformScheduler;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.api.scheduler.ScheduledTask;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Non-blocking Virtual-Thread scheduler for BungeeCord proxies.
 */
public class BungeeSchedulerAdapter implements PlatformScheduler {

    private final Plugin plugin;
    private final ExecutorService virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public BungeeSchedulerAdapter(Plugin plugin) {
        this.plugin = plugin;
    }

    public void shutdown() {
        virtualExecutor.shutdownNow();
    }

    @Override
    public void runAsync(Runnable task) {
        virtualExecutor.execute(task);
    }

    @Override
    public CancellableTask runAsyncRepeating(Runnable task, long delayTicks, long periodTicks) {
        ScheduledTask scheduled = ProxyServer.getInstance().getScheduler().schedule(
                plugin,
                () -> virtualExecutor.execute(task),
                Math.max(50L, delayTicks * 50L),
                Math.max(50L, periodTicks * 50L),
                TimeUnit.MILLISECONDS
        );
        return new BungeeHandle(scheduled);
    }

    @Override
    public void runGlobal(Runnable task) {
        virtualExecutor.execute(task);
    }

    @Override
    public void runForPlayer(UUID playerUuid, Runnable task) {
        virtualExecutor.execute(task);
    }

    @Override
    public void runForPlayerDelayed(UUID playerUuid, Runnable task, long delayTicks) {
        ProxyServer.getInstance().getScheduler().schedule(
                plugin,
                () -> virtualExecutor.execute(task),
                Math.max(50L, delayTicks * 50L),
                TimeUnit.MILLISECONDS
        );
    }

    private record BungeeHandle(ScheduledTask task) implements CancellableTask {
        @Override
        public void cancel() {
            task.cancel();
        }

        @Override
        public boolean isCancelled() {
            return false;
        }
    }
}
