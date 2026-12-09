package net.mappleproject.votify.votifier;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bounded TTL replay cache preventing duplicate playback of captured v1 or v2 vote packets.
 */
public class VoteReplayCache {

    private final int maxEntries;
    private final long ttlMillis;
    private final LinkedHashMap<String, Long> seen;

    public VoteReplayCache(int maxEntries, long ttlMillis) {
        this.maxEntries = Math.max(1, maxEntries);
        this.ttlMillis = Math.max(1000L, ttlMillis);
        this.seen = new LinkedHashMap<>(16, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                return size() > VoteReplayCache.this.maxEntries;
            }
        };
    }

    public boolean checkAndRecordBytes(byte[] rawBytes) {
        if (rawBytes == null) {
            return false;
        }
        return checkAndRecord("bytes:" + sha256Hex(rawBytes));
    }

    public synchronized boolean checkAndRecord(String fingerprint) {
        if (fingerprint == null || fingerprint.isEmpty()) {
            return false;
        }
        long now = System.currentTimeMillis();
        evictExpired(now);
        Long existing = seen.get(fingerprint);
        if (existing != null && (now - existing) <= ttlMillis) {
            return false;
        }
        seen.put(fingerprint, now);
        return true;
    }

    public synchronized int size() {
        evictExpired(System.currentTimeMillis());
        return seen.size();
    }

    public synchronized void clear() {
        seen.clear();
    }

    private void evictExpired(long now) {
        Iterator<Map.Entry<String, Long>> it = seen.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> entry = it.next();
            if ((now - entry.getValue()) > ttlMillis) {
                it.remove();
            } else {
                // Insertion-ordered map: once within TTL, remaining entries are newer
                break;
            }
        }
    }

    public static String sha256Hex(byte[] input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
