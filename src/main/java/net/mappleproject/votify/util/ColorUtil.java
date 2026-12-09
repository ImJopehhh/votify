package net.mappleproject.votify.util;

import net.md_5.bungee.api.ChatColor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ColorUtil {

    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");

    /**
     * Translates standard & color codes and modern hex RGB codes (&#RRGGBB)
     * into Minecraft-compatible formatted string.
     */
    public static String colorize(String message) {
        if (message == null) return "";
        Matcher matcher = HEX_PATTERN.matcher(message);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String hex = matcher.group(1);
            try {
                ChatColor hexColor = ChatColor.of("#" + hex);
                matcher.appendReplacement(buffer, hexColor.toString());
            } catch (Exception e) {
                matcher.appendReplacement(buffer, matcher.group(0));
            }
        }
        matcher.appendTail(buffer);
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', buffer.toString());
    }

    /**
     * Applies a linear RGB gradient across the given text using BungeeCord hex color codes.
     */
    public static String gradient(String text, String startHex, String endHex, boolean bold) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int[] start = parseHex(startHex, 0xf5, 0xaf, 0x19);
        int[] end = parseHex(endHex, 0xe1, 0x70, 0x55);
        int length = text.length();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                sb.append(c);
                continue;
            }
            double ratio = (length <= 1) ? 0.0 : (double) i / (double) (length - 1);
            int r = (int) Math.round(start[0] + (end[0] - start[0]) * ratio);
            int g = (int) Math.round(start[1] + (end[1] - start[1]) * ratio);
            int b = (int) Math.round(start[2] + (end[2] - start[2]) * ratio);
            String hex = String.format("#%02x%02x%02x", clamp(r), clamp(g), clamp(b));
            sb.append(ChatColor.of(hex));
            if (bold) {
                sb.append(org.bukkit.ChatColor.BOLD);
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static int[] parseHex(String hex, int defR, int defG, int defB) {
        if (hex == null) {
            return new int[]{defR, defG, defB};
        }
        String clean = hex.startsWith("#") ? hex.substring(1) : hex;
        if (clean.length() != 6) {
            return new int[]{defR, defG, defB};
        }
        try {
            return new int[]{
                    Integer.parseInt(clean.substring(0, 2), 16),
                    Integer.parseInt(clean.substring(2, 4), 16),
                    Integer.parseInt(clean.substring(4, 6), 16)
            };
        } catch (NumberFormatException e) {
            return new int[]{defR, defG, defB};
        }
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    /**
     * Colorizes a list of strings (e.g. item lore or message list).
     */
    public static List<String> colorizeList(List<String> list) {
        if (list == null) return new ArrayList<>();
        List<String> colored = new ArrayList<>();
        for (String s : list) {
            colored.add(colorize(s));
        }
        return colored;
    }
}
