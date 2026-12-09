package net.mappleproject.votify.util;

import net.mappleproject.votify.platform.PlatformCommandSender;

/**
 * Centralized platform-neutral chat UI formatter following MappleProject's consistent chat output standard.
 * Enforces standard dividers, gradient headers, orange chevrons, 2-space indentation,
 * and the strict colon rule (no space before ':').
 */
public final class ChatUI {

    public static final String DIVIDER_RAW = "&8&m----------------------------------------";
    public static final String BRAND_START_HEX = "#f5af19";
    public static final String BRAND_END_HEX = "#e17055";
    public static final String CHEVRON_HEX = "&#ffa502";
    public static final String SUCCESS_HEX = "&#2ed573";
    public static final String WARNING_HEX = "&#ffa502";
    public static final String ERROR_HEX = "&#ff4757";
    public static final String INFO_HEX = "&#00c6ff";
    public static final String BRAND_PREFIX = "&#f5af19&lVOTIFY &#ffa502» &r";

    private ChatUI() {
    }

    public static String[] formatHeader(String title, String subtitle) {
        String safeTitle = title == null ? "VOTIFY" : title.trim();
        String safeSubtitle = subtitle == null ? "" : subtitle.trim();
        String divider = ColorUtil.colorize(DIVIDER_RAW);
        String gradientTitle = ColorUtil.gradient(safeTitle, BRAND_START_HEX, BRAND_END_HEX, true);
        String titleLine = safeSubtitle.isEmpty()
                ? "  " + gradientTitle
                : "  " + gradientTitle + ColorUtil.colorize(" &8• &f&l" + safeSubtitle);
        return new String[]{"", divider, titleLine, divider};
    }

    public static String[] formatFooter() {
        String divider = ColorUtil.colorize(DIVIDER_RAW);
        return new String[]{divider, ""};
    }

    public static String formatItem(String label, String value) {
        String safeLabel = sanitizeLabel(label);
        String safeValue = value == null ? "" : value;
        return ColorUtil.colorize("  " + CHEVRON_HEX + "» &7" + safeLabel + ": &f" + safeValue);
    }

    public static String formatCommand(String command, String description) {
        String safeCommand = sanitizeLabel(command);
        String safeDesc = description == null ? "" : description;
        return ColorUtil.colorize("  " + CHEVRON_HEX + "» &e" + safeCommand + ": &7" + safeDesc);
    }

    public static String formatBullet(String text) {
        String safeText = text == null ? "" : text;
        return ColorUtil.colorize("  " + CHEVRON_HEX + "» &7" + safeText);
    }

    public static String formatLine(String text) {
        String safeText = text == null ? "" : text;
        return ColorUtil.colorize("  " + safeText);
    }

    public static String formatSiteEntryPrefix(int index, String siteName) {
        String safeName = siteName == null ? "" : siteName;
        return ColorUtil.colorize("  " + CHEVRON_HEX + "» &e" + index + ". " + safeName + " ");
    }

    public static String formatSuccess(String message) {
        return formatAlert(SUCCESS_HEX, "SUCCESS", message);
    }

    public static String formatWarning(String message) {
        return formatAlert(WARNING_HEX, "WARNING", message);
    }

    public static String formatError(String message) {
        return formatAlert(ERROR_HEX, "ERROR", message);
    }

    public static String formatInfo(String message) {
        return formatAlert(INFO_HEX, "INFO", message);
    }

    public static void sendHeader(PlatformCommandSender sender, String title, String subtitle) {
        if (sender == null) return;
        for (String line : formatHeader(title, subtitle)) {
            sender.sendMessage(line);
        }
    }

    public static void sendFooter(PlatformCommandSender sender) {
        if (sender == null) return;
        for (String line : formatFooter()) {
            sender.sendMessage(line);
        }
    }

    public static void sendItem(PlatformCommandSender sender, String label, String value) {
        if (sender == null) return;
        sender.sendMessage(formatItem(label, value));
    }

    public static void sendCommand(PlatformCommandSender sender, String command, String description) {
        if (sender == null) return;
        sender.sendMessage(formatCommand(command, description));
    }

    public static void sendBullet(PlatformCommandSender sender, String text) {
        if (sender == null) return;
        sender.sendMessage(formatBullet(text));
    }

    public static void sendLine(PlatformCommandSender sender, String text) {
        if (sender == null) return;
        sender.sendMessage(formatLine(text));
    }

    public static void sendSuccess(PlatformCommandSender sender, String message) {
        if (sender == null) return;
        sender.sendMessage(formatSuccess(message));
    }

    public static void sendWarning(PlatformCommandSender sender, String message) {
        if (sender == null) return;
        sender.sendMessage(formatWarning(message));
    }

    public static void sendError(PlatformCommandSender sender, String message) {
        if (sender == null) return;
        sender.sendMessage(formatError(message));
    }

    public static void sendInfo(PlatformCommandSender sender, String message) {
        if (sender == null) return;
        sender.sendMessage(formatInfo(message));
    }

    private static String formatAlert(String hexColor, String tag, String message) {
        String safeMessage = message == null ? "" : message;
        return ColorUtil.colorize(hexColor + "» &l" + tag + ":&r &f" + safeMessage);
    }

    private static String sanitizeLabel(String label) {
        if (label == null) {
            return "";
        }
        String trimmed = label.trim();
        while (trimmed.endsWith(":")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        return trimmed;
    }
}
