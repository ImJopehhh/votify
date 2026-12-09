package net.mappleproject.votify.platform;

/**
 * Platform-neutral command sender abstraction.
 */
public interface PlatformCommandSender {

    String getName();

    void sendMessage(String legacyColoredMessage);

    boolean hasPermission(String permission);

    boolean isPlayer();
}
