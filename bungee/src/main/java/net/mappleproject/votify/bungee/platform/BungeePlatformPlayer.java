package net.mappleproject.votify.bungee.platform;

import net.mappleproject.votify.platform.PlatformPlayer;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.Title;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import net.md_5.bungee.api.connection.ProxiedPlayer;

import java.util.UUID;

public class BungeePlatformPlayer implements PlatformPlayer {

    private final ProxiedPlayer player;

    public BungeePlatformPlayer(ProxiedPlayer player) {
        this.player = player;
    }

    public ProxiedPlayer getHandle() {
        return player;
    }

    @Override
    public UUID getUniqueId() {
        return player.getUniqueId();
    }

    @Override
    public String getName() {
        return player.getName();
    }

    @Override
    public void sendMessage(String legacyColoredMessage) {
        player.sendMessage(TextComponent.fromLegacyText(legacyColoredMessage));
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
        return player.isConnected();
    }

    @Override
    public String getCurrentServerName() {
        return player.getServer() != null ? player.getServer().getInfo().getName() : "";
    }

    @Override
    public void sendClickableUrl(String prefixLegacy, String buttonLegacy, String hoverLegacy, String url, String fallbackLabel) {
        TextComponent msg = new TextComponent(TextComponent.fromLegacyText(prefixLegacy));
        TextComponent btn = new TextComponent(TextComponent.fromLegacyText(buttonLegacy));
        btn.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
        btn.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new Text(TextComponent.fromLegacyText(hoverLegacy))));
        msg.addExtra(btn);
        player.sendMessage(ChatMessageType.CHAT, msg);
    }

    @Override
    public void sendTitle(String titleLegacy, String subtitleLegacy, int fadeInTicks, int stayTicks, int fadeOutTicks) {
        Title title = ProxyServer.getInstance().createTitle()
                .title(TextComponent.fromLegacyText(titleLegacy))
                .subTitle(TextComponent.fromLegacyText(subtitleLegacy))
                .fadeIn(fadeInTicks)
                .stay(stayTicks)
                .fadeOut(fadeOutTicks);
        player.sendTitle(title);
    }

    @Override
    public void playCelebrationEffects() {
        // Handled by backend servers
    }
}
