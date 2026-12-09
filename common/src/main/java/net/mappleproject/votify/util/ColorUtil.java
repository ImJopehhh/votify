package net.mappleproject.votify.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Platform-neutral color utility supporting legacy '&' codes, '&#RRGGBB' hex RGB codes,
 * and smooth linear RGB gradients using standard Minecraft '§x§R§R§G§G§B§B' sequences.
 */
public final class ColorUtil {

    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final Pattern LEGACY_COLOR_STRIP = Pattern.compile("(?i)§x(?:§[0-9a-f]){6}|§[0-9a-fk-orx]");
    private static final String LEGACY_CODES = "0123456789AaBbCcDdEeFfKkLlMmNnOoRrXx";

    private ColorUtil() {
    }

    public static String colorize(String message) {
        if (message == null || message.isEmpty()) {
            return "";
        }
        Matcher matcher = HEX_PATTERN.matcher(message);
        StringBuilder buffer = new StringBuilder(message.length() + 16);
        while (matcher.find()) {
            String hex = matcher.group(1);
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(toMinecraftHex(hex)));
        }
        matcher.appendTail(buffer);
        return translateAlternateColorCodes('&', buffer.toString());
    }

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
            String hex = String.format("%02x%02x%02x", clamp(r), clamp(g), clamp(b));
            sb.append(toMinecraftHex(hex));
            if (bold) {
                sb.append("§l");
            }
            sb.append(c);
        }
        return sb.toString();
    }

    public static String stripColor(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return LEGACY_COLOR_STRIP.matcher(text).replaceAll("");
    }

    public static List<String> colorizeList(List<String> list) {
        if (list == null) {
            return new ArrayList<>();
        }
        List<String> colored = new ArrayList<>(list.size());
        for (String s : list) {
            colored.add(colorize(s));
        }
        return colored;
    }

    private static String toMinecraftHex(String sixHex) {
        StringBuilder sb = new StringBuilder("§x");
        for (int i = 0; i < 6; i++) {
            sb.append('§').append(Character.toLowerCase(sixHex.charAt(i)));
        }
        return sb.toString();
    }

    public static String translateAlternateColorCodes(char altColorChar, String textToTranslate) {
        char[] b = textToTranslate.toCharArray();
        for (int i = 0; i < b.length - 1; i++) {
            if (b[i] == altColorChar && LEGACY_CODES.indexOf(b[i + 1]) > -1) {
                b[i] = '§';
                b[i + 1] = Character.toLowerCase(b[i + 1]);
            }
        }
        return new String(b);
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
}
