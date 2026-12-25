package dev.bookssmp;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** In memory only: survives relog, resets on restart. Keyed per type and slot, so re-rolls don't share cooldowns. */
public final class CooldownManager {
    private final Map<String, Long> ends = new HashMap<>();

    private static String key(UUID p, BookType t, boolean sneak) { return p + ":" + t + ":" + sneak; }

    void start(UUID p, BookType t, boolean sneak, double seconds) {
        ends.put(key(p, t, sneak), System.currentTimeMillis() + (long) (seconds * 1000));
    }

    /** Whole seconds left, rounded up; 0 means ready. */
    long left(UUID p, BookType t, boolean sneak) {
        long ms = ends.getOrDefault(key(p, t, sneak), 0L) - System.currentTimeMillis();
        return ms <= 0 ? 0 : (ms + 999) / 1000;
    }
}
