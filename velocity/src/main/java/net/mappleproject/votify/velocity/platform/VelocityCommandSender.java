package net.mappleproject.votify.velocity.platform;

import com.velocitypowered.api.command.CommandSource;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.mappleproject.votify.platform.PlatformCommandSender;

public class VelocityCommandSender implements PlatformCommandSender {

    private final CommandSource source;

    public VelocityCommandSender(CommandSource source) {
        this.source = source;
    }

    @Override
    public String getName() {
        return "CONSOLE";
    }

    @Override
    public void sendMessage(String legacyColoredMessage) {
        Component comp = LegacyComponentSerializer.legacySection().deserialize(legacyColoredMessage);
        source.sendMessage(comp);
    }

    @Override
    public boolean hasPermission(String permission) {
        return source.hasPermission(permission);
    }

    @Override
    public boolean isPlayer() {
        return false;
    }
}
