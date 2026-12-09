package net.mappleproject.votify.velocity.platform;

import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import net.mappleproject.votify.platform.CancellableTask;
import net.mappleproject.votify.platform.PlatformScheduler;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Non-blocking scheduler for Velocity powered by Java 21 Virtual Threads
 * to keep 1-2 core Netty EventLoops completely free.
 */
public class VelocitySchedulerAdapter implements PlatformScheduler {

    private final Object plugin;
    private final ProxyServer proxy;
    private final ExecutorService virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public VelocitySchedulerAdapter(Object plugin, ProxyServer proxy) {
        this.plugin = plugin;
        this.proxy = proxy;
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
        ScheduledTask scheduled = proxy.getScheduler()
                .buildTask(plugin, () -> virtualExecutor.execute(task))
                .delay(Math.max(50L, delayTicks * 50L), TimeUnit.MILLISECONDS)
                .repeat(Math.max(50L, periodTicks * 50L), TimeUnit.MILLISECONDS)
                .schedule();
        return new VelocityHandle(scheduled);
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
        proxy.getScheduler()
                .buildTask(plugin, () -> virtualExecutor.execute(task))
                .delay(Math.max(50L, delayTicks * 50L), TimeUnit.MILLISECONDS)
                .schedule();
    }

    private record VelocityHandle(ScheduledTask task) implements CancellableTask {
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
