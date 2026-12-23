package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = "app.live.rate-limit-per-minute=3")
class PublicLiveRateLimitIT extends BaseIT {

    /** Frozen: the requests of one test cannot straddle two rate limit windows. */
    @TestBean
    private Clock clock;

    static Clock clock() {
        return Clock.fixed(Instant.parse("2026-11-05T19:00:15Z"), ZoneOffset.UTC);
    }

    @LocalServerPort
    private int port;

    private ResponseEntity<String> get(String ip) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Forwarded-For", "198.51.100.1, " + ip);
        return restTemplate.exchange("/api/v1/public/live/ZZZZZZ", HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    @Test
    void should_return429_when_ip_exceeds_limit() {
        get("192.0.2.10");
        get("192.0.2.10");
        get("192.0.2.10");

        ResponseEntity<String> blocked = get("192.0.2.10");
        ResponseEntity<String> otherIp = get("192.0.2.11");

        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(blocked.getHeaders().getFirst("Retry-After")).isNotBlank();
        assertThat(blocked.getBody()).contains("\"status\":429");
        assertThat(otherIp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }


    /** Spring MVC decodes the path before routing: an encoded variant must not escape the limit. */
    @Test
    void should_return429_when_limit_is_exceeded_through_percent_encoded_path() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Forwarded-For", "192.0.2.20");
        URI encoded = URI.create("http://localhost:" + port + "/api/v1/%70ublic/live/ZZZZZZ");
        for (int i = 0; i < 3; i++) {
            restTemplate.exchange(encoded, HttpMethod.GET, new HttpEntity<>(headers), String.class);
        }

        ResponseEntity<String> blocked =
                restTemplate.exchange(encoded, HttpMethod.GET, new HttpEntity<>(headers), String.class);

        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }
}
