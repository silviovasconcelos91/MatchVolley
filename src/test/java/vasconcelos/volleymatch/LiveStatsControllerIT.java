package vasconcelos.volleymatch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.live.LiveActionDto;
import vasconcelos.volleymatch.dto.live.LiveEventDto;
import vasconcelos.volleymatch.dto.live.LiveMatchAnalysisResponse;
import vasconcelos.volleymatch.dto.live.LivePlayerAnalysisDto;
import vasconcelos.volleymatch.dto.live.LivePlayerDto;
import vasconcelos.volleymatch.dto.live.LivePlayerSetAnalysisDto;
import vasconcelos.volleymatch.dto.live.LiveScoreDto;
import vasconcelos.volleymatch.dto.live.LiveSetAnalysisDto;
import vasconcelos.volleymatch.dto.live.LiveSetDto;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;
import vasconcelos.volleymatch.dto.live.LiveStatsResponse;
import vasconcelos.volleymatch.dto.live.LiveStatsSavedResponse;
import vasconcelos.volleymatch.dto.live.LiveTimeoutDto;
import vasconcelos.volleymatch.dto.live.LiveTrajectoryDto;
import vasconcelos.volleymatch.dto.live.SetsWonDto;
import vasconcelos.volleymatch.dto.match.MatchDto;
import vasconcelos.volleymatch.dto.player.CreatePlayerRequest;
import vasconcelos.volleymatch.dto.player.PlayerDto;
import vasconcelos.volleymatch.dto.player.PlayerSeasonStatsResponse;
import vasconcelos.volleymatch.dto.team.CreateTeamRequest;
import vasconcelos.volleymatch.dto.team.TeamDto;
import vasconcelos.volleymatch.model.match.ActionCategory;
import vasconcelos.volleymatch.model.match.Side;
import vasconcelos.volleymatch.model.match.VolleyPosition;
import vasconcelos.volleymatch.repository.MatchRepository;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LiveStatsControllerIT extends BaseIT {

    @Autowired
    private MatchRepository matchRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @LocalServerPort
    private int port;

    /** Team of the current user: a match can only be saved for an owned team. */
    private Long ownTeamId;

    @BeforeEach
    void createOwnTeam() {
        ownTeamId = createTeam("Les Lynx");
    }

    @Test
    void should_return201_and_persist_match_when_valid_payload_is_posted() {
        LiveStatsRequest request = buildValidRequest("live-match-001");

        ResponseEntity<ApiResponse<LiveStatsSavedResponse>> response = restTemplate.exchange(
                "/api/v1/matches/live-match-001/live-stats",
                HttpMethod.POST,
                authEntity(request),
                new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().data().matchId()).isEqualTo("live-match-001");
        assertThat(matchRepository.findById("live-match-001")).isPresent();
    }

    @Test
    void should_return409_when_match_id_already_exists() {
        LiveStatsRequest request = buildValidRequest("live-match-dup");
        restTemplate.exchange("/api/v1/matches/live-match-dup/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);

        ResponseEntity<ApiResponse> response = restTemplate.exchange(
                "/api/v1/matches/live-match-dup/live-stats",
                HttpMethod.POST,
                authEntity(buildValidRequest("live-match-dup")),
                ApiResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void should_return200_and_full_payload_when_match_exists() {
        LiveStatsRequest request = buildValidRequest("live-match-get-001");
        restTemplate.exchange("/api/v1/matches/live-match-get-001/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);

        ResponseEntity<ApiResponse<LiveStatsResponse>> response = restTemplate.exchange(
                "/api/v1/matches/live-match-get-001/live-stats",
                HttpMethod.GET,
                authEntity(),
                new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        LiveStatsResponse data = response.getBody().data();
        assertThat(data.matchId()).isEqualTo("live-match-get-001");
        assertThat(data.teamName()).isEqualTo("Les Lynx");
        assertThat(data.venue()).isEqualTo("home");
        assertThat(data.setsWon().mine()).isEqualTo(2);
        assertThat(data.setsWon().opp()).isEqualTo(1);
        assertThat(data.sets()).hasSize(1);
        assertThat(data.sets().getFirst().events()).hasSize(1);
        assertThat(data.title()).isEqualTo("VSL vs Grenoble");
        assertThat(data.sets().getFirst().events().getFirst().player().poste()).isEqualTo(VolleyPosition.R4);
    }

    @Test
    void should_listLiveMatchWithTitle_when_getTeamMatches() {
        ResponseEntity<ApiResponse<TeamDto>> team = restTemplate.exchange(
                "/api/v1/teams", HttpMethod.POST,
                authEntity(new CreateTeamRequest("Team live", "Lyon", "#000000")),
                new ParameterizedTypeReference<>() {});
        Long teamId = team.getBody().data().id();
        restTemplate.exchange("/api/v1/matches/live-match-team-01/live-stats",
                HttpMethod.POST, authEntity(buildValidRequest("live-match-team-01", teamId)), ApiResponse.class);

        ResponseEntity<ApiResponse<List<MatchDto>>> response = restTemplate.exchange(
                "/api/v1/teams/" + teamId + "/matches", HttpMethod.GET, authEntity(),
                new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().data()).singleElement().satisfies(m -> {
            assertThat(m.id()).isEqualTo("live-match-team-01");
            assertThat(m.title()).isEqualTo("VSL vs Grenoble");
            assertThat(m.home()).isTrue();
            assertThat(m.date()).isEqualTo(LocalDate.of(2026, 6, 5));
            assertThat(m.result()).isEqualTo("won");
            assertThat(m.mySets()).isEqualTo(2);
            assertThat(m.oppSets()).isEqualTo(1);
        });
    }

    @Test
    void should_return404_when_analysisRequestedForMatchWithoutLiveStats() {
        ResponseEntity<ApiResponse> response = restTemplate.exchange(
                "/api/v1/matches/no-live-stats/live-stats/analysis",
                HttpMethod.GET, authEntity(), ApiResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void should_derive_result_WIN_when_sets_won_mine_greater() {
        LiveStatsRequest request = buildValidRequest("live-match-win");
        restTemplate.exchange("/api/v1/matches/live-match-win/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);

        assertThat(matchRepository.findById("live-match-win"))
                .isPresent()
                .get()
                .extracting(m -> m.getResult().name())
                .isEqualTo("WON");
    }

    @Test
    void should_return404_when_match_does_not_exist() {
        ResponseEntity<ApiResponse> response = restTemplate.exchange(
                "/api/v1/matches/nonexistent-live/live-stats",
                HttpMethod.GET,
                authEntity(),
                ApiResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void should_return401_when_not_authenticated() {
        ResponseEntity<ApiResponse> postResponse = restTemplate.exchange(
                "/api/v1/matches/live-unauth/live-stats",
                HttpMethod.POST,
                new HttpEntity<>(buildValidRequest("live-unauth")),
                ApiResponse.class);

        ResponseEntity<ApiResponse> getResponse = restTemplate.exchange(
                "/api/v1/matches/live-unauth/live-stats",
                HttpMethod.GET,
                new HttpEntity<>((Void) null),
                ApiResponse.class);

        assertThat(postResponse.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void should_return_timeout_markers_in_analysis_when_match_has_timeouts() {
        LiveSetDto set = LiveSnapshotFixtures.set(1, null, List.of(
                LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont"),
                LiveSnapshotFixtures.opponentPoint(2, 12),
                LiveSnapshotFixtures.timeout(3, Side.opp),
                LiveSnapshotFixtures.attackPoint(4, 3L, 7, "Dupont")));
        LiveStatsRequest request = new LiveStatsRequest("live-match-timeout", ownTeamId, "Les Lynx", "VSL vs Grenoble",
                "home", Instant.parse("2026-06-05T14:45:00.000Z"), new SetsWonDto(0, 0), List.of(set));
        restTemplate.exchange("/api/v1/matches/live-match-timeout/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);

        ResponseEntity<ApiResponse<LiveMatchAnalysisResponse>> response = restTemplate.exchange(
                "/api/v1/matches/live-match-timeout/live-stats/analysis",
                HttpMethod.GET, authEntity(), new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        LiveSetAnalysisDto analysedSet = response.getBody().data().sets().get(0);
        assertThat(analysedSet.timeline()).hasSize(3);
        assertThat(analysedSet.timeouts()).containsExactly(
                new LiveTimeoutDto("opp", 2, 1, 1, Instant.ofEpochMilli(1_003L)));
        assertThat(response.getBody().data().globalStats().actions().neutral()).isEmpty();
    }

    // ── malus ─────────────────────────────────────────────────────────────────

    /** Set 1: malus -2 mine, then 27 points mine and 15 points opp; payload score 25-15 (malus already deducted). */
    private LiveStatsRequest malusRequest(String matchId) {
        List<LiveEventDto> events = new ArrayList<>();
        events.add(LiveSnapshotFixtures.malus(1, Side.mine, 2));
        int seq = 2;
        for (int i = 0; i < 27; i++) {
            events.add(LiveSnapshotFixtures.attackPoint(seq++, 3L, 7, "Dupont"));
        }
        for (int i = 0; i < 15; i++) {
            events.add(LiveSnapshotFixtures.opponentPoint(seq++, 12));
        }
        LiveSetDto set = new LiveSetDto(1, 25, 15, Side.mine, events);
        return new LiveStatsRequest(matchId, ownTeamId, "Les Lynx", "VSL vs Grenoble", "home",
                Instant.parse("2026-06-05T14:45:00.000Z"), new SetsWonDto(1, 0), List.of(set));
    }

    @Test
    void should_return201_and_keep_payload_set_score_when_set_has_malus() {
        ResponseEntity<ApiResponse<LiveStatsSavedResponse>> post = restTemplate.exchange(
                "/api/v1/matches/live-match-malus/live-stats",
                HttpMethod.POST, authEntity(malusRequest("live-match-malus")), new ParameterizedTypeReference<>() {});

        ResponseEntity<ApiResponse<LiveStatsResponse>> get = restTemplate.exchange(
                "/api/v1/matches/live-match-malus/live-stats",
                HttpMethod.GET, authEntity(), new ParameterizedTypeReference<>() {});
        ResponseEntity<ApiResponse<LiveMatchAnalysisResponse>> analysis = restTemplate.exchange(
                "/api/v1/matches/live-match-malus/live-stats/analysis",
                HttpMethod.GET, authEntity(), new ParameterizedTypeReference<>() {});

        assertThat(post.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        LiveSetDto storedSet = get.getBody().data().sets().getFirst();
        assertThat(storedSet.scoreTeam()).isEqualTo(25);
        assertThat(storedSet.scoreOpp()).isEqualTo(15);
        assertThat(storedSet.events().getFirst().malusAmount()).isEqualTo(2);
        LiveSetAnalysisDto analysedSet = analysis.getBody().data().sets().getFirst();
        assertThat(analysedSet.myScore()).isEqualTo(25);
        assertThat(analysedSet.oppScore()).isEqualTo(15);
        assertThat(analysedSet.startScore()).isEqualTo(new LiveScoreDto(-2, 0));
        assertThat(analysedSet.timeline()).hasSize(42);
        assertThat(analysedSet.timeline().getFirst().myScore()).isEqualTo(-1);
        assertThat(analysedSet.timeline().getLast().myScore()).isEqualTo(25);
        assertThat(analysedSet.timeline().getLast().oppScore()).isEqualTo(15);
    }

    /** POSTs a one-set payload and checks the match was not created when rejected. */
    private ResponseEntity<ApiResponse> postOneSet(String matchId, List<LiveEventDto> events) {
        LiveStatsRequest request = new LiveStatsRequest(matchId, ownTeamId, "Les Lynx", "VSL vs Grenoble", "home",
                Instant.parse("2026-06-05T14:45:00.000Z"), new SetsWonDto(0, 0),
                List.of(LiveSnapshotFixtures.set(1, null, events)));
        return restTemplate.exchange("/api/v1/matches/" + matchId + "/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);
    }

    private void assertRejected(ResponseEntity<ApiResponse> response, String matchId, String messagePart) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().status()).isEqualTo(400);
        assertThat(response.getBody().message()).contains(messagePart);
        assertThat(matchRepository.findById(matchId)).isEmpty();
    }

    @Test
    void should_return400_when_posted_malus_amount_is_invalid() {
        assertRejected(postOneSet("post-malus-3", List.of(LiveSnapshotFixtures.malus(1, Side.mine, 3))),
                "post-malus-3", "malusAmount");
        assertRejected(postOneSet("post-malus-0", List.of(LiveSnapshotFixtures.malus(1, Side.mine, 0))),
                "post-malus-0", "malusAmount");
        assertRejected(postOneSet("post-malus-null", List.of(LiveSnapshotFixtures.malus(1, Side.mine, null))),
                "post-malus-null", "malusAmount");
    }

    @Test
    void should_return400_when_posted_non_malus_event_has_malus_amount() {
        LiveEventDto point = LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont");
        LiveEventDto pointWithAmount = new LiveEventDto(point.id(), point.sequence(), point.ts(), point.team(),
                point.player(), point.action(), point.trajectory(), point.scoredFor(), 1);

        assertRejected(postOneSet("post-amount-on-point", List.of(pointWithAmount)),
                "post-amount-on-point", "malusAmount");
    }

    @Test
    void should_return400_when_posted_malus_key_and_category_mismatch() {
        LiveEventDto keyOnly = new LiveEventDto("e1", 1, 1L, Side.mine, null,
                new LiveActionDto("malus", "Malus", ActionCategory.neutral), null, null, 2);
        LiveEventDto categoryOnly = new LiveEventDto("e1", 1, 1L, Side.mine,
                new LivePlayerDto(3L, 7, "Dupont", 4, null),
                new LiveActionDto("attack_pt", "Attaque", ActionCategory.malus), null, null, null);

        assertRejected(postOneSet("post-key-only", List.of(keyOnly)), "post-key-only", "requires action.category 'malus'");
        assertRejected(postOneSet("post-cat-only", List.of(categoryOnly)), "post-cat-only", "requires action.key 'malus'");
    }

    @Test
    void should_return400_when_posted_malus_has_player() {
        LiveEventDto withPlayer = new LiveEventDto("e1", 1, 1L, Side.mine,
                new LivePlayerDto(3L, 7, "Dupont", 4, null),
                new LiveActionDto("malus", "Malus", ActionCategory.malus), null, null, 2);

        assertRejected(postOneSet("post-malus-player", List.of(withPlayer)), "post-malus-player", "player null");
    }

    @Test
    void should_return400_when_posted_malus_comes_after_first_point() {
        assertRejected(postOneSet("post-late-malus", List.of(
                        LiveSnapshotFixtures.opponentPoint(1, 12),
                        LiveSnapshotFixtures.malus(2, Side.mine, 2))),
                "post-late-malus", "before the first point");
    }

    @Test
    void should_return400_when_posted_set_has_two_malus_for_same_team() {
        assertRejected(postOneSet("post-double-malus", List.of(
                        LiveSnapshotFixtures.malus(1, Side.mine, 1),
                        LiveSnapshotFixtures.malus(2, Side.mine, 1))),
                "post-double-malus", "at most one malus");
    }

    @Test
    void should_return201_when_posted_match_has_six_sets_after_a_tied_set() {
        LiveStatsRequest request = new LiveStatsRequest("post-six-sets", ownTeamId, "Les Lynx", "Tournoi au temps", "home",
                Instant.parse("2026-06-05T14:45:00.000Z"), new SetsWonDto(2, 2), LiveSnapshotFixtures.sixSetsAfterTiedSet());

        ResponseEntity<ApiResponse> post = restTemplate.exchange("/api/v1/matches/post-six-sets/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);
        ResponseEntity<ApiResponse<LiveMatchAnalysisResponse>> analysis = restTemplate.exchange(
                "/api/v1/matches/post-six-sets/live-stats/analysis",
                HttpMethod.GET, authEntity(), new ParameterizedTypeReference<>() {});

        assertThat(post.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        List<LiveSetAnalysisDto> sets = analysis.getBody().data().sets();
        assertThat(sets).extracting(LiveSetAnalysisDto::setNumber).containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6);
        LiveSetAnalysisDto sixth = sets.stream().filter(s -> s.setNumber() == 6).findFirst().orElseThrow();
        assertThat(sixth.startScore()).isEqualTo(new LiveScoreDto(0, -1));
        assertThat(sixth.timeline()).hasSize(1);
    }

    @Test
    void should_return400_when_posted_match_has_more_than_ten_sets() {
        LiveStatsRequest request = new LiveStatsRequest("post-eleven-sets", ownTeamId, "Les Lynx", "Trop de sets", "home",
                Instant.parse("2026-06-05T14:45:00.000Z"), new SetsWonDto(0, 0), LiveSnapshotFixtures.numberedSets(11));

        assertRejected(restTemplate.exchange("/api/v1/matches/post-eleven-sets/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class), "post-eleven-sets", "at most 10 sets");
    }

    @Test
    void should_return201_when_posted_set_has_one_malus_per_team() {
        ResponseEntity<ApiResponse> response = postOneSet("post-two-teams-malus", List.of(
                LiveSnapshotFixtures.malus(1, Side.mine, 2),
                LiveSnapshotFixtures.malus(2, Side.opp, 1),
                LiveSnapshotFixtures.opponentPoint(3, 12)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void should_return201_and_null_malus_amount_when_payload_has_no_malus_field() {
        String body = """
                {"matchId":"live-match-legacy","teamId":%d,"teamName":"Les Lynx","title":"Legacy","venue":"home",
                "recordedAt":"2026-06-05T14:45:00.000Z","setsWon":{"mine":1,"opp":0},
                "sets":[{"setNumber":1,"scoreTeam":1,"scoreOpp":0,"wonBy":"mine","events":[
                {"id":"e1","sequence":1,"ts":1,"team":"mine","player":{"id":3,"jersey":7,"name":"Dupont"},
                "action":{"key":"attack_pt","label":"Attaque","category":"point"},"trajectory":null,"scoredFor":"mine"}]}]}""".formatted(ownTeamId);
        HttpHeaders headers = authHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<String> post = restTemplate.exchange("/api/v1/matches/live-match-legacy/live-stats",
                HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
        ResponseEntity<ApiResponse<LiveStatsResponse>> get = restTemplate.exchange(
                "/api/v1/matches/live-match-legacy/live-stats",
                HttpMethod.GET, authEntity(), new ParameterizedTypeReference<>() {});

        assertThat(post.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(get.getBody().data().sets().getFirst().events().getFirst().malusAmount()).isNull();
    }

    // ── vocabulaires typés (MV-005) ───────────────────────────────────────────

    /** CA-4: a value outside a closed vocabulary is rejected by deserialization, with its JSON path; nothing saved. */
    @ParameterizedTest
    @CsvSource({
            "/sets/0/events/2, team, MINE, sets[0].events[2].team",
            "/sets/1/events/0, scoredFor, both, sets[1].events[0].scoredFor",
            "/sets/0, wonBy, draw, sets[0].wonBy",
            "/sets/2/events/1/action, category, bonus, sets[2].events[1].action.category",
            "/sets/0/events/0/player, poste, Goalkeeper, sets[0].events[0].player.poste",
            "/sets/1/events/3, sequence, abc, sets[1].events[3].sequence"})
    void should_return400_with_path_and_value_and_persist_nothing_when_posted_value_is_out_of_vocabulary(
            String parent, String field, String value, String path) throws IOException {
        String matchId = "post-vocab-" + field;
        ObjectNode payload = contractExample(matchId);
        ((ObjectNode) payload.at(parent)).put(field, value);

        ResponseEntity<ApiResponse> response = postJson(matchId, payload.toString());

        assertBadRequestEnvelope(response, "Invalid value '" + value + "' at " + path);
        assertThat(matchRepository.findById(matchId)).isEmpty();
    }

    /**
     * CRIT-003: Jackson trims an enum value before giving up (not configurable); accepted and documented. The value
     * is stored canonical, so the strict reading and the audit stay consistent.
     */
    @Test
    void should_store_canonical_value_when_posted_value_has_surrounding_whitespace() throws IOException {
        ObjectNode payload = contractExample("post-vocab-trim");
        ((ObjectNode) payload.at("/sets/0/events/0")).put("team", " mine");
        ((ObjectNode) payload.at("/sets/0")).put("wonBy", "mine ");

        ResponseEntity<ApiResponse> response = postJson("post-vocab-trim", payload.toString());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String where = " FROM match_live_set_events e JOIN match_live_sessions s ON s.id = e.session_id"
                + " WHERE s.match_id = 'post-vocab-trim' AND e.set_number = 1";
        assertThat(jdbcTemplate.queryForObject("SELECT e.won_by" + where, String.class)).isEqualTo("mine");
        assertThat(jdbcTemplate.queryForObject("SELECT e.events -> 0 ->> 'team'" + where, String.class))
                .isEqualTo("mine");
    }

    /** CA-4: Jackson would read a number as the enum index ({@code 0} → mine); it is outside the contract. */
    @Test
    void should_return400_when_posted_team_is_a_number() throws IOException {
        ObjectNode payload = contractExample("post-vocab-number");
        ((ObjectNode) payload.at("/sets/0/events/0")).put("team", 0);

        ResponseEntity<ApiResponse> response = postJson("post-vocab-number", payload.toString());

        assertBadRequestEnvelope(response, "Invalid value '0' at sets[0].events[0].team");
        assertThat(matchRepository.findById("post-vocab-number")).isEmpty();
    }

    @Test
    void should_return400_and_persist_nothing_when_posted_team_is_empty() throws IOException {
        ObjectNode payload = contractExample("post-vocab-empty");
        ((ObjectNode) payload.at("/sets/0/events/0")).put("team", "");

        ResponseEntity<ApiResponse> response = postJson("post-vocab-empty", payload.toString());

        assertBadRequestEnvelope(response, "Invalid value '' at sets[0].events[0].team");
        assertThat(matchRepository.findById("post-vocab-empty")).isEmpty();
    }

    /** CA-6: syntax error → 400 envelope, no Java internals in the message. */
    @Test
    void should_return400_envelope_when_posted_json_is_malformed() {
        ResponseEntity<ApiResponse> response = postJson("post-malformed", "{\"matchId\":\"post-malformed\",\"sets\":[");

        assertBadRequestEnvelope(response, "Malformed JSON request body");
        assertThat(matchRepository.findById("post-malformed")).isEmpty();
    }

    /** CA-7: a timeout is a team event; rejected on the final POST, nothing saved. */
    @Test
    void should_return400_and_persist_nothing_when_posted_timeout_has_player() {
        LiveEventDto timeout = LiveSnapshotFixtures.timeout(3, Side.mine);
        LiveEventDto timeoutWithPlayer = new LiveEventDto(timeout.id(), timeout.sequence(), timeout.ts(), timeout.team(),
                new LivePlayerDto(3L, 7, "Dupont", 4, VolleyPosition.R4), timeout.action(), null, null, null);

        ResponseEntity<ApiResponse> response = postOneSet("post-timeout-player", List.of(
                LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont"),
                LiveSnapshotFixtures.opponentPoint(2, 12),
                timeoutWithPlayer));

        assertBadRequestEnvelope(response, "set 1: event 3: timeout must have player null");
        assertThat(matchRepository.findById("post-timeout-player")).isEmpty();
    }

    /**
     * CA-2: enums are stored with their JSON value. The CHECK constraint chk_won_by (V6) does not exist in tests
     * (create-drop), so the stored values are read back with native SQL.
     */
    @Test
    void should_store_lowercase_values_in_won_by_and_events_when_payload_is_valid() {
        LiveStatsRequest request = new LiveStatsRequest("post-stored-values", ownTeamId, "Les Lynx", "Stockage", "home",
                Instant.parse("2026-06-05T14:45:00.000Z"), new SetsWonDto(1, 1), List.of(
                LiveSnapshotFixtures.set(1, Side.mine, List.of(
                        LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont"),
                        LiveSnapshotFixtures.opponentFault(2, 9))),
                LiveSnapshotFixtures.set(2, Side.opp, List.of(
                        LiveSnapshotFixtures.myFault(1, 3L, 7, "Dupont"),
                        LiveSnapshotFixtures.opponentPoint(2, 12))),
                LiveSnapshotFixtures.set(3, null, List.of(
                        LiveSnapshotFixtures.neutral(1, 4L, 1, "Martin")))));

        ResponseEntity<ApiResponse> post = restTemplate.exchange("/api/v1/matches/post-stored-values/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);

        assertThat(post.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String sets = "FROM match_live_set_events e JOIN match_live_sessions s ON s.id = e.session_id"
                + " WHERE s.match_id = 'post-stored-values'";
        String events = "FROM match_live_set_events e JOIN match_live_sessions s ON s.id = e.session_id"
                + " CROSS JOIN LATERAL jsonb_array_elements(e.events) ev WHERE s.match_id = 'post-stored-values'";
        assertThat(jdbcTemplate.queryForList("SELECT e.won_by " + sets + " ORDER BY e.set_number", String.class))
                .containsExactly("mine", "opp", null);
        assertThat(jdbcTemplate.queryForList("SELECT DISTINCT ev->>'team' " + events, String.class))
                .containsExactlyInAnyOrder("mine", "opp");
        assertThat(jdbcTemplate.queryForList("SELECT DISTINCT ev->>'scoredFor' " + events, String.class))
                .containsExactlyInAnyOrder("mine", "opp", null);
        assertThat(jdbcTemplate.queryForList("SELECT DISTINCT ev->'action'->>'category' " + events, String.class))
                .containsExactlyInAnyOrder("point", "fault", "neutral");
    }

    /**
     * CA-12: rows stored before the timeout rule may hold a timeout carrying a player. Such a player is neither
     * listed by the analysis (ghost 999, set 1) nor credited with the set (real player, set 2), in the match
     * analysis and in the season stats.
     */
    @Test
    void should_ignore_player_of_stored_timeout_when_computing_analysis_and_season_stats() {
        Long teamId = createTeam("Legacy timeout");
        Long playerId = createPlayer(teamId);
        LiveStatsRequest request = new LiveStatsRequest("legacy-timeout-player", teamId, "Les Lynx", "Legacy", "home",
                Instant.parse("2026-06-05T14:45:00.000Z"), new SetsWonDto(1, 0), List.of(
                LiveSnapshotFixtures.set(1, Side.mine, List.of(
                        LiveSnapshotFixtures.attackPoint(1, playerId, 7, "Dupont"))),
                LiveSnapshotFixtures.set(2, null, List.of(LiveSnapshotFixtures.opponentPoint(1, 12)))));
        ResponseEntity<ApiResponse> post = restTemplate.exchange("/api/v1/matches/legacy-timeout-player/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);
        appendStoredEvent(1, timeoutCarrying(2, 999L));
        appendStoredEvent(2, timeoutCarrying(2, playerId));

        ResponseEntity<ApiResponse<LiveMatchAnalysisResponse>> analysis = restTemplate.exchange(
                "/api/v1/matches/legacy-timeout-player/live-stats/analysis",
                HttpMethod.GET, authEntity(), new ParameterizedTypeReference<>() {});
        ResponseEntity<ApiResponse<PlayerSeasonStatsResponse>> season = restTemplate.exchange(
                "/api/v1/players/" + playerId + "/season-stats?teamId=" + teamId,
                HttpMethod.GET, authEntity(), new ParameterizedTypeReference<>() {});

        assertThat(post.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(analysis.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<LivePlayerAnalysisDto> players = analysis.getBody().data().players();
        assertThat(players).extracting(LivePlayerAnalysisDto::playerId).containsExactly(playerId);
        assertThat(players.getFirst().setStats()).extracting(LivePlayerSetAnalysisDto::setNumber).containsExactly(1);
        assertThat(season.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(season.getBody().data().matchCount()).isEqualTo(1);
        assertThat(season.getBody().data().setCount()).isEqualTo(1);
        assertThat(season.getBody().data().totalStats().points()).isEqualTo(1);
    }

    private static String timeoutCarrying(int sequence, Long playerId) {
        return "{\"id\":\"legacy-to-" + playerId + "\",\"sequence\":" + sequence + ",\"ts\":1,\"team\":\"mine\","
                + "\"player\":{\"id\":" + playerId + ",\"jersey\":9,\"name\":\"Fantome\",\"position\":2,"
                + "\"poste\":\"Central\"},\"action\":{\"key\":\"timeout\",\"label\":\"Temps mort\","
                + "\"category\":\"neutral\"},\"trajectory\":null,\"scoredFor\":null}";
    }

    /** Simulates a row written before the timeout rule: appends a raw event to a stored set. */
    private void appendStoredEvent(int setNumber, String eventJson) {
        int updated = jdbcTemplate.update(
                "UPDATE match_live_set_events e SET events = e.events || jsonb_build_array(?::jsonb)"
                        + " FROM match_live_sessions s WHERE s.id = e.session_id"
                        + " AND s.match_id = 'legacy-timeout-player' AND e.set_number = ?",
                eventJson, setNumber);
        assertThat(updated).isEqualTo(1);
    }

    private Long createTeam(String name) {
        ResponseEntity<ApiResponse<TeamDto>> team = restTemplate.exchange("/api/v1/teams", HttpMethod.POST,
                authEntity(new CreateTeamRequest(name, "Lyon", "#000000")), new ParameterizedTypeReference<>() {});
        return team.getBody().data().id();
    }

    private Long createPlayer(Long teamId) {
        ResponseEntity<ApiResponse<PlayerDto>> player = restTemplate.exchange("/api/v1/players", HttpMethod.POST,
                authEntity(new CreatePlayerRequest("Dupont", List.of(VolleyPosition.R4), 7, List.of(teamId))),
                new ParameterizedTypeReference<>() {});
        return player.getBody().data().id();
    }

    private ObjectNode contractExample(String matchId) throws IOException {
        try (InputStream in = new ClassPathResource("live-stats/contract-example-request.json").getInputStream()) {
            ObjectNode payload = (ObjectNode) JSON.readTree(in);
            payload.put("matchId", matchId);
            payload.put("teamId", ownTeamId);
            return payload;
        }
    }

    private ResponseEntity<ApiResponse> postJson(String matchId, String body) {
        HttpHeaders headers = authHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange("/api/v1/matches/" + matchId + "/live-stats",
                HttpMethod.POST, new HttpEntity<>(body, headers), ApiResponse.class);
    }

    /** CA-4 / CA-6: the usual envelope, the exact message, and no Java internals in it. */
    static void assertBadRequestEnvelope(ResponseEntity<ApiResponse> response, String message) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().data()).isNull();
        assertThat(response.getBody().status()).isEqualTo(400);
        assertThat(response.getBody().message()).isEqualTo(message)
                .doesNotContain("vasconcelos.", "java.", "tools.jackson", "Exception");
    }

    // ── taille du corps (MV-004) ──────────────────────────────────────────────


    private static final int ONE_MEGABYTE = 1024 * 1024;
    private static final String TOO_LARGE_MESSAGE = "Request body exceeds 1 MB";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void should_return413_envelope_and_persist_nothing_when_post_content_length_exceeds_one_megabyte() {
        HttpHeaders headers = authHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<ApiResponse> post = restTemplate.exchange("/api/v1/matches/post-too-large/live-stats",
                HttpMethod.POST, new HttpEntity<>(oversizedBody("post-too-large"), headers), ApiResponse.class);

        assertTooLargeAndNotPersisted(post.getStatusCode().value(), post.getBody(), "post-too-large");
    }

    @Test
    void should_return413_envelope_and_persist_nothing_when_chunked_post_exceeds_one_megabyte() throws Exception {
        byte[] body = oversizedBody("post-chunked-too-large").getBytes(StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(
                        "http://localhost:" + port + "/api/v1/matches/post-chunked-too-large/live-stats"))
                .header("Authorization", "Bearer " + authToken)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                // unknown length → HTTP/1.1 Transfer-Encoding: chunked, no Content-Length
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)))
                .version(HttpClient.Version.HTTP_1_1)
                .build();

        HttpResponse<String> response = send(request);

        assertThat(request.bodyPublisher().orElseThrow().contentLength()).isNegative();
        assertTooLargeAndNotPersisted(response.statusCode(), JSON.readValue(response.body(), ApiResponse.class),
                "post-chunked-too-large");
    }

    /** CRIT-001: Spring MVC decodes {@code %61} → {@code a} and routes to the POST handler; the limit must follow. */
    @Test
    void should_return413_and_persist_nothing_when_post_path_is_percent_encoded_and_body_exceeds_one_megabyte()
            throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(
                        "http://localhost:" + port + "/api/v1/matches/post-encoded-too-large/live-st%61ts"))
                .header("Authorization", "Bearer " + authToken)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(oversizedBody("post-encoded-too-large")))
                .build();

        HttpResponse<String> response = send(request);

        assertThat(request.uri().getRawPath()).endsWith("/live-st%61ts");
        assertTooLargeAndNotPersisted(response.statusCode(), JSON.readValue(response.body(), ApiResponse.class),
                "post-encoded-too-large");
    }

    /** Guard for the rejection tests: the same encoded route really reaches the handler and persists (201). */
    @Test
    void should_return201_when_post_path_is_percent_encoded_and_body_is_under_one_megabyte() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(
                        "http://localhost:" + port + "/api/v1/matches/post-encoded-ok/live-st%61ts"))
                .header("Authorization", "Bearer " + authToken)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(
                        JSON.writeValueAsString(LiveSnapshotFixtures.realisticMatch("post-encoded-ok", ownTeamId, 5, 100))))
                .build();

        HttpResponse<String> response = send(request);

        assertThat(response.statusCode()).isEqualTo(HttpStatus.CREATED.value());
        assertThat(matchRepository.findById("post-encoded-ok")).isPresent();
    }

    @Test
    void should_return201_when_posted_realistic_five_set_match_with_hundred_events_per_set() {
        LiveStatsRequest request = LiveSnapshotFixtures.realisticMatch("post-realistic-5x100", ownTeamId, 5, 100);

        ResponseEntity<ApiResponse> post = restTemplate.exchange("/api/v1/matches/post-realistic-5x100/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);

        assertThat(serializedSize(request)).isBetween(100_000, ONE_MEGABYTE);
        assertThat(post.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(matchRepository.findById("post-realistic-5x100")).isPresent();
    }

    @Test
    void should_return201_when_posted_extreme_match_of_ten_sets_with_three_hundred_events_per_set() {
        LiveStatsRequest request = LiveSnapshotFixtures.realisticMatch("post-extreme-10x300", ownTeamId, 10, 300);

        ResponseEntity<ApiResponse> post = restTemplate.exchange("/api/v1/matches/post-extreme-10x300/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);

        assertThat(serializedSize(request)).isLessThan(ONE_MEGABYTE);
        assertThat(post.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(matchRepository.findById("post-extreme-10x300")).isPresent();
    }

    @Test
    void should_return401_or_413_and_persist_nothing_when_unauthenticated_post_exceeds_one_megabyte() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<String> post = restTemplate.exchange("/api/v1/matches/post-unauth-too-large/live-stats",
                HttpMethod.POST, new HttpEntity<>(oversizedBody("post-unauth-too-large"), headers), String.class);

        assertThat(post.getStatusCode().value()).isIn(401, 413);
        assertThat(matchRepository.findById("post-unauth-too-large")).isEmpty();
    }

    /**
     * JSON of a valid, persistable match (short title, realistic events) that exceeds 1 MiB only by its number of
     * events: without the size limit it would be stored (201), so "nothing persisted" is due to the limit.
     */
    private String oversizedBody(String matchId) {
        String body = JSON.writeValueAsString(LiveSnapshotFixtures.oversizedMatch(matchId, ownTeamId));
        assertThat(body.getBytes(StandardCharsets.UTF_8).length).isGreaterThan(ONE_MEGABYTE);
        return body;
    }

    private static HttpResponse<String> send(HttpRequest request) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private void assertTooLargeAndNotPersisted(int status, ApiResponse<?> envelope, String matchId) {
        assertThat(status).isEqualTo(HttpStatus.CONTENT_TOO_LARGE.value());
        assertThat(envelope.data()).isNull();
        assertThat(envelope.status()).isEqualTo(413);
        assertThat(envelope.message()).isEqualTo(TOO_LARGE_MESSAGE);
        assertThat(matchRepository.findById(matchId)).isEmpty();
        ResponseEntity<ApiResponse> get = restTemplate.exchange("/api/v1/matches/" + matchId + "/live-stats",
                HttpMethod.GET, authEntity(), ApiResponse.class);
        assertThat(get.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private static int serializedSize(LiveStatsRequest request) {
        return JSON.writeValueAsBytes(request).length;
    }

    private LiveStatsRequest buildValidRequest(String matchId) {
        return buildValidRequest(matchId, ownTeamId);
    }

    private LiveStatsRequest buildValidRequest(String matchId, Long teamId) {
        LiveEventDto event = new LiveEventDto(
                "ev-001", 1, 1749131100000L, Side.mine,
                new LivePlayerDto(3L, 7, "Dupont", 4, VolleyPosition.R4),
                new LiveActionDto("attack_pt", "Attaque", ActionCategory.point),
                new LiveTrajectoryDto(4, 1),
                Side.mine, null
        );
        LiveSetDto set = new LiveSetDto(1, 4, 2, Side.mine, List.of(event));
        return new LiveStatsRequest(
                matchId, teamId, "Les Lynx", "VSL vs Grenoble", "home",
                Instant.parse("2026-06-05T14:45:00.000Z"),
                new SetsWonDto(2, 1),
                List.of(set)
        );
    }
}
