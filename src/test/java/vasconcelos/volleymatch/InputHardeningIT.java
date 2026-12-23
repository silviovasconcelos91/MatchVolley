package vasconcelos.volleymatch;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vasconcelos.volleymatch.dto.auth.LoginRequest;
import vasconcelos.volleymatch.dto.auth.RefreshRequest;
import vasconcelos.volleymatch.repository.MatchRepository;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Invalid or hostile inputs get an enveloped 4xx: never a 500, a Java message or a foreign resource. */
class InputHardeningIT extends LiveSessionITSupport {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MatchRepository matchRepository;

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"pseudo\":\"p1\",\"password\":\"password123\"} | email must be a valid address",
            "{\"email\":\"zz\",\"pseudo\":\"p2\",\"password\":\"password123\"} | email must be a valid address",
            "{\"email\":\"p3@test.com\",\"password\":\"password123\"} | pseudo is required (max 100 chars)",
            "{\"email\":\"p4@test.com\",\"pseudo\":\"p4\"} | password must be between 8 characters and 72 bytes",
            "{\"email\":\"p5@test.com\",\"pseudo\":\"p5\",\"password\":\"short12\"} | password must be between 8 characters and 72 bytes"})
    void should_return400_when_registering_with_invalid_field(String body, String message) {
        assertError(json(HttpMethod.POST, "/api/v1/auth:register", body, null), HttpStatus.BAD_REQUEST, message);
    }

    @Test
    void should_return400_when_registering_with_password_over_72_bytes() {
        String body = "{\"email\":\"p6@test.com\",\"pseudo\":\"p6\",\"password\":\"" + "é".repeat(37) + "\"}";

        assertError(json(HttpMethod.POST, "/api/v1/auth:register", body, null), HttpStatus.BAD_REQUEST,
                "password must be between 8 characters and 72 bytes");
    }

    @Test
    void should_return400_when_login_password_exceeds_bcrypt_limit() {
        String body = "{\"email\":\"it_user@test.com\",\"password\":\"" + "a".repeat(100) + "\"}";

        assertError(json(HttpMethod.POST, "/api/v1/auth:login", body, null), HttpStatus.BAD_REQUEST,
                "Mauvais email ou mot de passe");
    }

    @Test
    void should_return401_when_jwt_subject_no_longer_exists() {
        String token = Jwts.builder().subject("deleted@test.com")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(Base64.getDecoder().decode(jwtSecret))).compact();

        assertThat(json(HttpMethod.GET, "/api/v1/teams", null, token).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_return413_when_unauthenticated_body_exceeds_one_megabyte() {
        String body = "{\"email\":\"" + "a".repeat(1024 * 1024) + "\",\"password\":\"x\"}";

        assertError(json(HttpMethod.POST, "/api/v1/auth:login", body, null), HttpStatus.CONTENT_TOO_LARGE,
                "Request body exceeds 1 MB");
    }

    @Test
    void should_return400_without_java_message_when_path_id_is_not_a_number() {
        assertError(json(HttpMethod.GET, "/api/v1/teams/abc", null, authToken), HttpStatus.BAD_REQUEST,
                "Invalid value for parameter 'id'");
    }

    @Test
    void should_return400_when_required_team_or_player_field_is_missing() {
        Long teamId = createTeam("Required fields", authToken);

        assertError(json(HttpMethod.POST, "/api/v1/teams", "{}", authToken), HttpStatus.BAD_REQUEST,
                "name is required (max 255 chars)");
        assertError(json(HttpMethod.POST, "/api/v1/teams", "{\"name\":\"A\",\"logoColor\":\"" + "x".repeat(21) + "\"}",
                authToken), HttpStatus.BAD_REQUEST, "logoColor is too long (max 20 chars)");
        assertError(json(HttpMethod.GET, "/api/v1/auth:verify", null, null), HttpStatus.BAD_REQUEST,
                "Missing parameter 'token'");
        assertError(json(HttpMethod.POST, "/api/v1/players", "{\"numero\":1}", authToken), HttpStatus.BAD_REQUEST,
                "name is required (max 255 chars)");
        assertError(json(HttpMethod.POST, "/api/v1/players", "{\"name\":\"A\"}", authToken), HttpStatus.BAD_REQUEST,
                "numero is required");
        assertError(json(HttpMethod.POST, "/api/v1/teams/" + teamId + ":assignPlayers", "{}", authToken),
                HttpStatus.BAD_REQUEST, "playerIds is required");
    }

    @Test
    void should_list_player_once_when_assigned_twice_to_the_same_team() {
        Long teamId = createTeam("Idempotent", authToken);
        long playerId = data(json(HttpMethod.POST, "/api/v1/players", "{\"name\":\"A\",\"numero\":1}", authToken))
                .get("id").asLong();
        String body = "{\"playerIds\":[" + playerId + "," + playerId + "]}";

        json(HttpMethod.POST, "/api/v1/teams/" + teamId + ":assignPlayers", body, authToken);
        ResponseEntity<String> second =
                json(HttpMethod.POST, "/api/v1/teams/" + teamId + ":assignPlayers", body, authToken);

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(data(second).get("players")).hasSize(1);
    }

    @Test
    void should_return404_and_persist_nothing_when_live_stats_team_belongs_to_another_user() {
        Long foreignTeamId = createTeam("Foreign", registerAndLogin("foreign_owner@test.com", "foreignowner"));

        ResponseEntity<String> response = postLiveStats("foreign-team", foreignTeamId, "\"2026-01-01T00:00:00Z\"",
                "{\"mine\":3,\"opp\":0}");

        assertError(response, HttpStatus.NOT_FOUND, "Team not found: " + foreignTeamId);
        assertThat(matchRepository.findById("foreign-team")).isEmpty();
    }

    @Test
    void should_return400_when_live_stats_required_field_is_missing() {
        Long teamId = createTeam("Missing fields", authToken);

        assertError(postLiveStats("no-date", teamId, "null", "{\"mine\":3,\"opp\":0}"), HttpStatus.BAD_REQUEST,
                "recordedAt is required");
        assertError(postLiveStats("no-sets-won", teamId, "\"2026-01-01T00:00:00Z\"", "null"), HttpStatus.BAD_REQUEST,
                "setsWon.mine and setsWon.opp are required");
    }

    @Test
    void should_rotate_only_once_when_same_refresh_token_is_used_concurrently() throws Exception {
        for (int round = 0; round < 5; round++) {
            String refreshToken = data(restTemplate.postForEntity("/api/v1/auth:login",
                    new LoginRequest("it_user@test.com", PASSWORD), String.class)).get("refreshToken").asString();
            List<Future<HttpStatus>> results = new ArrayList<>();
            try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
                for (int i = 0; i < 8; i++) {
                    results.add(pool.submit(() -> HttpStatus.valueOf(restTemplate.postForEntity("/api/v1/auth:refresh",
                            new RefreshRequest(refreshToken), String.class).getStatusCode().value())));
                }
            }
            List<HttpStatus> statuses = new ArrayList<>();
            for (Future<HttpStatus> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsOnlyOnce(HttpStatus.OK).containsOnly(HttpStatus.OK, HttpStatus.CONFLICT);
        }
    }

    private ResponseEntity<String> postLiveStats(String matchId, Long teamId, String recordedAt, String setsWon) {
        String body = """
                {"matchId":"%s","teamId":%d,"teamName":"T","title":"t","venue":"home","recordedAt":%s,"setsWon":%s,
                "sets":[]}""".formatted(matchId, teamId, recordedAt, setsWon);
        return json(HttpMethod.POST, "/api/v1/matches/" + matchId + "/live-stats", body, authToken);
    }

    private ResponseEntity<String> json(HttpMethod method, String url, String body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return restTemplate.exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }

    private static JsonNode data(ResponseEntity<String> response) {
        return JSON.readTree(response.getBody()).get("data");
    }

    private static void assertError(ResponseEntity<String> response, HttpStatus status, String message) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        JsonNode body = JSON.readTree(response.getBody());
        assertThat(body.get("data").isNull()).isTrue();
        assertThat(body.get("status").asInt()).isEqualTo(status.value());
        assertThat(body.get("message").asString()).isEqualTo(message);
    }
}
