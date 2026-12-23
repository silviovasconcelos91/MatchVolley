package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** CA-4 (MV-006). The default limit itself (10) is covered by {@link RateLimitFilterTest}. */
@TestPropertySource(properties = "app.team.add-member-rate-limit-per-minute=10")
class AddMemberRateLimitIT extends TeamSharingITSupport {

    /** Frozen: the requests of one test cannot straddle two rate limit windows. */
    @TestBean
    private Clock clock;

    static Clock clock() {
        return Clock.fixed(Instant.parse("2026-11-05T19:00:15Z"), ZoneOffset.UTC);
    }

    @Test
    void should_return429_when_ip_exceeds_ten_additions_per_minute() {
        Long otherTeamId = createTeam("Other team", owner.token());
        for (int i = 0; i < 10; i++) {
            assertThat(addFrom("192.0.2.30", i % 2 == 0 ? teamId : otherTeamId).getStatusCode())
                    .isEqualTo(HttpStatus.NOT_FOUND);
        }

        ResponseEntity<String> blocked = addFrom("192.0.2.30", teamId);

        assertError(blocked, HttpStatus.TOO_MANY_REQUESTS);
        assertThat(blocked.getHeaders().getFirst("Retry-After")).isEqualTo("45");
        assertThat(addFrom("192.0.2.31", teamId).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        for (int i = 0; i < 12; i++) {
            assertOk(exchange(HttpMethod.GET, "/teams", null, "192.0.2.30"));
            assertOk(exchange(HttpMethod.GET, "/teams/" + teamId + "/members", null, "192.0.2.30"));
        }
    }

    private ResponseEntity<String> addFrom(String ip, Long team) {
        return exchange(HttpMethod.POST, "/teams/" + team + ":addMember", "{\"pseudo\":\"nobody-here\"}", ip);
    }

    private ResponseEntity<String> exchange(HttpMethod method, String path, String body, String ip) {
        HttpHeaders headers = bearer(owner.token());
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Forwarded-For", ip);
        return restTemplate.exchange("/api/v1" + path, method, new HttpEntity<>(body, headers), String.class);
    }
}
