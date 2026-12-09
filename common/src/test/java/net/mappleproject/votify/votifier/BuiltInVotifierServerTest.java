package net.mappleproject.votify.votifier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class BuiltInVotifierServerTest {

    @TempDir
    Path tempDir;

    private BuiltInVotifierServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void acceptsRealTcpV2AndV1VotesAndKillsSlowlorisConnections() throws Exception {
        Map<String, String> tokens = new HashMap<>();
        tokens.put("default", "");
        VotifierKeyManager keyManager = new VotifierKeyManager(tempDir.resolve("rsa"), tokens);
        keyManager.loadOrGenerateKeys();
        String token = keyManager.getOrGenerateDefaultToken();

        VoteReplayCache replayCache = new VoteReplayCache(1000, 600_000L);
        VotifierProtocolParser parser = new VotifierProtocolParser(keyManager, replayCache, true, 300_000L);
        IncomingVoteRateLimiter rateLimiter = new IncomingVoteRateLimiter(20, 60_000L);

        List<VotePacket> received = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch latch = new CountDownLatch(2);
        List<String> infoLogs = Collections.synchronizedList(new ArrayList<>());
        List<String> warnLogs = Collections.synchronizedList(new ArrayList<>());

        server = new BuiltInVotifierServer(
                "127.0.0.1",
                0,
                16,
                500,
                800,
                parser,
                rateLimiter,
                packet -> {
                    received.add(packet);
                    latch.countDown();
                },
                infoLogs::add,
                warnLogs::add
        );
        server.start();
        int port = server.getBoundPort();
        assertTrue(port > 0);

        // 1. Slowloris client: opens socket, reads banner, sends 1 byte, and stalls -> server drops it without blocking others
        try (Socket slow = new Socket("127.0.0.1", port)) {
            slow.setSoTimeout(3000);
            BufferedReader br = new BufferedReader(new InputStreamReader(slow.getInputStream(), StandardCharsets.UTF_8));
            String banner = br.readLine();
            assertNotNull(banner);
            assertTrue(banner.startsWith("VOTIFIER 2 "));
            slow.getOutputStream().write(0x73);
            slow.getOutputStream().flush();
            // Wait until server closes socket on timeout/deadline
            assertEquals(-1, slow.getInputStream().read());
        }

        // 2. Valid V2 client (like minecraft-mp.net)
        try (Socket v2 = new Socket("127.0.0.1", port)) {
            v2.setSoTimeout(3000);
            BufferedReader br = new BufferedReader(new InputStreamReader(v2.getInputStream(), StandardCharsets.UTF_8));
            String banner = br.readLine();
            assertNotNull(banner);
            String challenge = banner.substring("VOTIFIER 2 ".length()).trim();

            byte[] frame = VotifierProtocolParserTest.buildV2Frame(
                    "Minecraft-MP.com", "ImJopeh", "198.51.100.24",
                    System.currentTimeMillis() / 1000L, challenge, token);
            OutputStream out = v2.getOutputStream();
            out.write(frame);
            out.flush();

            String ack = br.readLine();
            assertEquals("{\"status\":\"ok\"}", ack);
        }

        // 3. Valid V1 client
        try (Socket v1 = new Socket("127.0.0.1", port)) {
            v1.setSoTimeout(3000);
            BufferedReader br = new BufferedReader(new InputStreamReader(v1.getInputStream(), StandardCharsets.UTF_8));
            assertNotNull(br.readLine());
            byte[] block = VotifierProtocolParserTest.buildV1Block(
                    keyManager.getPublicKey(), "TopG", "PlayerTwo", "203.0.113.10",
                    String.valueOf(System.currentTimeMillis() / 1000L));
            v1.getOutputStream().write(block);
            v1.getOutputStream().flush();
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertEquals(2, received.size());
        assertTrue(infoLogs.stream().anyMatch(l -> l.contains("Accepted vote") && l.contains("Minecraft-MP.com")));
    }
}
