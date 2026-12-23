package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import vasconcelos.volleymatch.config.RateLimiter;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimiterTest {

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
    }

    @Test
    void should_block_when_limit_exceeded_within_same_minute() {
        RateLimiter limiter = new RateLimiter(at("2026-11-05T19:00:15Z"));

        assertThat(limiter.tryAcquire("1.2.3.4", 3)).isZero();
        assertThat(limiter.tryAcquire("1.2.3.4", 3)).isZero();
        assertThat(limiter.tryAcquire("1.2.3.4", 3)).isZero();
        assertThat(limiter.tryAcquire("1.2.3.4", 3)).isEqualTo(45);
    }

    @Test
    void should_count_each_ip_separately() {
        RateLimiter limiter = new RateLimiter(at("2026-11-05T19:00:15Z"));

        assertThat(limiter.tryAcquire("1.1.1.1", 1)).isZero();
        assertThat(limiter.tryAcquire("2.2.2.2", 1)).isZero();
        assertThat(limiter.tryAcquire("1.1.1.1", 1)).isPositive();
    }
}
