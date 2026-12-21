package net.mappleproject.votify.bukkit.util;

import net.mappleproject.votify.util.ChatUI;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * Sends clickable URL chat components on Paper/Purpur/Folia/Spigot
 * with a clean ChatUI fallback when URLs lack http(s):// or Spigot chat APIs are unavailable.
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
        String safeUrl = (url == null) ? "" : url.trim();
        String lowerUrl = safeUrl.toLowerCase(Locale.ROOT);
        if (!lowerUrl.startsWith("https://") && !lowerUrl.startsWith("http://")) {
            player.sendMessage(ChatUI.formatItem(fallbackLabel, "&b" + safeUrl));
            return;
        }

        try {
            ClickEvent clickEvent = new ClickEvent(ClickEvent.Action.OPEN_URL, safeUrl);
            HoverEvent hoverEvent = new HoverEvent(
                    HoverEvent.Action.SHOW_TEXT,
                    new Text(TextComponent.fromLegacyText(hoverLegacy))
            );

            TextComponent msg = new TextComponent();
            for (BaseComponent part : TextComponent.fromLegacyText(prefixLegacy)) {
                msg.addExtra(part);
            }
            for (BaseComponent btnPart : TextComponent.fromLegacyText(buttonLegacy)) {
                btnPart.setClickEvent(clickEvent);
                btnPart.setHoverEvent(hoverEvent);
                msg.addExtra(btnPart);
            }
            player.spigot().sendMessage(msg);
        } catch (UnsupportedOperationException | LinkageError ex) {
            player.sendMessage(ChatUI.formatItem(fallbackLabel, "&b" + safeUrl));
        }
    }
}
