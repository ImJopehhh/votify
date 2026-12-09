package net.mappleproject.votify.bukkit.platform;

import net.mappleproject.votify.platform.PlatformCommandSender;
import org.bukkit.command.CommandSender;

public class BukkitCommandSender implements PlatformCommandSender {

    private final CommandSender sender;

    public BukkitCommandSender(CommandSender sender) {
        this.sender = sender;
    }

    @Override
    public String getName() {
        return sender.getName();
    }

    @Override
    public void sendMessage(String legacyColoredMessage) {
        sender.sendMessage(legacyColoredMessage);
    }

    @Override
    public boolean hasPermission(String permission) {
        return sender.hasPermission(permission);
    }

    @Override
    public boolean isPlayer() {
        return false;
    }
}
