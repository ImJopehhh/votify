package net.mappleproject.votify.service;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.platform.PlatformCommandSender;
import net.mappleproject.votify.platform.PlatformPlayer;
import net.mappleproject.votify.util.ChatUI;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Asynchronous GitHub Releases update checker for Votify.
 */
public class UpdateCheckerService {

    public static final String GITHUB_LATEST_RELEASE_API =
            "https://api.github.com/repos/ImJopehhh/votify/releases/latest";
    public static final String DEFAULT_RELEASES_URL =
            "https://github.com/ImJopehhh/votify/releases";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    private final VotifyCore core;
    private final HttpClient httpClient;
    private final AtomicReference<UpdateCheckResult> cachedResult = new AtomicReference<>();
    private final ConcurrentHashMap<UUID, String> notifiedAdmins = new ConcurrentHashMap<>();

    public UpdateCheckerService(VotifyCore core) {
        this.core = core;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(REQUEST_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public record UpdateCheckResult(
            boolean upToDate,
            String currentVersion,
            String latestVersion,
            String releaseUrl,
            long checkedAtEpochMs,
            String errorMessage
    ) {
        public boolean hasUpdate() {
            return errorMessage == null && !upToDate && latestVersion != null && !latestVersion.isEmpty();
        }
    }

    /**
     * Triggers an asynchronous update check if enabled in config.
     */
    public void checkForUpdatesAsync(boolean logToConsole) {
        if (!core.getConfig().getBoolean("update-checker.enabled", true)) {
            return;
        }
        core.getPlatform().getScheduler().runAsync(() -> {
            UpdateCheckResult result = fetchLatestRelease(core.getPlatform().getPluginVersion());
            cachedResult.set(result);
            if (!logToConsole) {
                return;
            }
            if (result.errorMessage() != null) {
                if (core.getConfig().getBoolean("debug", false)) {
                    core.getPlatform().getLogger().warning("[UpdateChecker] Check skipped: " + result.errorMessage());
                }
                return;
            }
            if (result.hasUpdate()) {
                core.getPlatform().getLogger().info("==========================================================");
                core.getPlatform().getLogger().info("A new Votify update is available: v" + result.latestVersion()
                        + " (running v" + result.currentVersion() + ")");
                core.getPlatform().getLogger().info("Download: " + result.releaseUrl());
                core.getPlatform().getLogger().info("==========================================================");
            } else {
                core.getPlatform().getLogger().info("[UpdateChecker] Votify v" + result.currentVersion() + " is up to date.");
            }
        });
    }

    /**
     * Runs an on-demand update check and prints the result to a command sender.
     */
    public void checkForUpdatesForSender(PlatformCommandSender sender) {
        ChatUI.sendInfo(sender, "Checking for Votify updates...");
        core.getPlatform().getScheduler().runAsync(() -> {
            UpdateCheckResult result = fetchLatestRelease(core.getPlatform().getPluginVersion());
            cachedResult.set(result);

            if (result.errorMessage() != null) {
                ChatUI.sendError(sender, "Unable to check for updates right now: &7" + result.errorMessage());
                return;
            }

            ChatUI.sendHeader(sender, "VOTIFY", "UPDATE CHECKER");
            ChatUI.sendItem(sender, "Current Version", "&f" + result.currentVersion());
            ChatUI.sendItem(sender, "Latest Version", "&#00c6ff" + result.latestVersion());
            if (result.hasUpdate()) {
                ChatUI.sendItem(sender, "Status", "&#ffa502&lUpdate Available");
                ChatUI.sendItem(sender, "Download", "&b" + result.releaseUrl());
            } else {
                ChatUI.sendItem(sender, "Status", "&#2ed573&lUp to Date");
            }
            ChatUI.sendFooter(sender);
        });
    }

    /**
     * Notifies an admin player on join if an update is available and notification is enabled.
     * Deduplicated per player UUID + latestVersion to avoid proxy server-switch spam.
     */
    public void notifyAdminIfOutdated(PlatformPlayer player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        if (!core.getConfig().getBoolean("update-checker.enabled", true)
                || !core.getConfig().getBoolean("update-checker.notify-admins-on-join", true)) {
            return;
        }
        if (!player.hasPermission("votify.admin")) {
            return;
        }
        UpdateCheckResult result = cachedResult.get();
        if (result == null || !result.hasUpdate()) {
            return;
        }
        String previousNotified = notifiedAdmins.put(player.getUniqueId(), result.latestVersion());
        if (result.latestVersion().equals(previousNotified)) {
            return;
        }

        ChatUI.sendHeader(player, "VOTIFY", "UPDATE AVAILABLE");
        ChatUI.sendItem(player, "Running", "&f" + result.currentVersion());
        ChatUI.sendItem(player, "Latest", "&#2ed573&l" + result.latestVersion());
        ChatUI.sendItem(player, "Download", "&b" + result.releaseUrl());
        ChatUI.sendFooter(player);
    }

    public UpdateCheckResult getCachedResult() {
        return cachedResult.get();
    }

    UpdateCheckResult fetchLatestRelease(String currentVersion) {
        String safeCurrent = normalizeVersion(currentVersion);
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(GITHUB_LATEST_RELEASE_API))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "Votify-UpdateChecker/" + safeCurrent)
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new UpdateCheckResult(true, safeCurrent, safeCurrent, DEFAULT_RELEASES_URL,
                        System.currentTimeMillis(), "HTTP " + response.statusCode());
            }
            return parseLatestRelease(response.body(), safeCurrent);
        } catch (Exception e) {
            return new UpdateCheckResult(true, safeCurrent, safeCurrent, DEFAULT_RELEASES_URL,
                    System.currentTimeMillis(), e.getClass().getSimpleName());
        }
    }

    /**
     * Parses a GitHub Releases API JSON payload into an UpdateCheckResult.
     */
    public static UpdateCheckResult parseLatestRelease(String jsonBody, String currentVersion) {
        String safeCurrent = normalizeVersion(currentVersion);
        if (jsonBody == null || jsonBody.isBlank()) {
            return new UpdateCheckResult(true, safeCurrent, safeCurrent, DEFAULT_RELEASES_URL,
                    System.currentTimeMillis(), "Empty response body");
        }
        try {
            JsonObject root = JsonParser.parseString(jsonBody).getAsJsonObject();
            String rawTag = root.has("tag_name") && !root.get("tag_name").isJsonNull()
                    ? root.get("tag_name").getAsString()
                    : "";
            String latest = normalizeVersion(rawTag);
            if (latest.isEmpty()) {
                return new UpdateCheckResult(true, safeCurrent, safeCurrent, DEFAULT_RELEASES_URL,
                        System.currentTimeMillis(), "Missing tag_name");
            }

            String releaseUrl = DEFAULT_RELEASES_URL;
            if (root.has("html_url") && !root.get("html_url").isJsonNull()) {
                String candidate = root.get("html_url").getAsString().trim();
                if (candidate.startsWith("https://")) {
                    releaseUrl = candidate;
                }
            }

            boolean newer = isNewerVersion(latest, safeCurrent);
            return new UpdateCheckResult(!newer, safeCurrent, latest, releaseUrl, System.currentTimeMillis(), null);
        } catch (Exception e) {
            return new UpdateCheckResult(true, safeCurrent, safeCurrent, DEFAULT_RELEASES_URL,
                    System.currentTimeMillis(), "Invalid JSON");
        }
    }

    /**
     * Compares two semantic version strings (e.g., "1.2.1" vs "1.2.0").
     */
    public static boolean isNewerVersion(String latestVersion, String currentVersion) {
        String latest = normalizeVersion(latestVersion);
        String current = normalizeVersion(currentVersion);
        if (latest.isEmpty() || current.isEmpty() || latest.equalsIgnoreCase(current)) {
            return false;
        }

        String[] latestSplit = latest.split("-", 2);
        String[] currentSplit = current.split("-", 2);

        int[] latestNums = parseNumericParts(latestSplit[0]);
        int[] currentNums = parseNumericParts(currentSplit[0]);
        int maxLen = Math.max(latestNums.length, currentNums.length);

        for (int i = 0; i < maxLen; i++) {
            int l = i < latestNums.length ? latestNums[i] : 0;
            int c = i < currentNums.length ? currentNums[i] : 0;
            if (l != c) {
                return l > c;
            }
        }

        boolean latestPre = latestSplit.length > 1 && !latestSplit[1].isEmpty();
        boolean currentPre = currentSplit.length > 1 && !currentSplit[1].isEmpty();
        if (!latestPre && currentPre) {
            return true;
        }
        if (latestPre && !currentPre) {
            return false;
        }
        if (latestPre) {
            return latestSplit[1].compareToIgnoreCase(currentSplit[1]) > 0;
        }
        return false;
    }

    static String normalizeVersion(String version) {
        if (version == null) {
            return "";
        }
        String trimmed = version.trim();
        if (trimmed.startsWith("v") || trimmed.startsWith("V")) {
            trimmed = trimmed.substring(1).trim();
        }
        return trimmed;
    }

    private static int[] parseNumericParts(String coreVersion) {
        if (coreVersion == null || coreVersion.isEmpty()) {
            return new int[]{0};
        }
        String[] tokens = coreVersion.split("\\.");
        int[] result = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            try {
                result[i] = Integer.parseInt(tokens[i].replaceAll("[^0-9]", ""));
            } catch (NumberFormatException e) {
                result[i] = 0;
            }
        }
        return result;
    }
}
