package net.mappleproject.votify.votifier;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Parses and cryptographically validates Votifier v2 (HMAC-SHA256) and v1 (RSA-2048) streams.
 * Includes an adaptive RSA concurrency semaphore to protect 1-2 core proxies from RSA CPU starvation.
 */
public class VotifierProtocolParser {

    public static final int V2_MAGIC = 0x733A;
    public static final int MAX_V2_FRAME_BYTES = 4096;
    public static final int V1_RSA_BLOCK_BYTES = 256;
    private static final int CHALLENGE_LENGTH = 24;
    private static final String CHALLENGE_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final VotifierKeyManager keyManager;
    private final VoteReplayCache replayCache;
    private final boolean allowV1;
    private final long maxTimestampSkewMillis;
    private final Semaphore rsaConcurrencyLimiter;

    public VotifierProtocolParser(
            VotifierKeyManager keyManager,
            VoteReplayCache replayCache,
            boolean allowV1,
            long maxTimestampSkewMillis
    ) {
        this(keyManager, replayCache, allowV1, maxTimestampSkewMillis, Math.max(1, Runtime.getRuntime().availableProcessors()));
    }

    public VotifierProtocolParser(
            VotifierKeyManager keyManager,
            VoteReplayCache replayCache,
            boolean allowV1,
            long maxTimestampSkewMillis,
            int maxConcurrentRsa
    ) {
        this.keyManager = keyManager;
        this.replayCache = replayCache;
        this.allowV1 = allowV1;
        this.maxTimestampSkewMillis = Math.max(0L, maxTimestampSkewMillis);
        this.rsaConcurrencyLimiter = new Semaphore(Math.max(1, maxConcurrentRsa));
    }

    public static String generateChallenge() {
        StringBuilder sb = new StringBuilder(CHALLENGE_LENGTH);
        for (int i = 0; i < CHALLENGE_LENGTH; i++) {
            sb.append(CHALLENGE_ALPHABET.charAt(SECURE_RANDOM.nextInt(CHALLENGE_ALPHABET.length())));
        }
        return sb.toString();
    }

    public ParseResult parseFrame(InputStream in, OutputStream out, String expectedChallenge, String remoteIp) throws IOException {
        byte[] header = new byte[2];
        if (!readUpTo(in, header, 0, 2)) {
            return ParseResult.failure("Connection closed before sending payload", false);
        }

        int magic = ((header[0] & 0xFF) << 8) | (header[1] & 0xFF);
        if (magic == V2_MAGIC) {
            return parseV2(in, out, expectedChallenge, remoteIp);
        }
        return parseV1(in, header, remoteIp);
    }

    private ParseResult parseV2(InputStream in, OutputStream out, String expectedChallenge, String remoteIp) throws IOException {
        byte[] lenBytes = new byte[2];
        if (!readUpTo(in, lenBytes, 0, 2)) {
            writeV2Error(out, "Incomplete header", "Unexpected end of stream");
            return ParseResult.failure("Incomplete Votifier v2 frame header", false);
        }

        int length = ((lenBytes[0] & 0xFF) << 8) | (lenBytes[1] & 0xFF);
        if (length <= 0 || length > MAX_V2_FRAME_BYTES) {
            writeV2Error(out, "Invalid frame length", "Frame length out of bounds");
            return ParseResult.failure("Votifier v2 frame length out of bounds (" + length + ")", false);
        }

        byte[] frameBytes = new byte[length];
        if (!readUpTo(in, frameBytes, 0, length)) {
            writeV2Error(out, "Incomplete frame", "Unexpected end of stream");
            return ParseResult.failure("Incomplete Votifier v2 payload", false);
        }

        String rawOuter = new String(frameBytes, StandardCharsets.UTF_8);
        JsonObject outer;
        try {
            JsonElement parsed = JsonParser.parseString(rawOuter);
            if (!parsed.isJsonObject()) {
                writeV2Error(out, "Malformed JSON", "Root payload must be a JSON object");
                return ParseResult.failure("Malformed Votifier v2 JSON root", false);
            }
            outer = parsed.getAsJsonObject();
        } catch (JsonSyntaxException e) {
            writeV2Error(out, "Malformed JSON", "Unable to parse request JSON");
            return ParseResult.failure("Malformed Votifier v2 JSON", false);
        }

        String payloadStr = getRequiredString(outer, "payload");
        String signatureB64 = getRequiredString(outer, "signature");
        if (payloadStr == null || signatureB64 == null) {
            writeV2Error(out, "Missing fields", "Payload and signature are required");
            return ParseResult.failure("Missing Votifier v2 payload or signature", false);
        }

        JsonObject payload;
        try {
            JsonElement innerParsed = JsonParser.parseString(payloadStr);
            if (!innerParsed.isJsonObject()) {
                writeV2Error(out, "Malformed payload", "Inner payload must be a JSON object");
                return ParseResult.failure("Malformed Votifier v2 inner payload", false);
            }
            payload = innerParsed.getAsJsonObject();
        } catch (JsonSyntaxException e) {
            writeV2Error(out, "Malformed payload", "Unable to parse inner payload JSON");
            return ParseResult.failure("Malformed Votifier v2 inner payload JSON", false);
        }

        String challenge = getRequiredString(payload, "challenge");
        if (challenge == null || expectedChallenge == null
                || !MessageDigest.isEqual(
                        challenge.getBytes(StandardCharsets.UTF_8),
                        expectedChallenge.getBytes(StandardCharsets.UTF_8))) {
            writeV2Error(out, "Invalid challenge", "Challenge mismatch");
            return ParseResult.failure("Votifier v2 challenge mismatch", false);
        }

        String serviceName = getRequiredString(payload, "serviceName");
        String username = getRequiredString(payload, "username");
        String address = VoteInputValidator.sanitizeAddress(getOptionalString(payload, "address", remoteIp));
        Long timestampVal = getTimestampMillis(payload.get("timestamp"));

        if (timestampVal == null || !isTimestampFresh(timestampVal)) {
            writeV2Error(out, "Invalid timestamp", "Timestamp outside allowed skew window");
            return ParseResult.failure("Votifier v2 timestamp invalid or expired", false);
        }

        if (!VoteInputValidator.isValidUsername(username) || !VoteInputValidator.isValidServiceName(serviceName)) {
            writeV2Error(out, "Invalid payload", "Invalid username or service name");
            return ParseResult.failure("invalid username or service name", false);
        }

        String token = keyManager.resolveToken(serviceName);
        if (token == null) {
            writeV2Error(out, "Server configuration error", "No valid token configured for service");
            return ParseResult.failure("No valid Votifier v2 token configured", false);
        }

        byte[] providedSig;
        try {
            providedSig = Base64.getDecoder().decode(signatureB64);
        } catch (IllegalArgumentException e) {
            writeV2Error(out, "Invalid signature", "Malformed base64 signature");
            return ParseResult.failure("malformed base64 signature", false);
        }

        byte[] expectedMac;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            expectedMac = mac.doFinal(payloadStr.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            writeV2Error(out, "Internal error", "Unable to verify signature");
            return ParseResult.failure("HMAC verification error", false);
        }

        if (!MessageDigest.isEqual(expectedMac, providedSig)) {
            writeV2Error(out, "Invalid signature", "Signature verification failed");
            return ParseResult.failure("signature verification failed", false);
        }

        String replayKey = "v2:" + VoteReplayCache.sha256Hex((expectedChallenge + ":" + signatureB64).getBytes(StandardCharsets.UTF_8));
        if (!replayCache.checkAndRecord(replayKey)) {
            writeV2Error(out, "Duplicate vote", "Duplicate vote packet rejected");
            return ParseResult.replay("Blocked replayed Votifier v2 packet");
        }

        out.write("{\"status\":\"ok\"}\n".getBytes(StandardCharsets.UTF_8));
        out.flush();

        return ParseResult.success(new VotePacket(
                username,
                serviceName,
                address,
                String.valueOf(timestampVal),
                2
        ));
    }

    private ParseResult parseV1(InputStream in, byte[] firstTwo, String remoteIp) throws IOException {
        if (!allowV1) {
            return ParseResult.failure("Votifier v1 protocol is disabled", false);
        }

        byte[] block = new byte[V1_RSA_BLOCK_BYTES];
        block[0] = firstTwo[0];
        block[1] = firstTwo[1];
        if (!readUpTo(in, block, 2, V1_RSA_BLOCK_BYTES - 2)) {
            return ParseResult.failure("Incomplete Votifier v1 RSA block", false);
        }

        if (!replayCache.checkAndRecordBytes(block)) {
            return ParseResult.replay("Blocked replayed Votifier v1 packet");
        }

        if (keyManager.getPrivateKey() == null) {
            return ParseResult.failure("RSA private key is not loaded", false);
        }

        byte[] decrypted;
        boolean acquired = false;
        try {
            acquired = rsaConcurrencyLimiter.tryAcquire(1500L, TimeUnit.MILLISECONDS);
            if (!acquired) {
                return ParseResult.failure("RSA decryption busy (CPU saturation guard)", false);
            }
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.DECRYPT_MODE, keyManager.getPrivateKey());
            decrypted = cipher.doFinal(block);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ParseResult.failure("RSA decryption interrupted", false);
        } catch (GeneralSecurityException e) {
            return ParseResult.failure("Votifier v1 RSA decryption failed", false);
        } finally {
            if (acquired) {
                rsaConcurrencyLimiter.release();
            }
        }

        String decoded = new String(decrypted, StandardCharsets.UTF_8);
        String[] lines = decoded.split("\n", -1);
        if (lines.length < 5 || !"VOTE".equals(lines[0].trim())) {
            return ParseResult.failure("Malformed Votifier v1 vote block", false);
        }

        String serviceName = lines[1].trim();
        String username = lines[2].trim();
        String address = VoteInputValidator.sanitizeAddress(lines[3].isBlank() ? remoteIp : lines[3]);
        String timestampRaw = lines[4].trim();

        if (!VoteInputValidator.isValidUsername(username) || !VoteInputValidator.isValidServiceName(serviceName)) {
            return ParseResult.failure("invalid username or service name", false);
        }

        if (!timestampRaw.isEmpty()) {
            try {
                long parsedTs = Long.parseLong(timestampRaw);
                long tsMillis = normalizeEpochMillis(parsedTs);
                if (!isTimestampFresh(tsMillis)) {
                    return ParseResult.failure("Votifier v1 timestamp outside allowed skew window", false);
                }
            } catch (NumberFormatException ignored) {
            }
        }

        return ParseResult.success(new VotePacket(
                username,
                serviceName,
                address,
                timestampRaw,
                1
        ));
    }

    private boolean isTimestampFresh(long timestampMillis) {
        if (maxTimestampSkewMillis <= 0) {
            return true;
        }
        long diff = Math.abs(System.currentTimeMillis() - timestampMillis);
        return diff <= maxTimestampSkewMillis;
    }

    private static Long getTimestampMillis(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive prim = element.getAsJsonPrimitive();
        try {
            long raw;
            if (prim.isNumber()) {
                raw = prim.getAsLong();
            } else if (prim.isString()) {
                raw = Long.parseLong(prim.getAsString().trim());
            } else {
                return null;
            }
            return normalizeEpochMillis(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static long normalizeEpochMillis(long rawEpoch) {
        return Math.abs(rawEpoch) < 10_000_000_000L ? rawEpoch * 1000L : rawEpoch;
    }

    private static String getRequiredString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            return null;
        }
        return el.getAsString();
    }

    private static String getOptionalString(JsonObject obj, String key, String fallback) {
        String val = getRequiredString(obj, key);
        return (val == null || val.isBlank()) ? fallback : val;
    }

    private static void writeV2Error(OutputStream out, String cause, String error) {
        if (out == null) return;
        try {
            JsonObject obj = new JsonObject();
            obj.addProperty("status", "error");
            obj.addProperty("cause", cause);
            obj.addProperty("error", error);
            out.write((obj + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (IOException ignored) {
        }
    }

    private static boolean readUpTo(InputStream in, byte[] target, int offset, int length) throws IOException {
        int remaining = length;
        int pos = offset;
        while (remaining > 0) {
            int read;
            try {
                read = in.read(target, pos, remaining);
            } catch (EOFException e) {
                return false;
            }
            if (read < 0) {
                return false;
            }
            pos += read;
            remaining -= read;
        }
        return true;
    }

    public boolean isAllowV1() {
        return allowV1;
    }

    public static final class ParseResult {
        private final boolean success;
        private final VotePacket packet;
        private final boolean replay;
        private final String errorReason;

        private ParseResult(boolean success, VotePacket packet, boolean replay, String errorReason) {
            this.success = success;
            this.packet = packet;
            this.replay = replay;
            this.errorReason = errorReason;
        }

        public static ParseResult success(VotePacket packet) {
            return new ParseResult(true, packet, false, null);
        }

        public static ParseResult replay(String reason) {
            return new ParseResult(false, null, true, reason);
        }

        public static ParseResult failure(String reason, boolean replay) {
            return new ParseResult(false, null, replay, reason);
        }

        public boolean isSuccess() {
            return success;
        }

        public VotePacket packet() {
            return packet;
        }

        public boolean isReplay() {
            return replay;
        }

        public String errorReason() {
            return errorReason;
        }
    }
}
