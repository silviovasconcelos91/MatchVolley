package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import vasconcelos.volleymatch.config.RateLimitFilter;
import vasconcelos.volleymatch.config.RateLimiter;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTest {

    private final RateLimitFilter filter = new RateLimitFilter(
            new RateLimiter(Clock.fixed(Instant.parse("2026-11-05T19:00:15Z"), ZoneOffset.UTC)), 1, 1, 1);

    /** The proxy may append its own header line: the client-controlled first line must not choose the counter. */
    @Test
    void should_key_on_last_header_line_when_client_sends_its_own_forwarded_for() throws Exception {
        assertThat(login("203.0.113.1", "192.0.2.1")).isEqualTo(200);
        assertThat(login("203.0.113.2", "192.0.2.1")).isEqualTo(429);
        assertThat(login("203.0.113.2", "192.0.2.2")).isEqualTo(200);
    }

    private int login(String spoofed, String appendedByProxy) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth:login");
        request.addHeader("X-Forwarded-For", spoofed);
        request.addHeader("X-Forwarded-For", appendedByProxy);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    /** CA-4 (MV-006): no property sets this limit, so its default is the one in production. */
    @Test
    void should_limit_member_additions_to_ten_per_minute_by_default() {
        Value limit = Stream.of(RateLimitFilter.class.getConstructors()[0].getParameters())
                .map(parameter -> parameter.getAnnotation(Value.class))
                .filter(value -> value != null && value.value().contains("add-member"))
                .findFirst().orElseThrow();

        assertThat(limit.value()).isEqualTo("${app.team.add-member-rate-limit-per-minute:10}");
    }
}
