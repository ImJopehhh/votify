package net.mappleproject.votify.votifier;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-IP sliding-window connection rate limiter and security log flood guard.
 */
public class IncomingVoteRateLimiter {

    private static final long WINDOW_MILLIS = 60_000L;
    private static final int MAX_TRACKED_IPS = 10_000;

    private final int maxRequestsPerMinute;
    private final long logThrottleMillis;
    private final ConcurrentHashMap<String, Deque<Long>> buckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> lastLogTimes = new ConcurrentHashMap<>();
    private final AtomicLong blockedRateLimitCount = new AtomicLong(0);
    private final AtomicLong blockedReplayCount = new AtomicLong(0);

    public IncomingVoteRateLimiter(int maxRequestsPerMinute, long logThrottleMillis) {
        this.maxRequestsPerMinute = Math.max(1, maxRequestsPerMinute);
        this.logThrottleMillis = Math.max(1000L, logThrottleMillis);
    }

    public boolean allowConnection(String ip) {
        String key = (ip == null || ip.isBlank()) ? "unknown" : ip;
        long now = System.currentTimeMillis();

        if (buckets.size() >= MAX_TRACKED_IPS && !buckets.containsKey(key)) {
            pruneOldBuckets(now);
            if (buckets.size() >= MAX_TRACKED_IPS) {
                return false;
            }
        }

        Deque<Long> deque = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            long cutoff = now - WINDOW_MILLIS;
            while (!deque.isEmpty() && deque.peekFirst() < cutoff) {
                deque.pollFirst();
            }
            if (deque.size() >= maxRequestsPerMinute) {
                return false;
            }
            deque.addLast(now);
            return true;
        }
    }

    public boolean shouldLogSecurityWarning(String ip) {
        String key = (ip == null || ip.isBlank()) ? "unknown" : ip;
        long now = System.currentTimeMillis();
        if (lastLogTimes.size() >= MAX_TRACKED_IPS && !lastLogTimes.containsKey(key)) {
            lastLogTimes.entrySet().removeIf(e -> (now - e.getValue()) > logThrottleMillis);
        }
        Long previous = lastLogTimes.get(key);
        if (previous != null && (now - previous) < logThrottleMillis) {
            return false;
        }
        lastLogTimes.put(key, now);
        return true;
    }

    public void recordRateLimitBlock() {
        blockedRateLimitCount.incrementAndGet();
    }

    public void recordReplayBlock() {
        blockedReplayCount.incrementAndGet();
    }

    public long getBlockedRateLimitCount() {
        return blockedRateLimitCount.get();
    }

    public long getBlockedReplayCount() {
        return blockedReplayCount.get();
    }

    private void pruneOldBuckets(long now) {
        long cutoff = now - WINDOW_MILLIS;
        Iterator<Map.Entry<String, Deque<Long>>> it = buckets.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Deque<Long>> entry = it.next();
            Deque<Long> deque = entry.getValue();
            synchronized (deque) {
                while (!deque.isEmpty() && deque.peekFirst() < cutoff) {
                    deque.pollFirst();
                }
                if (deque.isEmpty()) {
                    it.remove();
                }
            }
        }
    }
}
