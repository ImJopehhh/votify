package net.mappleproject.votify.util;

import net.mappleproject.votify.VotifyCore;
import net.mappleproject.votify.platform.PlatformCommandSender;
import net.mappleproject.votify.platform.VotifyPlatform;
import net.mappleproject.votify.votifier.VoteInputValidator;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Platform-neutral Discord Webhook dispatcher with mention sanitization and async scheduling.
 */
public class DiscordWebhookManager {

    private final VotifyCore core;

    public DiscordWebhookManager(VotifyCore core) {
        this.core = core;
    }

    public void sendVoteNotification(String playerName, String serviceName) {
        if (!core.getConfig().getBoolean("discord.vote-webhook.enabled", false)) return;

        String webhookUrl = core.getConfig().getString("discord.vote-webhook.webhook-url", "");
        if (webhookUrl == null || webhookUrl.isEmpty() || webhookUrl.contains("...")) return;

        int totalVotes = core.getVoteDataService().getTotalServerVotes();
        String serverName = core.getConfig().getString("server-name", "My Server");

        String title = resolve(core.getConfig().getString("discord.vote-embed.title", "New Vote Received!"),
                playerName, serviceName, null, serverName, totalVotes);
        String description = resolve(core.getConfig().getString("discord.vote-embed.description",
                "**%player%** has just voted on **%service%**! Thank you for supporting the server."),
                playerName, serviceName, null, serverName, totalVotes);
        int color = core.getConfig().getInt("discord.vote-embed.color", 5763719);
        String footerText = resolve(core.getConfig().getString("discord.vote-embed.footer-text", "Votify System"),
                playerName, serviceName, null, serverName, totalVotes);
        String footerIconUrl = core.getConfig().getString("discord.vote-embed.footer-icon-url", "");
        String thumbnailUrl = resolve(core.getConfig().getString("discord.vote-embed.thumbnail-url",
                "https://mc-heads.net/avatar/%player%/128"), playerName, serviceName, null, serverName, totalVotes);
        boolean showTimestamp = core.getConfig().getBoolean("discord.vote-embed.timestamp", true);

        JSONObject embed = new JSONObject();
        embed.put("title", title);
        embed.put("description", description);
        embed.put("color", color);

        if (footerText != null && !footerText.isEmpty()) {
            JSONObject footer = new JSONObject();
            footer.put("text", footerText);
            if (footerIconUrl != null && !footerIconUrl.isEmpty()) {
                footer.put("icon_url", footerIconUrl);
            }
            embed.putObject("footer", footer);
        }

        if (thumbnailUrl != null && !thumbnailUrl.isEmpty()) {
            JSONObject thumbnail = new JSONObject();
            thumbnail.put("url", thumbnailUrl);
            embed.putObject("thumbnail", thumbnail);
        }

        if (showTimestamp) {
            embed.put("timestamp", Instant.now().toString());
        }

        JSONObject payload = new JSONObject();
        JSONArray embeds = new JSONArray();
        embeds.addObject(embed);
        payload.putArray("embeds", embeds);

        sendAsync(webhookUrl, payload.toString());
    }

    public void sendMonthlyTopVoters(List<Map.Entry<UUID, Integer>> topVoters, String monthKey) {
        if (!core.getConfig().getBoolean("discord.top-voter-webhook.enabled", false)) return;

        String webhookUrl = core.getConfig().getString("discord.top-voter-webhook.webhook-url", "");
        if (webhookUrl == null || webhookUrl.isEmpty() || webhookUrl.contains("...")) return;

        int totalVotes = core.getVoteDataService().getTotalServerVotes();
        String serverName = core.getConfig().getString("server-name", "My Server");

        String title = resolve(core.getConfig().getString("discord.top-voter-embed.title", "Monthly Top Voters"),
                null, null, monthKey, serverName, totalVotes);
        String description = resolve(core.getConfig().getString("discord.top-voter-embed.description",
                "Here are the top voters for **%month%**! Thank you all for your support."),
                null, null, monthKey, serverName, totalVotes);
        int color = core.getConfig().getInt("discord.top-voter-embed.color", 16766720);
        String footerText = resolve(core.getConfig().getString("discord.top-voter-embed.footer-text", "Votify System"),
                null, null, monthKey, serverName, totalVotes);
        String footerIconUrl = core.getConfig().getString("discord.top-voter-embed.footer-icon-url", "");
        String thumbnailUrl = core.getConfig().getString("discord.top-voter-embed.thumbnail-url", "");
        String imageUrl = core.getConfig().getString("discord.top-voter-embed.image-url", "");
        String entryFormat = core.getConfig().getString("discord.top-voter-entry-format",
                "%rank%. **%player%** — %votes% votes");

        StringBuilder leaderboard = new StringBuilder();
        leaderboard.append(description).append("\n\n");

        int limit = Math.min(topVoters.size(), 10);
        for (int i = 0; i < limit; i++) {
            Map.Entry<UUID, Integer> entry = topVoters.get(i);
            String resolved = core.getPlatform().resolveKnownPlayerName(entry.getKey());
            String name = resolved != null ? resolved : "Unknown";

            String line = entryFormat
                    .replace("%rank%", String.valueOf(i + 1))
                    .replace("%player%", VoteInputValidator.sanitizeWebhookText(name))
                    .replace("%votes%", String.valueOf(entry.getValue()));
            leaderboard.append(line).append("\n");
        }

        JSONObject embed = new JSONObject();
        embed.put("title", title);
        embed.put("description", leaderboard.toString().trim());
        embed.put("color", color);

        if (footerText != null && !footerText.isEmpty()) {
            JSONObject footer = new JSONObject();
            footer.put("text", footerText);
            if (footerIconUrl != null && !footerIconUrl.isEmpty()) {
                footer.put("icon_url", footerIconUrl);
            }
            embed.putObject("footer", footer);
        }

        if (thumbnailUrl != null && !thumbnailUrl.isEmpty()) {
            JSONObject thumbnail = new JSONObject();
            thumbnail.put("url", thumbnailUrl);
            embed.putObject("thumbnail", thumbnail);
        }

        if (imageUrl != null && !imageUrl.isEmpty()) {
            JSONObject image = new JSONObject();
            image.put("url", imageUrl);
            embed.putObject("image", image);
        }

        embed.put("timestamp", Instant.now().toString());

        JSONObject payload = new JSONObject();
        JSONArray embeds = new JSONArray();
        embeds.addObject(embed);
        payload.putArray("embeds", embeds);

        sendAsync(webhookUrl, payload.toString());
    }

    public void sendTestWebhook(PlatformCommandSender sender) {
        String webhookUrl = core.getConfig().getString("discord.vote-webhook.webhook-url", "");
        if (webhookUrl == null || webhookUrl.isEmpty() || webhookUrl.contains("...")) {
            webhookUrl = core.getConfig().getString("discord.top-voter-webhook.webhook-url", "");
        }

        if (webhookUrl == null || webhookUrl.isEmpty() || webhookUrl.contains("...")) {
            ChatUI.sendError(sender, "No valid webhook URL configured. Please set a webhook URL in config.yml.");
            return;
        }

        String serverName = core.getConfig().getString("server-name", "My Server");
        VotifyPlatform platform = core.getPlatform();

        JSONObject embed = new JSONObject();
        embed.put("title", "Votify Webhook Test");
        embed.put("description", "This is a test message from **" + escapeJson(serverName) + "**.\nIf you can see this, your webhook is working correctly!");
        embed.put("color", 5763719);

        JSONObject footer = new JSONObject();
        footer.put("text", "Votify v" + platform.getPluginVersion());
        embed.putObject("footer", footer);

        embed.put("timestamp", Instant.now().toString());

        JSONObject payload = new JSONObject();
        JSONArray embeds = new JSONArray();
        embeds.addObject(embed);
        payload.putArray("embeds", embeds);

        final String finalUrl = webhookUrl;
        platform.getScheduler().runAsync(() -> {
            boolean success = sendSync(finalUrl, payload.toString());
            platform.getScheduler().runGlobal(() -> {
                if (success) {
                    ChatUI.sendSuccess(sender, "Test webhook sent successfully! Check your Discord channel.");
                } else {
                    ChatUI.sendError(sender, "Failed to send test webhook. Check console for errors.");
                }
            });
        });
    }

    private String resolve(String text, String player, String service, String month, String server, int totalVotes) {
        if (text == null) return "";
        if (player != null) text = text.replace("%player%", VoteInputValidator.sanitizeWebhookText(player));
        if (service != null) text = text.replace("%service%", VoteInputValidator.sanitizeWebhookText(service));
        if (month != null) text = text.replace("%month%", VoteInputValidator.sanitizeWebhookText(month));
        if (server != null) text = text.replace("%server%", server);
        text = text.replace("%total_votes%", String.valueOf(totalVotes));
        return text;
    }

    private void sendAsync(String webhookUrl, String jsonPayload) {
        core.getPlatform().getScheduler().runAsync(() -> sendSync(webhookUrl, jsonPayload));
    }

    private boolean sendSync(String webhookUrl, String jsonPayload) {
        try {
            URL url = new URL(webhookUrl);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("User-Agent", "Votify-Webhook");
            connection.setDoOutput(true);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);

            try (OutputStream stream = connection.getOutputStream()) {
                stream.write(jsonPayload.getBytes(StandardCharsets.UTF_8));
                stream.flush();
            }

            int responseCode = connection.getResponseCode();
            connection.disconnect();

            if (responseCode >= 200 && responseCode < 300) {
                if (core.getConfig().getBoolean("debug", false)) {
                    core.getPlatform().getLogger().info("[Webhook] Successfully sent payload (HTTP " + responseCode + ")");
                }
                return true;
            } else {
                core.getPlatform().getLogger().warning("[Webhook] Discord returned HTTP " + responseCode);
                return false;
            }
        } catch (Exception e) {
            core.getPlatform().getLogger().warning("[Webhook] Failed to send Discord webhook: " + e.getMessage());
            return false;
        }
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    static class JSONObject {
        private final StringBuilder sb = new StringBuilder("{");
        private boolean hasEntry = false;

        public void put(String key, String value) {
            appendComma();
            sb.append("\"").append(escapeJson(key)).append("\":");
            if (value == null) sb.append("null");
            else sb.append("\"").append(escapeJson(value)).append("\"");
        }

        public void put(String key, int value) {
            appendComma();
            sb.append("\"").append(escapeJson(key)).append("\":").append(value);
        }

        public void putObject(String key, JSONObject obj) {
            appendComma();
            sb.append("\"").append(escapeJson(key)).append("\":").append(obj.build());
        }

        public void putArray(String key, JSONArray arr) {
            appendComma();
            sb.append("\"").append(escapeJson(key)).append("\":").append(arr.build());
        }

        private void appendComma() {
            if (hasEntry) sb.append(",");
            hasEntry = true;
        }

        public String build() {
            return sb + "}";
        }

        @Override
        public String toString() {
            return build();
        }
    }

    static class JSONArray {
        private final StringBuilder sb = new StringBuilder("[");
        private boolean hasEntry = false;

        public void addObject(JSONObject obj) {
            if (hasEntry) sb.append(",");
            hasEntry = true;
            sb.append(obj.build());
        }

        public String build() {
            return sb + "]";
        }

        @Override
        public String toString() {
            return build();
        }
    }
}
