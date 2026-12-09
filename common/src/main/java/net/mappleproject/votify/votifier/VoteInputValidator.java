package net.mappleproject.votify.votifier;

import java.util.regex.Pattern;

/**
 * Strict allowlist validation and sanitization for untrusted incoming vote payloads.
 */
public final class VoteInputValidator {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_.*]{1,16}$");
    private static final Pattern SERVICE_NAME_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\p{Cntrl}]");

    private VoteInputValidator() {
    }

    public static boolean isValidUsername(String username) {
        return username != null && USERNAME_PATTERN.matcher(username).matches();
    }

    public static boolean isValidServiceName(String serviceName) {
        if (serviceName == null || !SERVICE_NAME_PATTERN.matcher(serviceName).matches()) {
            return false;
        }
        return !serviceName.contains("..") && !serviceName.startsWith(".") && !serviceName.endsWith(".");
    }

    public static String sanitizeAddress(String address) {
        if (address == null) {
            return "unknown";
        }
        String cleaned = CONTROL_CHARS.matcher(address.trim()).replaceAll("");
        if (cleaned.isEmpty()) {
            return "unknown";
        }
        return cleaned.length() > 45 ? cleaned.substring(0, 45) : cleaned;
    }

    public static String sanitizeWebhookText(String text) {
        if (text == null) {
            return "";
        }
        String cleaned = CONTROL_CHARS.matcher(text).replaceAll(" ").trim();
        return cleaned
                .replaceAll("(?i)@everyone", "@\u200Beveryone")
                .replaceAll("(?i)@here", "@\u200Bhere");
    }
}
