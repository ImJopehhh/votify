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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Asynchronous GitHub Releases update checker for Votify with TTL caching,
 * per-admin notification cooldowns, and post-startup log coordination.
 */
public class UpdateCheckerService {

    public static final String GITHUB_LATEST_RELEASE_API =
            "https://api.github.com/repos/ImJopehhh/votify/releases/latest";
    public static final String ALLOWED_URL_PREFIX =
            "https://github.com/ImJopehhh/votify/";
    public static final String DEFAULT_RELEASES_URL =
            "https://github.com/ImJopehhh/votify/releases/latest";

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(4);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    private final VotifyCore core;
    private final HttpClient httpClient;
    private final AtomicReference<UpdateCheckResult> cachedResult = new AtomicReference<>();
    private final ConcurrentHashMap<UUID, Long> lastNotifiedEpochMs = new ConcurrentHashMap<>();
    private final AtomicBoolean startupCompleted = new AtomicBoolean(false);
    private final AtomicReference<UpdateCheckResult> pendingStartupLog = new AtomicReference<>();

    public UpdateCheckerService(VotifyCore core) {
        this.core = core;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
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
     * Marks server startup as completed and flushes any held startup update log.
     */
    public void markStartupCompleted() {
        startupCompleted.set(true);
        UpdateCheckResult pending = pendingStartupLog.getAndSet(null);
        if (pending != null) {
            logStartupResult(pending);
        }
    }

    /**
     * Triggers an asynchronous update check if enabled and cache TTL has expired.
     */
    public void checkForUpdatesAsync(boolean logToConsole) {
        if (!core.getConfig().getBoolean("update-checker.enabled", true)) {
            return;
        }
        UpdateCheckResult existing = cachedResult.get();
        if (isCacheFresh(existing, System.currentTimeMillis())) {
            if (logToConsole) {
                dispatchStartupLog(existing);
            }
            return;
        }

        core.getPlatform().getScheduler().runAsync(() -> {
            UpdateCheckResult result = fetchLatestRelease(core.getPlatform().getPluginVersion());
            cachedResult.set(result);
            if (logToConsole) {
                dispatchStartupLog(result);
            }
        });
    }

    /**
     * Runs an on-demand update check for a command sender and prints the result.
     */
    public void checkForUpdatesForSender(PlatformCommandSender sender) {
        ChatUI.sendInfo(sender, "Checking for Votify updates...");
        core.getPlatform().getScheduler().runAsync(() -> {
            UpdateCheckResult result = fetchLatestRelease(core.getPlatform().getPluginVersion());
            cachedResult.set(result);

            if (result.errorMessage() != null) {
                ChatUI.sendError(sender, "Unable to check for updates right now: &7" + sanitizeDisplayText(result.errorMessage()));
                return;
            }

            ChatUI.sendHeader(sender, "VOTIFY", "UPDATE CHECKER");
            ChatUI.sendItem(sender, "Current Version", "&f" + sanitizeDisplayText(result.currentVersion()));
            ChatUI.sendItem(sender, "Latest Version", "&#00c6ff" + sanitizeDisplayText(result.latestVersion()));
            if (result.hasUpdate()) {
                ChatUI.sendItem(sender, "Status", "&#ffa502&lUpdate Available");
                ChatUI.sendItem(sender, "Download", "&b" + sanitizeDisplayText(result.releaseUrl()));
            } else {
                ChatUI.sendItem(sender, "Status", "&#2ed573&lUp to Date");
            }
            ChatUI.sendFooter(sender);
        });
    }

    /**
     * Notifies an admin player on join if an update is available, subject to per-UUID cooldown.
     */
    public void notifyAdminIfOutdated(PlatformPlayer player) {
        notifyAdminIfOutdated(player, System.currentTimeMillis());
    }

    void notifyAdminIfOutdated(PlatformPlayer player, long nowEpochMs) {
        if (player == null || !player.isOnline()) {
            return;
        }
        if (!core.getConfig().getBoolean("update-checker.enabled", true)
                || !core.getConfig().getBoolean("update-checker.notify-admins-on-join", true)) {
            return;
        }
        String updatePermBase = isProxyEnvironment() ? "votifyproxy.admin" : "votify.admin";
        if (!player.hasPermission(updatePermBase + ".update") && !player.hasPermission(updatePermBase + ".*")) {
            return;
        }
        UpdateCheckResult result = cachedResult.get();
        if (result == null || !result.hasUpdate()) {
            return;
        }

        long cooldownMinutes = Math.max(1L, core.getConfig().getLong("update-checker.notify-cooldown-minutes", 60));
        long cooldownMs = TimeUnit.MINUTES.toMillis(cooldownMinutes);
        UUID uuid = player.getUniqueId();
        Long lastNotified = lastNotifiedEpochMs.get(uuid);
        if (lastNotified != null && (nowEpochMs - lastNotified) < cooldownMs) {
            return;
        }
        lastNotifiedEpochMs.put(uuid, nowEpochMs);

        ChatUI.sendHeader(player, "VOTIFY", "UPDATE AVAILABLE");
        ChatUI.sendItem(player, "Running", "&f" + sanitizeDisplayText(result.currentVersion()));
        ChatUI.sendItem(player, "Latest", "&#2ed573&l" + sanitizeDisplayText(result.latestVersion()));
        ChatUI.sendItem(player, "Download", "&b" + sanitizeDisplayText(result.releaseUrl()));
        ChatUI.sendFooter(player);
    }

    private boolean isProxyEnvironment() {
        var env = core.getPlatform().getEnvironmentType();
        return env == net.mappleproject.votify.platform.VotifyPlatform.EnvironmentType.PROXY_VELOCITY
                || env == net.mappleproject.votify.platform.VotifyPlatform.EnvironmentType.PROXY_BUNGEECORD;
    }

    public UpdateCheckResult getCachedResult() {
        return cachedResult.get();
    }

    void setCachedResultForTest(UpdateCheckResult result) {
        cachedResult.set(result);
    }

    boolean isStartupLogPendingForTest() {
        return pendingStartupLog.get() != null;
    }

    void dispatchStartupLog(UpdateCheckResult result) {
        if (startupCompleted.get()) {
            logStartupResult(result);
            return;
        }
        pendingStartupLog.set(result);
        // Double-check to prevent a race if markStartupCompleted() ran concurrently
        if (startupCompleted.get()) {
            UpdateCheckResult flushed = pendingStartupLog.getAndSet(null);
            if (flushed != null) {
                logStartupResult(flushed);
            }
        }
    }

    private void logStartupResult(UpdateCheckResult result) {
        if (result.errorMessage() != null) {
            if (core.getConfig().getBoolean("debug", false)) {
                core.getPlatform().getLogger().warning("[UpdateChecker] Check skipped: " + sanitizeDisplayText(result.errorMessage()));
            }
            return;
        }
        if (result.hasUpdate()) {
            core.getPlatform().getLogger().info("==========================================================");
            core.getPlatform().getLogger().info("A new Votify update is available: v" + sanitizeDisplayText(result.latestVersion())
                    + " (running v" + sanitizeDisplayText(result.currentVersion()) + ")");
            core.getPlatform().getLogger().info("Download: " + sanitizeDisplayText(result.releaseUrl()));
            core.getPlatform().getLogger().info("==========================================================");
        } else {
            core.getPlatform().getLogger().info("[UpdateChecker] Votify v" + sanitizeDisplayText(result.currentVersion()) + " is up to date.");
        }
    }

    boolean isCacheFresh(UpdateCheckResult existing, long nowEpochMs) {
        if (existing == null || existing.errorMessage() != null) {
            return false;
        }
        long intervalHours = Math.max(1L, core.getConfig().getLong("update-checker.check-interval-hours", 6));
        long ttlMs = TimeUnit.HOURS.toMillis(intervalHours);
        return (nowEpochMs - existing.checkedAtEpochMs()) < ttlMs;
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
            String latest = sanitizeDisplayText(normalizeVersion(rawTag));
            if (latest.isEmpty()) {
                return new UpdateCheckResult(true, safeCurrent, safeCurrent, DEFAULT_RELEASES_URL,
                        System.currentTimeMillis(), "Missing tag_name");
            }

            String releaseUrl = DEFAULT_RELEASES_URL;
            if (root.has("html_url") && !root.get("html_url").isJsonNull()) {
                String candidate = sanitizeDisplayText(root.get("html_url").getAsString().trim());
                if (candidate.startsWith(ALLOWED_URL_PREFIX)) {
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
     * Pre-release suffixes (e.g., "-SNAPSHOT", "-beta") sort lower than the matching release version.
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

    /**
     * Strips control characters and legacy Minecraft formatting prefixes (& / §) from external strings.
     */
    static String sanitizeDisplayText(String input) {
        if (input == null) {
            return "";
        }
        return input.replaceAll("[\\r\\n\\t\\p{Cntrl}&§]", "").trim();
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
