package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MV-007: role of each member of a shared team. What a RECORDER may do is covered by {@link TeamSharingIT}, whose
 * members all have this role.
 */
class TeamRoleIT extends TeamSharingITSupport {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // ── give a role ──────────────────────────────────────────────────────────

    @ParameterizedTest
    @ValueSource(strings = {"RECORDER", "VIEWER"})
    void should_give_requested_role_when_member_is_added(String role) {
        ResponseEntity<String> added = addMember(teamId, member.pseudo(), role, owner);

        assertCreated(added);
        assertThat(data(added).get("role").asString()).isEqualTo(role);
        assertThat(memberRoles(teamId)).containsExactly(member.pseudo() + ":" + role);
        assertThat(accessOf(teamId, member)).isEqualTo(role);
    }

    @Test
    void should_make_viewer_when_role_is_absent_or_null() {
        ResponseEntity<String> absent = call(HttpMethod.POST, "/teams/" + teamId + ":addMember",
                "{\"pseudo\":\"" + member.pseudo() + "\"}", owner);
        ResponseEntity<String> asNull = addMember(teamId, stranger.pseudo(), null, owner);

        assertThat(data(absent).get("role").asString()).isEqualTo("VIEWER");
        assertThat(data(asNull).get("role").asString()).isEqualTo("VIEWER");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"OWNER\"", "\"ADMIN\"", "\"viewer\"", "\"\"", "\"  \"", "1", "[\"VIEWER\"]"})
    void should_return400_and_change_nothing_when_role_is_unknown(String role) {
        share(teamId, member, "RECORDER");

        ResponseEntity<String> added = call(HttpMethod.POST, "/teams/" + teamId + ":addMember",
                "{\"pseudo\":\"" + stranger.pseudo() + "\",\"role\":" + role + "}", owner);
        ResponseEntity<String> changed = call(HttpMethod.PATCH, "/teams/" + teamId + "/members/" + member.id(),
                "{\"role\":" + role + "}", owner);

        for (ResponseEntity<String> response : List.of(added, changed)) {
            assertError(response, HttpStatus.BAD_REQUEST);
            assertThat(response.getBody()).contains("at role").doesNotContain("vasconcelos").doesNotContain("Role\"");
        }
        assertThat(memberRoles(teamId)).containsExactly(member.pseudo() + ":RECORDER");
    }

    @Test
    void should_apply_new_role_at_once_and_keep_joinedAt_when_owner_changes_it() {
        share(teamId, member, "VIEWER");
        share(teamId, stranger, "VIEWER");
        JsonNode before = data(get("/teams/" + teamId + "/members", owner)).get(0);

        ResponseEntity<String> changed = changeRole(teamId, member, "RECORDER", owner);

        assertOk(changed);
        assertThat(data(changed).propertyNames()).containsExactlyInAnyOrder("userId", "pseudo", "joinedAt", "role");
        assertThat(data(changed).get("role").asString()).isEqualTo("RECORDER");
        assertThat(data(changed).get("userId")).isEqualTo(before.get("userId"));
        assertThat(data(changed).get("joinedAt")).isEqualTo(before.get("joinedAt"));
        assertThat(data(get("/teams/" + teamId + "/members", owner)).get(0)).isEqualTo(data(changed));
        assertThat(memberRoles(teamId)).containsExactly(member.pseudo() + ":RECORDER", stranger.pseudo() + ":VIEWER");
        assertThat(accessOf(teamId, member)).isEqualTo("RECORDER");
        savedMatch(teamId, 3L, member);
    }

    @Test
    void should_have_no_effect_when_same_role_is_given_again() {
        share(teamId, member, "RECORDER");
        JsonNode session = startedLive(teamId, member);

        ResponseEntity<String> changed = changeRole(teamId, member, "RECORDER", owner);

        assertOk(changed);
        assertThat(data(changed).get("role").asString()).isEqualTo("RECORDER");
        assertThat(publicStatus(session)).isEqualTo("LIVE");
        assertOk(sendSnapshot(session.get("sessionId").asString(), 1, member));
    }

    @Test
    void should_refuse_role_change_when_role_is_missing_or_caller_is_not_owner_or_target_is_not_member() {
        share(teamId, member, "VIEWER");
        Account recorder = account("recorder");
        share(teamId, recorder, "RECORDER");
        List<String> before = memberRoles(teamId);
        String path = "/teams/" + teamId + "/members/";

        assertError(call(HttpMethod.PATCH, path + member.id(), "{}", owner), HttpStatus.BAD_REQUEST);
        assertError(call(HttpMethod.PATCH, path + member.id(), "{\"role\":null}", owner), HttpStatus.BAD_REQUEST);
        assertError(call(HttpMethod.PATCH, path + "me", "{\"role\":\"VIEWER\"}", owner), HttpStatus.BAD_REQUEST);
        for (Account caller : List.of(member, recorder)) {
            assertError(changeRole(teamId, member, "RECORDER", caller), HttpStatus.FORBIDDEN);
            assertError(changeRole(teamId, recorder, "VIEWER", caller), HttpStatus.FORBIDDEN);
        }
        assertError(changeRole(teamId, member, "RECORDER", stranger), HttpStatus.NOT_FOUND);
        assertError(changeRole(teamId, stranger, "RECORDER", owner), HttpStatus.NOT_FOUND);
        assertError(changeRole(teamId, owner, "VIEWER", owner), HttpStatus.NOT_FOUND);

        assertThat(memberRoles(teamId)).isEqualTo(before);
    }

    // ── view only ────────────────────────────────────────────────────────────

    @Test
    void should_return_same_data_as_owner_when_viewer_reads_team() {
        long playerId = createPlayer("Dupont", List.of(teamId), owner);
        String matchId = savedMatch(teamId, playerId, owner);
        share(teamId, member, "VIEWER");

        assertThat(withoutAccess(get("/teams/" + teamId, member)))
                .isEqualTo(withoutAccess(get("/teams/" + teamId, owner)));
        for (String path : List.of("/teams/" + teamId + "/matches", "/matches/" + matchId + "/live-stats",
                "/matches/" + matchId + "/live-stats/analysis",
                "/players/" + playerId + "/season-stats?teamId=" + teamId)) {
            ResponseEntity<String> asViewer = get(path, member);
            assertOk(asViewer);
            assertThat(data(asViewer)).as(path).isEqualTo(data(get(path, owner)));
        }
    }

    @Test
    void should_return403_and_create_nothing_when_viewer_records() {
        share(teamId, member, "VIEWER");
        String matchId = unique("match");

        assertError(save(match(matchId, teamId, 3L, null), member), HttpStatus.FORBIDDEN);
        assertError(startLive(teamId, member), HttpStatus.FORBIDDEN);

        assertThat(count("SELECT count(*) FROM matches WHERE id = ?", matchId)).isZero();
        assertThat(count("SELECT count(*) FROM live_sessions WHERE team_id = ?", teamId)).isZero();
    }

    @Test
    void should_return403_when_viewer_manages_team_but_let_them_leave() {
        long playerId = createPlayer("Dupont", List.of(teamId), owner);
        long ownPlayer = createPlayer("Mine", List.of(), member);
        String matchId = savedMatch(teamId, playerId, owner);
        share(teamId, member, "VIEWER");
        share(teamId, stranger, "VIEWER");
        JsonNode teamBefore = data(get("/teams/" + teamId, owner));

        assertError(call(HttpMethod.POST, "/teams/" + teamId + ":assignPlayers",
                "{\"playerIds\":[" + ownPlayer + "]}", member), HttpStatus.FORBIDDEN);
        assertError(call(HttpMethod.POST, "/teams/" + teamId + ":removePlayers",
                "{\"playerIds\":[" + playerId + "]}", member), HttpStatus.FORBIDDEN);
        assertError(addMember(teamId, account("other").pseudo(), "VIEWER", member), HttpStatus.FORBIDDEN);
        assertError(get("/teams/" + teamId + "/members", member), HttpStatus.FORBIDDEN);
        assertError(removeMember(teamId, stranger, member), HttpStatus.FORBIDDEN);
        assertError(delete("/matches/" + matchId, member), HttpStatus.FORBIDDEN);

        assertThat(data(get("/teams/" + teamId, owner))).isEqualTo(teamBefore);
        assertThat(memberPseudos(teamId)).containsExactly(member.pseudo(), stranger.pseudo());
        assertOk(get("/matches/" + matchId + "/live-stats", owner));
        assertOk(leave(teamId, member));
        assertThat(memberPseudos(teamId)).containsExactly(stranger.pseudo());
    }

    // ── change of role while recording ───────────────────────────────────────

    @Test
    void should_end_sessions_and_refuse_recording_when_recorder_becomes_viewer() {
        Long otherTeamId = createTeam("Other team", owner.token());
        Long ownTeamId = createTeam("Own team", member.token());
        share(teamId, member, "RECORDER");
        share(otherTeamId, member, "RECORDER");
        share(teamId, stranger, "RECORDER");
        JsonNode session = startedLive(teamId, member);
        String sessionId = session.get("sessionId").asString();
        assertOk(sendSnapshot(sessionId, 1, member));
        List<JsonNode> untouched = List.of(startedLive(otherTeamId, member), startedLive(ownTeamId, member),
                startedLive(teamId, stranger));

        assertOk(changeRole(teamId, member, "VIEWER", owner));

        assertThat(publicStatus(session)).isEqualTo("ENDED");
        assertError(sendSnapshot(sessionId, 2, member), HttpStatus.FORBIDDEN);
        assertError(showNames(sessionId, member), HttpStatus.FORBIDDEN);
        assertError(end(sessionId, member), HttpStatus.FORBIDDEN);
        String matchId = unique("match");
        assertError(save(match(matchId, teamId, 3L, UUID.fromString(sessionId)), member), HttpStatus.FORBIDDEN);
        assertThat(count("SELECT count(*) FROM matches WHERE id = ?", matchId)).isZero();
        assertThat(untouched).allSatisfy(s -> assertThat(publicStatus(s)).isEqualTo("LIVE"));
        assertOk(sendSnapshot(untouched.getFirst().get("sessionId").asString(), 1, member));
    }

    /** The viewer still records for their own teams: that must not reach their former session of this one. */
    @Test
    void should_not_link_match_of_own_team_when_session_belongs_to_a_team_only_viewed() {
        Long ownTeamId = createTeam("Own team", member.token());
        share(teamId, member, "RECORDER");
        UUID sessionId = UUID.fromString(startedLive(teamId, member).get("sessionId").asString());
        assertOk(changeRole(teamId, member, "VIEWER", owner));

        assertCreated(save(match(unique("match"), ownTeamId, 3L, sessionId), member));

        assertThat(jdbcTemplate.queryForObject("SELECT match_id FROM live_sessions WHERE id = ?", String.class,
                sessionId)).isNull();
    }

    @Test
    void should_hide_player_names_but_keep_score_on_public_page_when_recorder_becomes_viewer() {
        share(teamId, member, "RECORDER");
        JsonNode ended = liveWithNames();
        assertOk(end(ended.get("sessionId").asString(), member));
        JsonNode running = liveWithNames();
        JsonNode scoreBefore = data(publicView(running, null)).get("sets");

        assertOk(changeRole(teamId, member, "VIEWER", owner));

        for (JsonNode session : List.of(ended, running)) {
            assertError(showNames(session.get("sessionId").asString(), member), HttpStatus.FORBIDDEN);
            ResponseEntity<String> view = publicView(session, null);
            assertOk(view);
            assertThat(view.getBody()).doesNotContain("Dupont");
            assertThat(data(view).get("sets")).isEqualTo(scoreBefore);
        }
    }

    @Test
    void should_keep_and_show_recorded_matches_when_recorder_becomes_viewer() {
        share(teamId, member, "RECORDER");
        String matchId = savedMatch(teamId, 3L, member);
        JsonNode before = data(get("/teams/" + teamId + "/matches", owner));

        assertOk(changeRole(teamId, member, "VIEWER", owner));

        assertThat(before.get(0).get("recordedBy").asString()).isEqualTo(member.pseudo());
        assertThat(data(get("/teams/" + teamId + "/matches", owner))).isEqualTo(before);
        assertThat(data(get("/teams/" + teamId + "/matches", member))).isEqualTo(before);
        assertOk(get("/matches/" + matchId + "/live-stats", member));
    }

    @Test
    void should_save_match_started_before_when_viewer_becomes_recorder_again() {
        share(teamId, member, "RECORDER");
        JsonNode session = startedLive(teamId, member);
        String sessionId = session.get("sessionId").asString();
        assertOk(changeRole(teamId, member, "VIEWER", owner));

        assertOk(changeRole(teamId, member, "RECORDER", owner));

        assertThat(publicStatus(session)).isEqualTo("ENDED");
        assertError(sendSnapshot(sessionId, 1, member), HttpStatus.CONFLICT);
        assertCreated(save(match(unique("match"), teamId, 3L, UUID.fromString(sessionId)), member));
        assertThat(publicStatus(session)).isEqualTo("ENDED");
        assertThat(publicStatus(startedLive(teamId, member))).isEqualTo("LIVE");
    }

    // ── isolation ────────────────────────────────────────────────────────────

    @Test
    void should_apply_role_to_its_own_team_only_when_member_of_two_teams() {
        Long viewedTeamId = createTeam("Viewed team", owner.token());
        Long ownTeamId = createTeam("Own team", member.token());
        share(teamId, member, "RECORDER");
        share(viewedTeamId, member, "VIEWER");
        share(viewedTeamId, stranger, "RECORDER");

        savedMatch(teamId, 3L, member);
        assertError(save(match(unique("match"), viewedTeamId, 3L, null), member), HttpStatus.FORBIDDEN);
        assertError(startLive(viewedTeamId, member), HttpStatus.FORBIDDEN);

        assertThat(data(get("/teams", member)).valueStream()
                .map(t -> t.get("id").asLong() + ":" + t.get("access").asString()))
                .containsExactlyInAnyOrder(ownTeamId + ":OWNER", teamId + ":RECORDER", viewedTeamId + ":VIEWER");
    }

    private String accessOf(Long team, Account account) {
        return data(get("/teams/" + team, account)).get("access").asString();
    }

    private JsonNode liveWithNames() {
        JsonNode session = startedLive(teamId, member);
        String sessionId = session.get("sessionId").asString();
        assertOk(sendSnapshot(sessionId, 1, member));
        assertOk(showNames(sessionId, member));
        assertThat(publicView(session, null).getBody()).contains("Dupont");
        return session;
    }

    private long count(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, Long.class, argument);
    }

    private static JsonNode withoutAccess(ResponseEntity<String> team) {
        ObjectNode node = (ObjectNode) data(team);
        node.remove("access");
        return node;
    }
}
