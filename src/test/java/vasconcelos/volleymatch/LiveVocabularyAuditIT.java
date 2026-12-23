package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;
import vasconcelos.volleymatch.dto.live.SetsWonDto;
import vasconcelos.volleymatch.dto.livesession.LiveSessionDto;
import vasconcelos.volleymatch.model.match.Side;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MV-005 / CA-0: the production audit queries ({@code src/test/resources/audit/MV-005-ca0-audit.sql}) are run on
 * rows planted in the test database, so the user runs SQL that is known to count what the strict reading rejects.
 * Counts are compared before / after planting, since other ITs share the database; the planted rows are unreadable by
 * design and are deleted afterwards.
 */
class LiveVocabularyAuditIT extends LiveSessionITSupport {

    private static final String MATCH_ID = "audit-legacy";
    private static final String VALID_EVENT = "{\"sequence\":1,\"team\":\"mine\",\"player\":{\"id\":3,\"jersey\":7},"
            + "\"action\":{\"key\":\"attack_pt\",\"category\":\"point\"},\"scoredFor\":\"mine\"}";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<UUID> plantedSessions = new ArrayList<>();

    @Test
    void should_count_out_of_vocabulary_rows_when_running_audit_queries() throws IOException {
        List<String> queries = auditQueries();
        List<Long> before = run(queries);
        List<Long> after;
        try {
            plantStoredEvents("""
                    [%s,
                     {"sequence":2,"team":"MINE","action":{"key":"attack_pt","category":"point"},"scoredFor":"mine"},
                     {"sequence":3,"team":"opp","action":{"key":"attack_pt","category":"point"},"scoredFor":0},
                     {"sequence":4,"team":"mine","action":{"key":"x","category":"bonus"},"scoredFor":null},
                     {"sequence":5,"team":"Opp","action":{"key":"x","category":"Point"},"scoredFor":"opp"},
                     {"sequence":6,"team":null,"action":{"key":"good_recv","category":null}},
                     {"sequence":7,"team":"mine","player":{"id":3,"jersey":7},
                      "action":{"key":"timeout","category":"neutral"},"scoredFor":null},
                     {"sequence":8,"team":"opp","player":null,"action":{"key":"timeout","category":"neutral"}},
                     {"sequence":9,"team":" mine","action":{"key":"attack_pt","category":"point\\t"},
                      "scoredFor":"mine "}]"""
                    .formatted(VALID_EVENT));
            plantSnapshot("{\"sets\":[{\"setNumber\":1,\"wonBy\":\"draw\",\"events\":[" + VALID_EVENT + "]}]}");
            // CRIT-003: surrounding whitespace is trimmed by Jackson, so it is readable and must not be counted.
            plantSnapshot("{\"sets\":[{\"setNumber\":1,\"wonBy\":\" opp\",\"events\":[" + VALID_EVENT + "]}]}");
            plantSnapshot("{\"sets\":[{\"setNumber\":1,\"wonBy\":null,\"events\":["
                    + VALID_EVENT.replace("\"team\":\"mine\"", "\"team\":\"MINE\"") + "]}]}");
            plantSnapshot("{\"sets\":[{\"setNumber\":1,\"wonBy\":\"mine\",\"events\":[" + VALID_EVENT + "]}]}");
            after = run(queries);
        } finally {
            // No ON DELETE CASCADE in the test schema (create-drop): children first.
            jdbcTemplate.update("DELETE FROM match_live_set_events e USING match_live_sessions s"
                    + " WHERE s.id = e.session_id AND s.match_id = ?", MATCH_ID);
            jdbcTemplate.update("DELETE FROM match_live_sessions WHERE match_id = ?", MATCH_ID);
            jdbcTemplate.update("DELETE FROM matches WHERE id = ?", MATCH_ID);
            plantedSessions.forEach(id -> jdbcTemplate.update("DELETE FROM live_sessions WHERE id = ?", id));
        }

        // A1: MINE, 0, bonus, Opp/Point (counted once), not the trimmed seq 9; A2: the timeout with a player;
        // A3: draw, MINE, not " opp".
        assertThat(queries).hasSize(3);
        assertThat(after.get(0) - before.get(0)).isEqualTo(4);
        assertThat(after.get(1) - before.get(1)).isEqualTo(1);
        assertThat(after.get(2) - before.get(2)).isEqualTo(2);
    }

    /** Posts a valid match (team id that no team has), then overwrites its stored events with raw JSON. */
    private void plantStoredEvents(String events) {
        LiveStatsRequest request = new LiveStatsRequest(MATCH_ID, -1L, "Les Lynx", "Audit", "home",
                Instant.parse("2026-06-05T14:45:00.000Z"), new SetsWonDto(0, 0), List.of(
                LiveSnapshotFixtures.set(1, Side.mine, List.of(LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont")))));
        ResponseEntity<ApiResponse> post = restTemplate.exchange("/api/v1/matches/" + MATCH_ID + "/live-stats",
                HttpMethod.POST, authEntity(request), ApiResponse.class);
        assertThat(post.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        int updated = jdbcTemplate.update("UPDATE match_live_set_events e SET events = ?::jsonb"
                + " FROM match_live_sessions s WHERE s.id = e.session_id AND s.match_id = ?", events, MATCH_ID);
        assertThat(updated).isEqualTo(1);
    }

    private void plantSnapshot(String snapshot) {
        LiveSessionDto session = createSession(createTeam("Audit", authToken), false);
        plantedSessions.add(session.sessionId());
        int updated = jdbcTemplate.update("UPDATE live_sessions SET snapshot = ?::jsonb WHERE id = ?",
                snapshot, session.sessionId());
        assertThat(updated).isEqualTo(1);
    }

    private List<Long> run(List<String> queries) {
        return queries.stream().map(sql -> jdbcTemplate.queryForObject(sql, Long.class)).toList();
    }

    private static List<String> auditQueries() throws IOException {
        try (InputStream in = new ClassPathResource("audit/MV-005-ca0-audit.sql").getInputStream()) {
            String withoutComments = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .filter(line -> !line.stripLeading().startsWith("--"))
                    .collect(Collectors.joining("\n"));
            return Arrays.stream(withoutComments.split(";"))
                    .map(String::strip)
                    .filter(sql -> !sql.isEmpty())
                    .toList();
        }
    }
}
