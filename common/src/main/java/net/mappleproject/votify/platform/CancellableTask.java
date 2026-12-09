package net.mappleproject.votify.platform;

/**
 * Platform-neutral handle for a scheduled task that can be cancelled on shutdown or reload.
 */
public interface CancellableTask {
    void cancel();

    boolean isCancelled();
}
