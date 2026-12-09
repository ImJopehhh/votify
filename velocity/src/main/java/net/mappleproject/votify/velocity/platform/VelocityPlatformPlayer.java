package net.mappleproject.votify.velocity.platform;

import com.velocitypowered.api.proxy.Player;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import net.mappleproject.votify.platform.PlatformPlayer;

import java.time.Duration;
import java.util.UUID;

public class VelocityPlatformPlayer implements PlatformPlayer {

    private final Player player;

    public VelocityPlatformPlayer(Player player) {
        this.player = player;
    }

    public Player getHandle() {
        return player;
    }

    @Override
    public UUID getUniqueId() {
        return player.getUniqueId();
    }

    @Override
    public String getName() {
        return player.getUsername();
    }

    @Override
    public void sendMessage(String legacyColoredMessage) {
        player.sendMessage(LegacyComponentSerializer.legacySection().deserialize(legacyColoredMessage));
    }

    @Override
    public boolean hasPermission(String permission) {
        return player.hasPermission(permission);
    }

    @Override
    public boolean isPlayer() {
        return true;
    }

    @Override
    public boolean isOnline() {
        return player.isActive();
    }

    @Override
    public String getCurrentServerName() {
        return player.getCurrentServer()
                .map(conn -> conn.getServerInfo().getName())
                .orElse("");
    }

    @Override
    public void sendClickableUrl(String prefixLegacy, String buttonLegacy, String hoverLegacy, String url, String fallbackLabel) {
        LegacyComponentSerializer serializer = LegacyComponentSerializer.legacySection();
        Component prefix = serializer.deserialize(prefixLegacy);
        Component button = serializer.deserialize(buttonLegacy)
                .clickEvent(ClickEvent.openUrl(url))
                .hoverEvent(HoverEvent.showText(serializer.deserialize(hoverLegacy)));
        player.sendMessage(prefix.append(button));
    }

    @Override
    public void sendTitle(String titleLegacy, String subtitleLegacy, int fadeInTicks, int stayTicks, int fadeOutTicks) {
        LegacyComponentSerializer serializer = LegacyComponentSerializer.legacySection();
        Title.Times times = Title.Times.times(
                Duration.ofMillis(fadeInTicks * 50L),
                Duration.ofMillis(stayTicks * 50L),
                Duration.ofMillis(fadeOutTicks * 50L)
        );
        player.showTitle(Title.title(serializer.deserialize(titleLegacy), serializer.deserialize(subtitleLegacy), times));
    }

    @Override
    public void playCelebrationEffects() {
        // Fireworks and world sounds are handled by backend servers
    }
}
