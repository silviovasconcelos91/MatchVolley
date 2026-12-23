package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;
import vasconcelos.volleymatch.dto.live.SetsWonDto;
import vasconcelos.volleymatch.dto.livesession.CreateLiveSessionRequest;
import vasconcelos.volleymatch.dto.livesession.LiveSessionDto;
import vasconcelos.volleymatch.dto.livesession.LiveSnapshotRequest;
import vasconcelos.volleymatch.dto.livesession.LiveSnapshotResponse;
import vasconcelos.volleymatch.dto.livesession.UpdateLiveSessionRequest;
import vasconcelos.volleymatch.model.live.LiveSession;
import vasconcelos.volleymatch.model.live.LiveSessionStatus;
import vasconcelos.volleymatch.model.match.Side;
import vasconcelos.volleymatch.repository.LiveSessionRepository;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static vasconcelos.volleymatch.LiveSnapshotFixtures.malus;
import static vasconcelos.volleymatch.LiveSnapshotFixtures.opponentPoint;
import static vasconcelos.volleymatch.LiveSnapshotFixtures.set;
import static vasconcelos.volleymatch.LiveSnapshotFixtures.simpleSnapshot;
import static vasconcelos.volleymatch.LiveSnapshotFixtures.snapshot;

class LiveSessionControllerIT extends LiveSessionITSupport {

    @Autowired
    private LiveSessionRepository liveSessionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @LocalServerPort
    private int port;

    @Test
    void should_return201_with_code_and_public_url_when_team_is_owned() {
        Long teamId = createTeam("Les Lynx", authToken);

        ResponseEntity<ApiResponse<LiveSessionDto>> response = restTemplate.exchange(
                "/api/v1/live-sessions", HttpMethod.POST,
                authEntity(new CreateLiveSessionRequest(teamId, "Les Lynx vs Grenoble", "home", null)),
                new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        LiveSessionDto data = response.getBody().data();
        assertThat(data.sessionId()).isNotNull();
        assertThat(data.code()).matches("^[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{6}$");
        assertThat(data.publicUrl()).endsWith("/live/" + data.code());
        assertThat(data.status()).isEqualTo(LiveSessionStatus.LIVE);
        assertThat(data.showPlayerNames()).isFalse();
    }

    @Test
    void should_generate_unique_codes_when_creating_many_sessions() {
        Long teamId = createTeam("Unique codes", authToken);

        List<String> codes = IntStream.range(0, 20)
                .mapToObj(i -> createSession(teamId, false).code())
                .toList();

        assertThat(codes).doesNotHaveDuplicates();
    }

    @Test
    void should_return403_when_team_belongs_to_other_user() {
        String otherToken = registerAndLogin("live_team_owner@test.com", "liveteamowner");
        Long foreignTeam = createTeam("Foreign team", otherToken);

        ResponseEntity<ApiResponse> response = restTemplate.exchange(
                "/api/v1/live-sessions", HttpMethod.POST,
                authEntity(new CreateLiveSessionRequest(foreignTeam, "Match", "home", false)),
                ApiResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void should_return401_when_creating_without_token() {
        ResponseEntity<ApiResponse> response = restTemplate.exchange(
                "/api/v1/live-sessions", HttpMethod.POST,
                new HttpEntity<>(new CreateLiveSessionRequest(1L, "Match", "home", false)),
                ApiResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_apply_newer_and_ignore_older_revision() {
        LiveSessionDto session = createSession(createTeam("Revisions", authToken), false);

        ResponseEntity<ApiResponse<LiveSnapshotResponse>> applied = putSnapshot(session, 17, simpleSnapshot(), authToken);
        ResponseEntity<ApiResponse<LiveSnapshotResponse>> stale = putSnapshot(session, 16, simpleSnapshot(), authToken);

        assertThat(applied.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(applied.getBody().data()).isEqualTo(new LiveSnapshotResponse(17, true));
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(stale.getBody().data()).isEqualTo(new LiveSnapshotResponse(17, false));
        LiveSession stored = liveSessionRepository.findById(session.sessionId()).orElseThrow();
        assertThat(stored.getRevision()).isEqualTo(17);
        assertThat(stored.getSnapshot()).isEqualTo(simpleSnapshot());
    }

    @Test
    void should_store_snapshot_as_jsonb_object_when_applied() {
        LiveSessionDto session = createSession(createTeam("Jsonb", authToken), false);

        putSnapshot(session, 1, simpleSnapshot(), authToken);

        String jsonType = jdbcTemplate.queryForObject(
                "SELECT jsonb_typeof(snapshot) FROM live_sessions WHERE id = ?", String.class, session.sessionId());
        String teamName = jdbcTemplate.queryForObject(
                "SELECT snapshot ->> 'teamName' FROM live_sessions WHERE id = ?", String.class, session.sessionId());
        assertThat(jsonType).isEqualTo("object");
        assertThat(teamName).isEqualTo(simpleSnapshot().teamName());
    }

    @Test
    void should_return409_when_snapshot_sent_after_end() {
        LiveSessionDto session = createSession(createTeam("Ended", authToken), false);
        restTemplate.exchange("/api/v1/live-sessions/" + session.sessionId() + ":end",
                HttpMethod.POST, authEntity(), ApiResponse.class);

        ResponseEntity<ApiResponse<LiveSnapshotResponse>> response = putSnapshot(session, 1, simpleSnapshot(), authToken);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void should_return400_when_snapshot_payload_invalid() {
        LiveSessionDto session = createSession(createTeam("Invalid", authToken), false);

        ResponseEntity<ApiResponse<LiveSnapshotResponse>> response =
                putSnapshot(session, 1, snapshot(List.of(set(11, null, List.of()))), authToken);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void should_return200_when_snapshot_has_valid_malus() {
        LiveSessionDto session = createSession(createTeam("Malus ok", authToken), false);

        ResponseEntity<ApiResponse<LiveSnapshotResponse>> response = putSnapshot(session, 1, snapshot(List.of(
                set(1, null, List.of(malus(1, Side.mine, 2), opponentPoint(2, 12))))), authToken);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void should_return400_when_snapshot_malus_amount_is_invalid() {
        LiveSessionDto session = createSession(createTeam("Malus amount", authToken), false);

        ResponseEntity<ApiResponse<LiveSnapshotResponse>> response = putSnapshot(session, 1, snapshot(List.of(
                set(1, null, List.of(malus(1, Side.mine, 3))))), authToken);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).contains("malusAmount");
    }

    @Test
    void should_return400_when_snapshot_malus_comes_after_first_point() {
        LiveSessionDto session = createSession(createTeam("Late malus", authToken), false);

        ResponseEntity<ApiResponse<LiveSnapshotResponse>> response = putSnapshot(session, 1, snapshot(List.of(
                set(1, null, List.of(opponentPoint(1, 12), malus(2, Side.mine, 2))))), authToken);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void should_return400_when_snapshot_has_two_malus_for_same_team_in_a_set() {
        LiveSessionDto session = createSession(createTeam("Double malus", authToken), false);

        ResponseEntity<ApiResponse<LiveSnapshotResponse>> response = putSnapshot(session, 1, snapshot(List.of(
                set(1, null, List.of(malus(1, Side.opp, 1), malus(2, Side.opp, 1))))), authToken);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void should_return200_when_snapshot_events_have_no_malus_field() {
        LiveSessionDto session = createSession(createTeam("Legacy", authToken), false);
        String body = """
                {"revision":1,"payload":{"sets":[{"setNumber":1,"events":[{"sequence":1,"team":"mine",
                "player":{"jersey":7,"poste":"R4"},"action":{"key":"attack_pt","category":"point"},
                "scoredFor":"mine"}]}]}}""";
        HttpHeaders headers = authHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<String> response = restTemplate.exchange(
                "/api/v1/live-sessions/" + session.sessionId() + "/snapshot", HttpMethod.PUT,
                new HttpEntity<>(body, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    /** CA-5: a poste outside the list gets the same enveloped 400 as any other closed vocabulary (body checked). */
    @Test
    void should_return400_when_poste_is_unknown() {
        LiveSessionDto session = createSession(createTeam("Bad poste", authToken), false);
        String body = """
                {"revision":1,"payload":{"sets":[{"setNumber":1,"events":[{"sequence":1,"team":"mine",
                "player":{"jersey":7,"poste":"Goalkeeper"},"action":{"key":"attack_pt","category":"point"},
                "scoredFor":"mine"}]}]}}""";

        ResponseEntity<ApiResponse> response = putRawSnapshot(session, body);

        LiveStatsControllerIT.assertBadRequestEnvelope(response,
                "Invalid value 'Goalkeeper' at payload.sets[0].events[0].player.poste");
        assertNothingStored(session);
    }

    /** CA-4 on the snapshot path: same message, the path starts at the request body root ({@code payload}). */
    @ParameterizedTest
    @CsvSource({
            "team, MINE, payload.sets[0].events[0].team",
            "scoredFor, Mine, payload.sets[0].events[0].scoredFor"})
    void should_return400_with_path_and_keep_nothing_when_snapshot_value_is_out_of_vocabulary(
            String field, String value, String path) {
        LiveSessionDto session = createSession(createTeam("Bad " + field, authToken), false);
        String event = "{\"sequence\":1,\"team\":\"mine\",\"player\":{\"jersey\":7},"
                + "\"action\":{\"key\":\"attack_pt\",\"category\":\"point\"},\"scoredFor\":\"mine\"}";
        String body = "{\"revision\":1,\"payload\":{\"sets\":[{\"setNumber\":1,\"events\":["
                + event.replace("\"" + field + "\":\"mine\"", "\"" + field + "\":\"" + value + "\"") + "]}]}}";

        ResponseEntity<ApiResponse> response = putRawSnapshot(session, body);

        LiveStatsControllerIT.assertBadRequestEnvelope(response, "Invalid value '" + value + "' at " + path);
        assertNothingStored(session);
    }

    @Test
    void should_return400_with_path_when_snapshot_category_or_wonBy_is_out_of_vocabulary() {
        LiveSessionDto session = createSession(createTeam("Bad category", authToken), false);

        ResponseEntity<ApiResponse> category = putRawSnapshot(session, """
                {"revision":1,"payload":{"sets":[{"setNumber":1,"events":[{"sequence":1,"team":"mine",
                "player":{"jersey":7},"action":{"key":"attack_pt","category":"POINT"},"scoredFor":"mine"}]}]}}""");
        ResponseEntity<ApiResponse> wonBy = putRawSnapshot(session, """
                {"revision":1,"payload":{"sets":[{"setNumber":1,"wonBy":"nobody","events":[]}]}}""");

        LiveStatsControllerIT.assertBadRequestEnvelope(category,
                "Invalid value 'POINT' at payload.sets[0].events[0].action.category");
        LiveStatsControllerIT.assertBadRequestEnvelope(wonBy, "Invalid value 'nobody' at payload.sets[0].wonBy");
        assertNothingStored(session);
    }

    /** CA-6: wrong scalar type on the snapshot endpoint. */
    @Test
    void should_return400_envelope_when_snapshot_revision_has_wrong_type() {
        LiveSessionDto session = createSession(createTeam("Bad revision", authToken), false);

        ResponseEntity<ApiResponse> response = putRawSnapshot(session, "{\"revision\":\"abc\",\"payload\":{\"sets\":[]}}");

        LiveStatsControllerIT.assertBadRequestEnvelope(response, "Invalid value 'abc' at revision");
        assertNothingStored(session);
    }

    /** CA-7: a timeout is a team event; rejected on every snapshot, the stored one is kept. */
    @Test
    void should_return400_when_snapshot_timeout_has_player() {
        LiveSessionDto session = createSession(createTeam("Timeout player", authToken), false);
        String body = """
                {"revision":1,"payload":{"sets":[{"setNumber":2,"events":[{"sequence":5,"team":"opp",
                "player":{"jersey":7},"action":{"key":"timeout","label":"Temps mort","category":"neutral"},
                "trajectory":null,"scoredFor":null}]}]}}""";

        ResponseEntity<ApiResponse> response = putRawSnapshot(session, body);

        LiveStatsControllerIT.assertBadRequestEnvelope(response, "set 2: event 5: timeout must have player null");
        assertNothingStored(session);
    }

    private ResponseEntity<ApiResponse> putRawSnapshot(LiveSessionDto session, String body) {
        HttpHeaders headers = authHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange("/api/v1/live-sessions/" + session.sessionId() + "/snapshot", HttpMethod.PUT,
                new HttpEntity<>(body, headers), ApiResponse.class);
    }

    private void assertNothingStored(LiveSessionDto session) {
        LiveSession stored = liveSessionRepository.findById(session.sessionId()).orElseThrow();
        assertThat(stored.getRevision()).isZero();
        assertThat(stored.getSnapshot()).isNull();
    }

    @Test
    void should_return403_when_snapshot_sent_by_other_user() {
        LiveSessionDto session = createSession(createTeam("Mine only", authToken), false);
        String otherToken = registerAndLogin("live_intruder@test.com", "liveintruder");

        ResponseEntity<ApiResponse<LiveSnapshotResponse>> response = putSnapshot(session, 1, simpleSnapshot(), otherToken);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void should_return413_when_snapshot_body_exceeds_one_megabyte() {
        LiveSessionDto session = createSession(createTeam("Too large", authToken), false);
        String body = "{\"revision\":1,\"payload\":{\"title\":\"" + "x".repeat(1_100_000) + "\"}}";
        HttpHeaders headers = authHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<ApiResponse> response = restTemplate.exchange(
                "/api/v1/live-sessions/" + session.sessionId() + "/snapshot", HttpMethod.PUT,
                new HttpEntity<>(body, headers), ApiResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertTooLargeEnvelope(response.getBody());
    }

    /** CRIT-001: Spring MVC decodes {@code %61} → {@code a} and routes to the snapshot handler; the limit must follow. */
    @Test
    void should_return413_and_keep_snapshot_when_snapshot_path_is_percent_encoded_and_body_exceeds_one_megabyte()
            throws Exception {
        LiveSessionDto session = createSession(createTeam("Encoded too large", authToken), false);
        String body = JsonMapper.builder().build().writeValueAsString(
                new LiveSnapshotRequest(1L, LiveSnapshotFixtures.oversizedMatch("live-snap", 42L)));
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/api/v1/live-sessions/" + session.sessionId() + "/sn%61pshot"))
                .header("Authorization", "Bearer " + authToken)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        }

        assertThat(body.getBytes(StandardCharsets.UTF_8).length).isGreaterThan(1024 * 1024);
        assertThat(response.statusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE.value());
        assertTooLargeEnvelope(JsonMapper.builder().build().readValue(response.body(), ApiResponse.class));
        LiveSession stored = liveSessionRepository.findById(session.sessionId()).orElseThrow();
        assertThat(stored.getRevision()).isZero();
        assertThat(stored.getSnapshot()).isNull();
    }

    private static void assertTooLargeEnvelope(ApiResponse<?> envelope) {
        assertThat(envelope.data()).isNull();
        assertThat(envelope.status()).isEqualTo(413);
        assertThat(envelope.message()).isEqualTo("Request body exceeds 1 MB");
    }

    @Test
    void should_end_session_idempotently() {
        LiveSessionDto session = createSession(createTeam("End twice", authToken), false);
        String url = "/api/v1/live-sessions/" + session.sessionId() + ":end";

        ResponseEntity<ApiResponse<LiveSessionDto>> first = restTemplate.exchange(url, HttpMethod.POST, authEntity(),
                new ParameterizedTypeReference<>() {});
        ResponseEntity<ApiResponse<LiveSessionDto>> second = restTemplate.exchange(url, HttpMethod.POST, authEntity(),
                new ParameterizedTypeReference<>() {});

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody().data().status()).isEqualTo(LiveSessionStatus.ENDED);
        assertThat(second.getBody().data().endedAt()).isEqualTo(first.getBody().data().endedAt());
        assertThat(second.getBody().data().expiresAt()).isEqualTo(first.getBody().data().endedAt().plusSeconds(24 * 3600));
    }

    @Test
    void should_update_showPlayerNames_when_patched() {
        LiveSessionDto session = createSession(createTeam("Patch", authToken), false);

        ResponseEntity<ApiResponse<LiveSessionDto>> response = restTemplate.exchange(
                "/api/v1/live-sessions/" + session.sessionId(), HttpMethod.PATCH,
                authEntity(new UpdateLiveSessionRequest(true)),
                new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().data().showPlayerNames()).isTrue();
    }

    @Test
    void should_ignore_other_fields_when_patched() {
        LiveSessionDto session = createSession(createTeam("Patch others", authToken), false);

        ResponseEntity<ApiResponse<LiveSessionDto>> response = restTemplate.exchange(
                "/api/v1/live-sessions/" + session.sessionId(), HttpMethod.PATCH,
                authEntity(Map.of("showPlayerNames", true, "title", "Hacked", "status", "ENDED")),
                new ParameterizedTypeReference<>() {});

        assertThat(response.getBody().data().title()).isEqualTo("Les Lynx vs Grenoble");
        assertThat(response.getBody().data().status()).isEqualTo(LiveSessionStatus.LIVE);
    }

    @Test
    void should_return404_when_session_unknown() {
        ResponseEntity<ApiResponse> response = restTemplate.exchange(
                "/api/v1/live-sessions/" + UUID.randomUUID() + ":end",
                HttpMethod.POST, authEntity(), ApiResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void should_end_session_with_matchId_when_live_stats_posted_with_liveSessionId() {
        Long teamId = createTeam("Final submit", authToken);
        LiveSessionDto session = createSession(teamId, false);
        putSnapshot(session, 1, simpleSnapshot(), authToken);
        LiveStatsRequest finalStats = withLiveSession(simpleSnapshot(), "live-final-001", teamId, session.sessionId());

        ResponseEntity<ApiResponse> response = restTemplate.exchange(
                "/api/v1/matches/live-final-001/live-stats", HttpMethod.POST,
                authEntity(finalStats), ApiResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        LiveSession stored = liveSessionRepository.findById(session.sessionId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(LiveSessionStatus.ENDED);
        assertThat(stored.getMatchId()).isEqualTo("live-final-001");
        assertThat(stored.getEndedAt()).isNotNull();
    }

    @Test
    void should_save_match_and_ignore_liveSessionId_when_session_belongs_to_other_user() {
        String otherToken = registerAndLogin("live_foreign_session@test.com", "liveforeign");
        Long otherTeam = createTeam("Other team", otherToken);
        ResponseEntity<ApiResponse<LiveSessionDto>> foreign = restTemplate.exchange(
                "/api/v1/live-sessions", HttpMethod.POST,
                new HttpEntity<>(new CreateLiveSessionRequest(otherTeam, "Other", "away", false), bearer(otherToken)),
                new ParameterizedTypeReference<>() {});
        UUID foreignId = foreign.getBody().data().sessionId();
        Long myTeam = createTeam("My team", authToken);

        ResponseEntity<ApiResponse> response = restTemplate.exchange(
                "/api/v1/matches/live-final-002/live-stats", HttpMethod.POST,
                authEntity(withLiveSession(simpleSnapshot(), "live-final-002", myTeam, foreignId)), ApiResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        LiveSession stored = liveSessionRepository.findById(foreignId).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(LiveSessionStatus.LIVE);
        assertThat(stored.getMatchId()).isNull();
    }

    private static LiveStatsRequest withLiveSession(LiveStatsRequest base, String matchId, Long teamId, UUID sessionId) {
        return new LiveStatsRequest(matchId, teamId, base.teamName(), base.title(), base.venue(),
                base.recordedAt(), new SetsWonDto(0, 0), base.sets(), sessionId);
    }
}
