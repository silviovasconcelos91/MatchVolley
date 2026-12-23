package vasconcelos.volleymatch.config;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory fixed-window (1 minute) rate limiter.
 * Single-instance only: counters are not shared across replicas.
 */
@Component
@RequiredArgsConstructor
public class RateLimiter {

    private static final long WINDOW_MILLIS = 60_000L;

    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    /**
     * @param key what is limited: callers applying different limits must use different keys
     * @return 0 when the request is allowed, otherwise the number of seconds until the next window
     */
    public long tryAcquire(String key, int limitPerMinute) {
        long now = clock.millis();
        long windowId = now / WINDOW_MILLIS;
        Window window = windows.compute(key, (k, current) ->
                current == null || current.id() != windowId
                        ? new Window(windowId, 1)
                        : new Window(windowId, current.count() + 1));
        if (window.count() <= limitPerMinute) {
            return 0;
        }
        long remainingMillis = WINDOW_MILLIS - (now % WINDOW_MILLIS);
        return Math.max(1, (remainingMillis + 999) / 1000);
    }

    @Scheduled(fixedRate = WINDOW_MILLIS)
    public void evictStaleWindows() {
        long currentWindow = clock.millis() / WINDOW_MILLIS;
        windows.values().removeIf(w -> w.id() < currentWindow);
    }

    private record Window(long id, int count) {}
}
