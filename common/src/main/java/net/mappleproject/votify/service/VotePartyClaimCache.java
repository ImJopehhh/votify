package net.mappleproject.votify.service;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Bounded TTL deduplication cache blocking cross-server Vote Party double claims
 * when voteparty.scope is GLOBAL.
 */
public class VotePartyClaimCache {

    private final int maxEntries;
    private final long ttlMillis;
    private final LinkedHashMap<String, Long> claimed;

    public VotePartyClaimCache(int maxEntries, long ttlMillis) {
        this.maxEntries = Math.max(1, maxEntries);
        this.ttlMillis = Math.max(1000L, ttlMillis);
        this.claimed = new LinkedHashMap<>(16, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                return size() > VotePartyClaimCache.this.maxEntries;
            }
        };
    }

    public synchronized boolean markIfUnclaimed(String partyId, UUID playerUuid) {
        if (partyId == null || partyId.isBlank() || playerUuid == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        evictExpired(now);
        String key = partyId + ":" + playerUuid;
        Long existing = claimed.get(key);
        if (existing != null && (now - existing) <= ttlMillis) {
            return false;
        }
        claimed.put(key, now);
        return true;
    }

    private void evictExpired(long now) {
        Iterator<Map.Entry<String, Long>> it = claimed.entrySet().iterator();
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
