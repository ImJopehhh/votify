package net.mappleproject.votify.votifier;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.PublicKey;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VotifierProtocolParserTest {

    @TempDir
    Path tempDir;

    private VotifierKeyManager keyManager;
    private VoteReplayCache replayCache;
    private VotifierProtocolParser parser;
    private String defaultToken;

    @BeforeEach
    void setUp() throws Exception {
        Map<String, String> tokens = new HashMap<>();
        tokens.put("default", "");
        keyManager = new VotifierKeyManager(tempDir.resolve("rsa"), tokens);
        keyManager.loadOrGenerateKeys();
        defaultToken = keyManager.getOrGenerateDefaultToken();
        replayCache = new VoteReplayCache(1000, 600_000L);
        parser = new VotifierProtocolParser(keyManager, replayCache, true, 300_000L);
    }

    @Test
    void parsesValidV2HmacPacketAndWritesOkAck() throws Exception {
        String challenge = "ChallengeToken1234567890";
        long nowSeconds = System.currentTimeMillis() / 1000L;
        byte[] frame = buildV2Frame("Minecraft-MP.com", "ImJopeh", "198.51.100.24", nowSeconds, challenge, defaultToken);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        VotifierProtocolParser.ParseResult result = parser.parseFrame(new ByteArrayInputStream(frame), out, challenge, "198.51.100.24");

        assertTrue(result.isSuccess());
        assertEquals(2, result.packet().protocolVersion());
        assertEquals("ImJopeh", result.packet().username());
        assertEquals("Minecraft-MP.com", result.packet().serviceName());
        assertEquals("{\"status\":\"ok\"}\n", out.toString(StandardCharsets.UTF_8));
    }

    @Test
    void rejectsV2TamperedSignatureWrongChallengeExpiredTimestampAndOversizedFrame() throws Exception {
        String challenge = "ChallengeToken1234567890";
        long nowSeconds = System.currentTimeMillis() / 1000L;

        // 1. Tampered signature
        byte[] badSig = buildV2Frame("Minecraft-MP.com", "ImJopeh", "1.2.3.4", nowSeconds, challenge, "WrongTokenSecretValue12345");
        ByteArrayOutputStream out1 = new ByteArrayOutputStream();
        VotifierProtocolParser.ParseResult r1 = parser.parseFrame(new ByteArrayInputStream(badSig), out1, challenge, "1.2.3.4");
        assertFalse(r1.isSuccess());
        assertTrue(out1.toString(StandardCharsets.UTF_8).contains("\"status\":\"error\""));

        // 2. Wrong challenge
        byte[] badChallenge = buildV2Frame("Minecraft-MP.com", "ImJopeh", "1.2.3.4", nowSeconds, "WrongChallenge", defaultToken);
        VotifierProtocolParser.ParseResult r2 = parser.parseFrame(new ByteArrayInputStream(badChallenge), new ByteArrayOutputStream(), challenge, "1.2.3.4");
        assertFalse(r2.isSuccess());

        // 3. Expired timestamp (> 300s skew)
        byte[] expired = buildV2Frame("Minecraft-MP.com", "ImJopeh", "1.2.3.4", nowSeconds - 900, challenge, defaultToken);
        VotifierProtocolParser.ParseResult r3 = parser.parseFrame(new ByteArrayInputStream(expired), new ByteArrayOutputStream(), challenge, "1.2.3.4");
        assertFalse(r3.isSuccess());

        // 4. Oversized frame length spoofing (0xFFFF)
        ByteArrayOutputStream spoofOut = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(spoofOut);
        dos.writeShort(0x733A);
        dos.writeShort(65535);
        dos.flush();
        VotifierProtocolParser.ParseResult r4 = parser.parseFrame(new ByteArrayInputStream(spoofOut.toByteArray()), new ByteArrayOutputStream(), challenge, "1.2.3.4");
        assertFalse(r4.isSuccess());
    }

    @Test
    void rejectsV2CommandInjectionUsername() throws Exception {
        String challenge = "ChallengeToken1234567890";
        long nowSeconds = System.currentTimeMillis() / 1000L;
        byte[] injection = buildV2Frame("Minecraft-MP.com", "Steve; op hacker", "1.2.3.4", nowSeconds, challenge, defaultToken);

        VotifierProtocolParser.ParseResult result = parser.parseFrame(new ByteArrayInputStream(injection), new ByteArrayOutputStream(), challenge, "1.2.3.4");
        assertFalse(result.isSuccess());
    }

    @Test
    void parsesValidV1RsaPacketAndBlocksReplay() throws Exception {
        long nowSeconds = System.currentTimeMillis() / 1000L;
        byte[] encrypted = buildV1Block(keyManager.getPublicKey(), "TopG", "ImJopeh", "203.0.113.10", String.valueOf(nowSeconds));

        ByteArrayOutputStream out1 = new ByteArrayOutputStream();
        VotifierProtocolParser.ParseResult first = parser.parseFrame(new ByteArrayInputStream(encrypted), out1, "ignored", "203.0.113.10");
        assertTrue(first.isSuccess());
        assertEquals(1, first.packet().protocolVersion());
        assertEquals("ImJopeh", first.packet().username());
        assertEquals("TopG", first.packet().serviceName());
        assertEquals(0, out1.size()); // v1 writes nothing

        // Replay exact same ciphertext -> must be blocked before RSA
        VotifierProtocolParser.ParseResult replay = parser.parseFrame(new ByteArrayInputStream(encrypted), new ByteArrayOutputStream(), "ignored", "203.0.113.10");
        assertFalse(replay.isSuccess());
        assertTrue(replay.isReplay());
    }

    @Test
    void rejectsV1WhenDisabledAndClosesSilentlyOnCorruptBlock() throws Exception {
        VotifierProtocolParser v2Only = new VotifierProtocolParser(keyManager, replayCache, false, 300_000L);
        byte[] encrypted = buildV1Block(keyManager.getPublicKey(), "TopG", "ImJopeh", "203.0.113.10", String.valueOf(System.currentTimeMillis() / 1000L));
        assertFalse(v2Only.parseFrame(new ByteArrayInputStream(encrypted), new ByteArrayOutputStream(), "c", "203.0.113.10").isSuccess());

        byte[] corrupt = new byte[256];
        corrupt[0] = 0x11;
        ByteArrayOutputStream errOut = new ByteArrayOutputStream();
        assertFalse(parser.parseFrame(new ByteArrayInputStream(corrupt), errOut, "c", "203.0.113.10").isSuccess());
        assertEquals(0, errOut.size()); // No padding oracle / error text leaked for v1
    }

    static byte[] buildV2Frame(String service, String user, String addr, long ts, String challenge, String token) throws Exception {
        JsonObject payload = new JsonObject();
        payload.addProperty("serviceName", service);
        payload.addProperty("username", user);
        payload.addProperty("address", addr);
        payload.addProperty("timestamp", ts);
        payload.addProperty("challenge", challenge);
        String payloadStr = payload.toString();

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = Base64.getEncoder().encodeToString(mac.doFinal(payloadStr.getBytes(StandardCharsets.UTF_8)));

        JsonObject outer = new JsonObject();
        outer.addProperty("payload", payloadStr);
        outer.addProperty("signature", sig);
        byte[] jsonBytes = outer.toString().getBytes(StandardCharsets.UTF_8);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeShort(0x733A);
        dos.writeShort(jsonBytes.length);
        dos.write(jsonBytes);
        dos.flush();
        return baos.toByteArray();
    }

    static byte[] buildV1Block(PublicKey publicKey, String service, String user, String addr, String ts) throws Exception {
        String raw = "VOTE\n" + service + "\n" + user + "\n" + addr + "\n" + ts + "\n";
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, publicKey);
        return cipher.doFinal(raw.getBytes(StandardCharsets.UTF_8));
    }
}
