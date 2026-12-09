package net.mappleproject.votify.bukkit.util;

import net.mappleproject.votify.util.ChatUI;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.entity.Player;

/**
 * Sends clickable URL chat components on Paper/Purpur/Folia/Spigot
 * with a clean ChatUI fallback on pure CraftBukkit servers without Spigot chat APIs.
 */
public final class ChatLinkDispatcher {

    private ChatLinkDispatcher() {
    }

    @SuppressWarnings("deprecation")
    public static void sendClickableUrl(
            Player player,
            String prefixLegacy,
            String buttonLegacy,
            String hoverLegacy,
            String url,
            String fallbackLabel
    ) {
        try {
            TextComponent msg = new TextComponent(TextComponent.fromLegacyText(prefixLegacy));
            TextComponent btn = new TextComponent(TextComponent.fromLegacyText(buttonLegacy));
            btn.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
            btn.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ComponentBuilder(hoverLegacy).create()));
            msg.addExtra(btn);
            player.spigot().sendMessage(msg);
        } catch (UnsupportedOperationException | LinkageError ex) {
            player.sendMessage(ChatUI.formatItem(fallbackLabel, "&b" + url));
        }
    }
}
