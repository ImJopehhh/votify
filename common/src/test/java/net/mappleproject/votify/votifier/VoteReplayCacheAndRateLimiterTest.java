package net.mappleproject.votify.votifier;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class VoteReplayCacheAndRateLimiterTest {

    @Test
    void replayCacheBlocksDuplicatesAndRespectsCapacity() {
        VoteReplayCache cache = new VoteReplayCache(3, 60_000L);
        byte[] packet = "sample-rsa-ciphertext".getBytes(StandardCharsets.UTF_8);

        assertTrue(cache.checkAndRecordBytes(packet));
        assertFalse(cache.checkAndRecordBytes(packet));

        assertTrue(cache.checkAndRecord("fp-2"));
        assertTrue(cache.checkAndRecord("fp-3"));
        assertTrue(cache.checkAndRecord("fp-4"));
        assertTrue(cache.size() <= 3);
    }

    @Test
    void rateLimiterEnforcesPerIpLimitAndThrottlesLogs() {
        IncomingVoteRateLimiter limiter = new IncomingVoteRateLimiter(3, 60_000L);

        assertTrue(limiter.allowConnection("198.51.100.24"));
        assertTrue(limiter.allowConnection("198.51.100.24"));
        assertTrue(limiter.allowConnection("198.51.100.24"));
        assertFalse(limiter.allowConnection("198.51.100.24"));

        // Different IP remains unaffected
        assertTrue(limiter.allowConnection("203.0.113.10"));

        // Log warning throttled per IP
        assertTrue(limiter.shouldLogSecurityWarning("198.51.100.24"));
        assertFalse(limiter.shouldLogSecurityWarning("198.51.100.24"));

        limiter.recordRateLimitBlock();
        limiter.recordReplayBlock();
        assertEquals(1, limiter.getBlockedRateLimitCount());
        assertEquals(1, limiter.getBlockedReplayCount());
    }
}
