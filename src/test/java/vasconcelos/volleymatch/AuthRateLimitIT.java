package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** Credential endpoints are rate limited per IP, whatever the percent-encoding of the path. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.auth.rate-limit-per-minute=3")
@ActiveProfiles("test")
@AutoConfigureTestRestTemplate
class AuthRateLimitIT {

    @Autowired
    private TestRestTemplate restTemplate;

    /** Frozen: the requests of one test cannot straddle two rate limit windows. */
    @TestBean
    private Clock clock;

    static Clock clock() {
        return Clock.fixed(Instant.parse("2026-11-05T19:00:15Z"), ZoneOffset.UTC);
    }

    @LocalServerPort
    private int port;

    @ParameterizedTest
    @ValueSource(strings = {"auth:login", "auth:register", "auth:resend-verification"})
    void should_return429_when_ip_exceeds_limit_on_credential_endpoint(String action) {
        String ip = "192.0.2." + action.length();
        for (int i = 0; i < 3; i++) {
            assertThat(post(action, ip).getStatusCode()).isNotEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        }

        ResponseEntity<String> blocked = post(action, ip);

        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(blocked.getHeaders().getFirst("Retry-After")).isNotBlank();
        assertThat(blocked.getBody()).isEqualTo("{\"data\":null,\"message\":\"Too many requests\",\"status\":429}");
        assertThat(post(action, "198.51.100." + action.length()).getStatusCode())
                .isNotEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void should_share_the_same_counter_when_path_is_percent_encoded() {
        for (int i = 0; i < 3; i++) {
            post("auth:login", "192.0.2.50");
        }

        assertThat(post("%61uth:login", "192.0.2.50").getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    /** Clients refresh every two minutes, possibly many behind one club network: not a credential guess. */
    @Test
    void should_not_limit_refresh_when_many_clients_share_an_ip() {
        for (int i = 0; i < 6; i++) {
            assertThat(post("auth:refresh", "192.0.2.60").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        }
    }

    private ResponseEntity<String> post(String action, String ip) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Forwarded-For", ip);
        return restTemplate.exchange(URI.create("http://localhost:" + port + "/api/v1/" + action), HttpMethod.POST,
                new HttpEntity<>("{\"email\":\"nobody@test.com\",\"password\":\"wrong-password\",\"refreshToken\":\"x\"}",
                        headers), String.class);
    }
}
