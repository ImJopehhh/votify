package net.mappleproject.votify.bukkit.platform;

import net.mappleproject.votify.bukkit.util.ChatLinkDispatcher;
import net.mappleproject.votify.platform.PlatformPlayer;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;

import java.util.UUID;

public class BukkitPlatformPlayer implements PlatformPlayer {

    private final Player player;
    private final String serverName;

    public BukkitPlatformPlayer(Player player, String serverName) {
        this.player = player;
        this.serverName = serverName;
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
        return player.getName();
    }

    @Override
    public void sendMessage(String legacyColoredMessage) {
        player.sendMessage(legacyColoredMessage);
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
        return player.isOnline();
    }

    @Override
    public String getCurrentServerName() {
        return serverName;
    }

    @Override
    public void sendClickableUrl(String prefixLegacy, String buttonLegacy, String hoverLegacy, String url, String fallbackLabel) {
        ChatLinkDispatcher.sendClickableUrl(player, prefixLegacy, buttonLegacy, hoverLegacy, url, fallbackLabel);
    }

    @Override
    public void sendTitle(String titleLegacy, String subtitleLegacy, int fadeInTicks, int stayTicks, int fadeOutTicks) {
        player.sendTitle(titleLegacy, subtitleLegacy, fadeInTicks, stayTicks, fadeOutTicks);
    }

    @Override
    public void playCelebrationEffects() {
        try {
            Location loc = player.getLocation();
            Firework fw = player.getWorld().spawn(loc, Firework.class);
            FireworkMeta fwm = fw.getFireworkMeta();
            fwm.setPower(1);
            fwm.addEffect(FireworkEffect.builder()
                    .with(FireworkEffect.Type.BALL_LARGE)
                    .withColor(Color.FUCHSIA, Color.AQUA, Color.YELLOW)
                    .withFade(Color.WHITE)
                    .withFlicker()
                    .withTrail()
                    .build());
            fw.setFireworkMeta(fwm);

            player.playSound(loc, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
            player.playSound(loc, Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
        } catch (Exception ignored) {
        }
    }
}
