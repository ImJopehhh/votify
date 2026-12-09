package net.mappleproject.votify.bridge;

import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bounded TTL cache rejecting replayed 128-bit bridge nonces.
 */
public class NonceReplayCache {

    private final int maxEntries;
    private final long ttlMillis;
    private final LinkedHashMap<String, Long> seen;

    public NonceReplayCache(int maxEntries, long ttlMillis) {
        this.maxEntries = Math.max(1, maxEntries);
        this.ttlMillis = Math.max(1000L, ttlMillis);
        this.seen = new LinkedHashMap<>(16, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                return size() > NonceReplayCache.this.maxEntries;
            }
        };
    }

    public synchronized boolean checkAndRecord(byte[] nonce) {
        if (nonce == null || nonce.length != BridgeConstants.NONCE_BYTES) {
            return false;
        }
        String key = HexFormat.of().formatHex(nonce);
        long now = System.currentTimeMillis();
        evictExpired(now);
        Long existing = seen.get(key);
        if (existing != null && (now - existing) <= ttlMillis) {
            return false;
        }
        seen.put(key, now);
        return true;
    }

    public synchronized int size() {
        evictExpired(System.currentTimeMillis());
        return seen.size();
    }

    private void evictExpired(long now) {
        Iterator<Map.Entry<String, Long>> it = seen.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> entry = it.next();
            if ((now - entry.getValue()) > ttlMillis) {
                it.remove();
            } else {
                break;
            }
        }
    }
}
