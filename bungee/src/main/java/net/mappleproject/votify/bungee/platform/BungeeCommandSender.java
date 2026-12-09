package net.mappleproject.votify.bungee.platform;

import net.mappleproject.votify.platform.PlatformCommandSender;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.TextComponent;

public class BungeeCommandSender implements PlatformCommandSender {

    private final CommandSender sender;

    public BungeeCommandSender(CommandSender sender) {
        this.sender = sender;
    }

    @Override
    public String getName() {
        return sender.getName();
    }

    @Override
    public void sendMessage(String legacyColoredMessage) {
        sender.sendMessage(TextComponent.fromLegacyText(legacyColoredMessage));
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
