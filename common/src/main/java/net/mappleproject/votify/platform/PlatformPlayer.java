package net.mappleproject.votify.platform;

import java.util.UUID;

/**
 * Platform-neutral online player abstraction.
 */
public interface PlatformPlayer extends PlatformCommandSender {

    UUID getUniqueId();

    boolean isOnline();

    /**
     * Returns the current backend server name if running on a Proxy (Velocity/BungeeCord),
     * or empty string / server-name on standalone/backend servers.
     */
    String getCurrentServerName();

    void sendClickableUrl(String prefixLegacy, String buttonLegacy, String hoverLegacy, String url, String fallbackLabel);

    void sendTitle(String titleLegacy, String subtitleLegacy, int fadeInTicks, int stayTicks, int fadeOutTicks);

    void playCelebrationEffects();
}
