package com.vendoryx.service;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * In-memory live viewers for public product detail.
 * Stores only anonymous UUID sessionIds + lastSeen millis (no IP / PII).
 */
public final class ProductViewingTracker {

    /** A session counts as active while lastSeen is within this window. */
    public static final long ACTIVE_WINDOW_MS = 45_000L;

    private static final long CLEANUP_INTERVAL_MS = 60_000L;
    private static final ProductViewingTracker INSTANCE = new ProductViewingTracker();

    /** productId -> (sessionId -> lastSeenEpochMs) */
    private final ConcurrentHashMap<Long, ConcurrentHashMap<String, Long>> viewers =
            new ConcurrentHashMap<>();

    private final AtomicBoolean cleanupStarted = new AtomicBoolean(false);
    private ScheduledExecutorService cleaner;

    private ProductViewingTracker() {}

    public static ProductViewingTracker getInstance() {
        INSTANCE.ensureCleanupStarted();
        return INSTANCE;
    }

    /**
     * Record a viewing heartbeat. Returns the number of sessions with
     * {@code lastSeen} within {@link #ACTIVE_WINDOW_MS}.
     */
    public int heartbeat(long productId, String sessionId) {
        long now = System.currentTimeMillis();
        ConcurrentHashMap<String, Long> bySession =
                viewers.computeIfAbsent(productId, id -> new ConcurrentHashMap<>());
        bySession.put(sessionId, now);
        return countActive(bySession, now);
    }

    /** Active viewers for a product without updating any session. */
    public int activeCount(long productId) {
        ConcurrentHashMap<String, Long> bySession = viewers.get(productId);
        if (bySession == null || bySession.isEmpty()) {
            return 0;
        }
        return countActive(bySession, System.currentTimeMillis());
    }

    private void ensureCleanupStarted() {
        if (!cleanupStarted.compareAndSet(false, true)) {
            return;
        }
        cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "product-viewing-cleanup");
            t.setDaemon(true);
            return t;
        });
        cleaner.scheduleAtFixedRate(this::cleanupStale, CLEANUP_INTERVAL_MS, CLEANUP_INTERVAL_MS,
                TimeUnit.MILLISECONDS);
    }

    /** Drop sessions older than the active window; remove empty product maps. */
    void cleanupStale() {
        long now = System.currentTimeMillis();
        long cutoff = now - ACTIVE_WINDOW_MS;
        Iterator<Map.Entry<Long, ConcurrentHashMap<String, Long>>> products =
                viewers.entrySet().iterator();
        while (products.hasNext()) {
            Map.Entry<Long, ConcurrentHashMap<String, Long>> productEntry = products.next();
            ConcurrentHashMap<String, Long> bySession = productEntry.getValue();
            Iterator<Map.Entry<String, Long>> sessions = bySession.entrySet().iterator();
            while (sessions.hasNext()) {
                Map.Entry<String, Long> session = sessions.next();
                if (session.getValue() < cutoff) {
                    sessions.remove();
                }
            }
            if (bySession.isEmpty()) {
                products.remove();
            }
        }
    }

    private static int countActive(ConcurrentHashMap<String, Long> bySession, long now) {
        long cutoff = now - ACTIVE_WINDOW_MS;
        int count = 0;
        for (Long lastSeen : bySession.values()) {
            if (lastSeen != null && lastSeen >= cutoff) {
                count++;
            }
        }
        return count;
    }
}
