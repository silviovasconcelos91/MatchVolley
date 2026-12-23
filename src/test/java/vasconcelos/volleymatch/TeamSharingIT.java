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

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** MV-006: a team shared with other accounts, seen by its owner, a member, a removed member and a stranger. */
class TeamSharingIT extends TeamSharingITSupport {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // ── add a member ─────────────────────────────────────────────────────────

    @Test
    void should_give_access_when_owner_adds_exact_pseudo_with_surrounding_spaces() {
        assertError(get("/teams/" + teamId, member), HttpStatus.NOT_FOUND);

        ResponseEntity<String> added = addMember(teamId, "  " + member.pseudo() + " ", owner);

        assertCreated(added);
        assertThat(data(added).propertyNames()).containsExactlyInAnyOrder("userId", "pseudo", "joinedAt", "role");
        assertThat(data(added).get("userId").asString()).isEqualTo(member.id().toString());
        assertThat(data(added).get("pseudo").asString()).isEqualTo(member.pseudo());
        assertThat(Instant.parse(data(added).get("joinedAt").asString())).isBeforeOrEqualTo(Instant.now());
        assertOk(get("/teams/" + teamId, member));
    }

    @Test
    void should_reject_and_keep_members_when_pseudo_is_missing_unknown_own_or_already_member() {
        share(teamId, member);

        assertError(call(HttpMethod.POST, "/teams/" + teamId + ":addMember", "{}", owner), HttpStatus.BAD_REQUEST);
        assertError(addMember(teamId, "   ", owner), HttpStatus.BAD_REQUEST);
        assertError(addMember(teamId, "x".repeat(101), owner), HttpStatus.BAD_REQUEST);
        assertError(addMember(teamId, unique("nobody"), owner), HttpStatus.NOT_FOUND);
        assertError(addMember(teamId, stranger.pseudo().toUpperCase(), owner), HttpStatus.NOT_FOUND);
        assertError(addMember(teamId, owner.pseudo(), owner), HttpStatus.CONFLICT);
        assertError(addMember(teamId, member.pseudo(), owner), HttpStatus.CONFLICT);

        assertThat(memberPseudos(teamId)).containsExactly(member.pseudo());
    }

    /** Such pseudos can no longer be registered, but may exist. The account without spaces always comes first. */
    @Test
    void should_add_account_whose_pseudo_has_spaces_when_typed_exactly_and_no_other_matches() {
        jdbcTemplate.update("UPDATE app_users SET pseudo = pseudo || ' ' WHERE id = ?", stranger.id());
        assertError(addMember(teamId, stranger.pseudo(), owner), HttpStatus.NOT_FOUND);

        ResponseEntity<String> added = addMember(teamId, stranger.pseudo() + " ", owner);

        assertCreated(added);
        assertThat(data(added).get("userId").asString()).isEqualTo(stranger.id().toString());

        jdbcTemplate.update("UPDATE app_users SET pseudo = ? WHERE id = ?", member.pseudo() + " ", stranger.id());
        assertThat(data(addMember(teamId, member.pseudo() + " ", owner)).get("userId").asString())
                .isEqualTo(member.id().toString());
    }

    // ── read ─────────────────────────────────────────────────────────────────

    @Test
    void should_list_own_and_shared_teams_once_with_access_when_member_lists_teams() {
        Long ownTeamId = createTeam("Own team", member.token());
        share(teamId, member);
        share(teamId, stranger);

        JsonNode teams = data(get("/teams", member));

        assertThat(teams.valueStream().map(t -> t.get("id").asLong() + ":" + t.get("access").asString()))
                .containsExactlyInAnyOrder(ownTeamId + ":OWNER", teamId + ":RECORDER");
        assertThat(data(get("/teams", owner)).valueStream().map(t -> t.get("access").asString()))
                .containsExactly("OWNER");
    }

    @Test
    void should_return_access_when_team_is_created_or_its_players_change() {
        ResponseEntity<String> created = call(HttpMethod.POST, "/teams", "{\"name\":\"New\"}", owner);
        ResponseEntity<String> assigned = call(HttpMethod.POST, "/teams/" + teamId + ":assignPlayers",
                "{\"playerIds\":[]}", owner);

        assertThat(data(created).get("access").asString()).isEqualTo("OWNER");
        assertThat(data(assigned).get("access").asString()).isEqualTo("OWNER");
    }

    @Test
    void should_return_same_data_as_owner_when_member_reads_shared_team_and_older_matches() {
        long playerId = createPlayer("Dupont", List.of(teamId), owner);
        String matchId = savedMatch(teamId, playerId, owner);
        share(teamId, member);

        assertThat(withoutAccess(get("/teams/" + teamId, member))).isEqualTo(withoutAccess(get("/teams/" + teamId, owner)));
        assertThat(data(get("/teams/" + teamId, member)).get("access").asString()).isEqualTo("RECORDER");
        assertThat(data(get("/teams/" + teamId, member)).get("players")).hasSize(1);
        for (String path : List.of("/teams/" + teamId + "/matches", "/matches/" + matchId + "/live-stats",
                "/matches/" + matchId + "/live-stats/analysis", seasonStats(playerId, teamId))) {
            ResponseEntity<String> asMember = get(path, member);
            assertOk(asMember);
            assertThat(data(asMember)).as(path).isEqualTo(data(get(path, owner)));
        }
        assertThat(data(get(seasonStats(playerId, teamId), member)).get("matchCount").asInt()).isEqualTo(1);
    }

    @Test
    void should_return404_when_member_asks_season_stats_of_player_not_in_shared_team() {
        long formerPlayer = createPlayer("Former", List.of(), owner);
        long ownPlayer = createPlayer("Mine", List.of(), member);
        share(teamId, member);

        assertError(get(seasonStats(formerPlayer, teamId), member), HttpStatus.NOT_FOUND);
        assertError(get(seasonStats(ownPlayer, teamId), member), HttpStatus.NOT_FOUND);
        assertOk(get(seasonStats(formerPlayer, teamId), owner));
    }

    // ── record a match ───────────────────────────────────────────────────────

    @Test
    void should_add_match_to_team_when_member_saves_it() {
        long playerId = createPlayer("Dupont", List.of(teamId), owner);
        share(teamId, member);
        share(teamId, stranger);
        String byOwner = savedMatch(teamId, playerId, owner);

        String byMember = savedMatch(teamId, playerId, member);

        for (Account account : List.of(owner, member, stranger)) {
            assertThat(data(get("/teams/" + teamId + "/matches", account)).valueStream()
                    .map(m -> m.get("id").asString() + ":" + m.get("recordedBy").asString()))
                    .containsExactlyInAnyOrder(byOwner + ":" + owner.pseudo(), byMember + ":" + member.pseudo());
            assertOk(get("/matches/" + byMember + "/live-stats", account));
            assertThat(data(get(seasonStats(playerId, teamId), account)).get("matchCount").asInt()).isEqualTo(2);
        }
    }

    @Test
    void should_return_null_recordedBy_when_match_was_saved_before_sharing_existed() {
        String matchId = savedMatch(teamId, 3L, owner);
        jdbcTemplate.update("UPDATE matches SET recorded_by_user_id = NULL WHERE id = ?", matchId);

        JsonNode match = data(get("/teams/" + teamId + "/matches", owner)).get(0);

        assertThat(match.has("recordedBy")).isTrue();
        assertThat(match.get("recordedBy").isNull()).isTrue();
    }

    @Test
    void should_drive_live_session_and_link_it_to_the_match_when_member_records_live() {
        share(teamId, member);
        JsonNode session = startedLive(teamId, member);
        String sessionId = session.get("sessionId").asString();

        assertOk(sendSnapshot(sessionId, 1, member));
        assertThat(data(showNames(sessionId, member)).get("showPlayerNames").asBoolean()).isTrue();
        String matchId = unique("match");
        assertCreated(save(match(matchId, teamId, 3L, UUID.fromString(sessionId)), member));

        JsonNode ended = data(end(sessionId, member));
        assertThat(ended.get("status").asString()).isEqualTo("ENDED");
        assertThat(ended.get("matchId").asString()).isEqualTo(matchId);
        String second = startedLive(teamId, member).get("sessionId").asString();
        assertThat(data(end(second, member)).get("status").asString()).isEqualTo("ENDED");
    }

    @Test
    void should_return403_when_session_is_driven_by_owner_of_team_or_another_member() {
        share(teamId, member);
        share(teamId, stranger);
        JsonNode session = startedLive(teamId, member);
        String sessionId = session.get("sessionId").asString();

        for (Account other : List.of(owner, stranger)) {
            assertError(sendSnapshot(sessionId, 1, other), HttpStatus.FORBIDDEN);
            assertError(showNames(sessionId, other), HttpStatus.FORBIDDEN);
            assertError(end(sessionId, other), HttpStatus.FORBIDDEN);
        }
        assertThat(publicStatus(session)).isEqualTo("LIVE");
    }

    // ── delete a duplicate ───────────────────────────────────────────────────

    @Test
    void should_delete_match_and_events_when_owner_deletes_it() {
        long playerId = createPlayer("Dupont", List.of(teamId), owner);
        share(teamId, member);
        String kept = savedMatch(teamId, playerId, owner);
        String duplicate = savedMatch(teamId, playerId, member);

        ResponseEntity<String> deleted = delete("/matches/" + duplicate, owner);

        assertOk(deleted);
        assertThat(rowsOf(duplicate)).isZero();
        for (Account account : List.of(owner, member)) {
            assertError(get("/matches/" + duplicate + "/live-stats", account), HttpStatus.NOT_FOUND);
            assertError(get("/matches/" + duplicate + "/live-stats/analysis", account), HttpStatus.NOT_FOUND);
            assertThat(data(get("/teams/" + teamId + "/matches", account)).valueStream()
                    .map(m -> m.get("id").asString())).containsExactly(kept);
            assertThat(data(get(seasonStats(playerId, teamId), account)).get("matchCount").asInt()).isEqualTo(1);
        }
        assertError(delete("/matches/" + duplicate, owner), HttpStatus.NOT_FOUND);
    }

    @Test
    void should_delete_nothing_when_match_is_deleted_by_member_or_stranger() {
        share(teamId, member);
        String matchId = savedMatch(teamId, 3L, member);
        long rows = rowsOf(matchId);

        assertError(delete("/matches/" + matchId, member), HttpStatus.FORBIDDEN);
        assertError(delete("/matches/" + matchId, stranger), HttpStatus.NOT_FOUND);
        assertError(delete("/matches/" + unique("unknown"), owner), HttpStatus.NOT_FOUND);

        assertThat(rows).isEqualTo(3);
        assertThat(rowsOf(matchId)).isEqualTo(rows);
    }

    // ── manage members ───────────────────────────────────────────────────────

    @Test
    void should_list_members_without_email_when_owner_asks() {
        share(teamId, member);
        share(teamId, stranger);

        ResponseEntity<String> response = get("/teams/" + teamId + "/members", owner);

        assertOk(response);
        assertThat(data(response).valueStream().map(m -> m.get("userId").asString()))
                .containsExactly(member.id().toString(), stranger.id().toString());
        assertThat(data(response).valueStream()).allSatisfy(m ->
                assertThat(m.propertyNames()).containsExactlyInAnyOrder("userId", "pseudo", "joinedAt", "role"));
        assertThat(response.getBody()).doesNotContain("@test.com");
    }

    @Test
    void should_apply_removal_rules_when_owner_or_member_removes_an_access() {
        share(teamId, member);
        share(teamId, stranger);

        assertError(removeMember(teamId, stranger, member), HttpStatus.FORBIDDEN);
        assertError(removeMember(teamId, owner, member), HttpStatus.FORBIDDEN);
        assertError(removeMember(teamId, owner, owner), HttpStatus.NOT_FOUND);
        assertThat(memberPseudos(teamId)).containsExactly(member.pseudo(), stranger.pseudo());

        assertOk(removeMember(teamId, stranger, owner));
        assertError(removeMember(teamId, stranger, owner), HttpStatus.NOT_FOUND);
        assertOk(removeMember(teamId, member, member));
        assertError(removeMember(teamId, member, member), HttpStatus.NOT_FOUND);
        assertThat(memberPseudos(teamId)).isEmpty();
    }

    /** Only what a client has after a login: a token. Its account identifier is never sent back to it. */
    @Test
    void should_leave_team_without_account_id_when_member_only_logged_in() {
        share(teamId, member);
        Account loggedIn = new Account(null, null, null, login(member.email()));

        assertOk(leave(teamId, loggedIn));

        assertError(get("/teams/" + teamId, loggedIn), HttpStatus.NOT_FOUND);
        assertThat(memberPseudos(teamId)).isEmpty();
        assertError(leave(teamId, loggedIn), HttpStatus.NOT_FOUND);
    }

    @Test
    void should_keep_members_when_owner_or_stranger_leaves() {
        share(teamId, member);

        assertError(leave(teamId, owner), HttpStatus.CONFLICT);
        assertError(leave(teamId, stranger), HttpStatus.NOT_FOUND);
        assertError(delete("/teams/" + teamId + "/members/not-a-uuid", owner), HttpStatus.BAD_REQUEST);

        assertThat(memberPseudos(teamId)).containsExactly(member.pseudo());
        assertOk(get("/teams/" + teamId, owner));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void should_lose_access_but_leave_matches_when_member_is_removed_or_leaves(boolean leaves) {
        long playerId = createPlayer("Dupont", List.of(teamId), owner);
        share(teamId, member);
        String matchId = savedMatch(teamId, playerId, member);
        JsonNode matchesBefore = data(get("/teams/" + teamId + "/matches", owner));
        JsonNode statsBefore = data(get(seasonStats(playerId, teamId), owner));

        assertOk(leaves ? leave(teamId, member) : removeMember(teamId, member, owner));

        assertThat(data(get("/teams", member))).isEmpty();
        assertNoAccess(member, matchId, playerId);
        String refused = unique("match");
        assertError(save(match(refused, teamId, playerId, null), member), HttpStatus.NOT_FOUND);
        assertThat(rowsOf(refused)).isZero();
        assertError(delete("/matches/" + matchId, member), HttpStatus.NOT_FOUND);
        assertError(startLive(teamId, member), HttpStatus.FORBIDDEN);
        assertThat(data(get("/teams/" + teamId + "/matches", owner))).isEqualTo(matchesBefore);
        assertThat(matchesBefore.get(0).get("recordedBy").asString()).isEqualTo(member.pseudo());
        assertThat(data(get(seasonStats(playerId, teamId), owner))).isEqualTo(statsBefore);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void should_end_only_sessions_of_this_team_when_member_is_removed_or_leaves(boolean leaves) {
        Long otherTeamId = createTeam("Other team", owner.token());
        Long ownTeamId = createTeam("Own team", member.token());
        share(teamId, member);
        share(teamId, stranger);
        share(otherTeamId, member);
        JsonNode session = startedLive(teamId, member);
        String sessionId = session.get("sessionId").asString();
        assertOk(sendSnapshot(sessionId, 1, member));
        List<JsonNode> untouched = List.of(startedLive(otherTeamId, member), startedLive(ownTeamId, member),
                startedLive(teamId, stranger), startedLive(teamId, owner));

        assertOk(leaves ? leave(teamId, member) : removeMember(teamId, member, owner));

        assertThat(publicStatus(session)).isEqualTo("ENDED");
        assertError(sendSnapshot(sessionId, 2, member), HttpStatus.FORBIDDEN);
        assertError(showNames(sessionId, member), HttpStatus.FORBIDDEN);
        assertError(end(sessionId, member), HttpStatus.FORBIDDEN);
        assertThat(untouched).allSatisfy(s -> assertThat(publicStatus(s)).isEqualTo("LIVE"));
        assertOk(sendSnapshot(untouched.getFirst().get("sessionId").asString(), 1, member));
    }

    /** The removed member can still save matches of their own teams, but no longer touches the session of this one. */
    @Test
    void should_not_link_match_when_session_belongs_to_a_team_the_member_left() {
        Long ownTeamId = createTeam("Own team", member.token());
        share(teamId, member);
        String sessionId = startedLive(teamId, member).get("sessionId").asString();
        assertOk(removeMember(teamId, member, owner));

        assertCreated(save(match(unique("match"), ownTeamId, 3L, UUID.fromString(sessionId)), member));

        assertThat(jdbcTemplate.queryForObject("SELECT match_id FROM live_sessions WHERE id = ?", String.class,
                UUID.fromString(sessionId))).isNull();
    }

    /** CA-18: checked on the public answer itself, for a running session and for one already ended. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void should_hide_player_names_but_keep_score_on_public_page_when_member_is_removed_or_leaves(boolean leaves) {
        Long ownTeamId = createTeam("Own team", member.token());
        share(teamId, member);
        JsonNode ended = liveWithNames(teamId);
        assertOk(end(ended.get("sessionId").asString(), member));
        JsonNode running = liveWithNames(teamId);
        JsonNode ownTeam = liveWithNames(ownTeamId);
        String expiryOfEnded = expiry(ended);
        for (JsonNode session : List.of(ended, running, ownTeam)) {
            assertThat(publicView(session, null).getBody()).contains("Dupont");
        }
        String etagOfEnded = publicView(ended, null).getHeaders().getETag();
        JsonNode scoreBefore = data(publicView(ended, null)).get("sets");

        assertOk(leaves ? leave(teamId, member) : removeMember(teamId, member, owner));

        for (JsonNode session : List.of(ended, running)) {
            ResponseEntity<String> view = publicView(session, null);
            assertOk(view);
            assertThat(view.getBody()).doesNotContain("Dupont");
            assertThat(data(view).get("status").asString()).isEqualTo("ENDED");
            assertThat(data(view).get("topScorers").get(0).get("name").isNull()).isTrue();
            assertThat(data(view).get("sets")).isEqualTo(scoreBefore);
        }
        assertOk(publicView(ended, etagOfEnded));
        assertThat(expiry(ended)).as("an ended session is not published longer").isEqualTo(expiryOfEnded);
        assertThat(publicView(ownTeam, null).getBody()).contains("Dupont");
    }

    /** An expired session waits for the hourly purge: ending it would publish it again for 24 hours. */
    @Test
    void should_not_revive_expired_session_when_member_is_removed() {
        share(teamId, member);
        JsonNode session = startedLive(teamId, member);
        UUID sessionId = UUID.fromString(session.get("sessionId").asString());
        jdbcTemplate.update("UPDATE live_sessions SET expires_at = now() - interval '1 minute' WHERE id = ?", sessionId);

        assertOk(removeMember(teamId, member, owner));

        assertThat(restTemplate.getForEntity("/api/v1/public/live/" + session.get("code").asString(), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void should_access_again_but_not_resume_ended_session_when_removed_member_is_added_back() {
        share(teamId, member);
        String sessionId = startedLive(teamId, member).get("sessionId").asString();
        assertOk(removeMember(teamId, member, owner));

        share(teamId, member);

        assertOk(get("/teams/" + teamId, member));
        assertError(sendSnapshot(sessionId, 1, member), HttpStatus.CONFLICT);
    }

    // ── isolation ────────────────────────────────────────────────────────────

    @Test
    void should_return403_and_change_nothing_when_member_manages_team() {
        long playerId = createPlayer("Dupont", List.of(teamId), owner);
        long memberPlayer = createPlayer("Mine", List.of(), member);
        share(teamId, member);
        JsonNode teamBefore = data(get("/teams/" + teamId, owner));

        assertError(call(HttpMethod.POST, "/teams/" + teamId + ":assignPlayers",
                "{\"playerIds\":[" + memberPlayer + "]}", member), HttpStatus.FORBIDDEN);
        assertError(call(HttpMethod.POST, "/teams/" + teamId + ":removePlayers",
                "{\"playerIds\":[" + playerId + "]}", member), HttpStatus.FORBIDDEN);
        assertError(addMember(teamId, stranger.pseudo(), member), HttpStatus.FORBIDDEN);
        assertError(get("/teams/" + teamId + "/members", member), HttpStatus.FORBIDDEN);

        assertThat(data(get("/teams/" + teamId, owner))).isEqualTo(teamBefore);
        assertThat(memberPseudos(teamId)).containsExactly(member.pseudo());
    }

    @Test
    void should_hide_players_of_owner_when_member_uses_player_endpoints() {
        long playerId = createPlayer("Dupont", List.of(teamId), owner);
        long memberPlayer = createPlayer("Mine", List.of(), member);
        share(teamId, member);

        assertThat(data(get("/players", member)).valueStream().map(p -> p.get("id").asLong()))
                .containsExactly(memberPlayer);
        assertError(get("/players/" + playerId, member), HttpStatus.NOT_FOUND);
        assertError(call(HttpMethod.PUT, "/players/" + playerId, "{\"name\":\"X\"}", member), HttpStatus.NOT_FOUND);
        assertError(delete("/players/" + playerId, member), HttpStatus.NOT_FOUND);
        assertError(call(HttpMethod.POST, "/players",
                "{\"name\":\"X\",\"numero\":1,\"teamIds\":[" + teamId + "]}", member), HttpStatus.NOT_FOUND);
        assertError(call(HttpMethod.PUT, "/players/" + memberPlayer, "{\"teamIds\":[" + teamId + "]}", member),
                HttpStatus.NOT_FOUND);
        assertThat(data(get("/players/" + playerId, owner)).get("name").asString()).isEqualTo("Dupont");
        assertThat(data(get("/teams/" + teamId, owner)).get("players")).hasSize(1);
    }

    @Test
    void should_return404_when_member_reads_another_team_of_the_owner() {
        Long privateTeamId = createTeam("Private team", owner.token());
        long playerId = createPlayer("Dupont", List.of(teamId, privateTeamId), owner);
        String matchId = savedMatch(privateTeamId, playerId, owner);
        share(teamId, member);

        assertThat(data(get("/teams", member))).hasSize(1);
        assertError(get("/teams/" + privateTeamId, member), HttpStatus.NOT_FOUND);
        assertError(get("/teams/" + privateTeamId + "/matches", member), HttpStatus.NOT_FOUND);
        assertError(get("/matches/" + matchId + "/live-stats", member), HttpStatus.NOT_FOUND);
        assertError(get("/matches/" + matchId + "/live-stats/analysis", member), HttpStatus.NOT_FOUND);
        assertError(get(seasonStats(playerId, privateTeamId), member), HttpStatus.NOT_FOUND);
        assertError(delete("/matches/" + matchId, member), HttpStatus.NOT_FOUND);
        assertThat(data(get(seasonStats(playerId, teamId), member)).get("matchCount").asInt()).isZero();
    }

    @Test
    void should_keep_team_hidden_when_account_is_neither_owner_nor_member() {
        long playerId = createPlayer("Dupont", List.of(teamId), owner);
        share(teamId, member);
        String matchId = savedMatch(teamId, playerId, member);

        assertThat(data(get("/teams", stranger))).isEmpty();
        assertNoAccess(stranger, matchId, playerId);
        assertError(save(match(unique("match"), teamId, playerId, null), stranger), HttpStatus.NOT_FOUND);
        assertError(startLive(teamId, stranger), HttpStatus.FORBIDDEN);
        assertError(call(HttpMethod.POST, "/teams/" + teamId + ":assignPlayers", "{\"playerIds\":[]}", stranger),
                HttpStatus.NOT_FOUND);
        assertError(removeMember(teamId, stranger, stranger), HttpStatus.NOT_FOUND);
        assertError(removeMember(teamId, member, stranger), HttpStatus.NOT_FOUND);
        assertThat(memberPseudos(teamId)).containsExactly(member.pseudo());
    }

    /** Older rows may link a team to a match owned by another account: sharing the team must not share them. */
    @Test
    void should_not_show_match_owned_by_another_account_when_it_references_the_shared_team() {
        String foreign = savedMatch(createTeam("Stranger team", stranger.token()), 3L, stranger);
        jdbcTemplate.update("UPDATE matches SET team_id = ? WHERE id = ?", teamId, foreign);
        share(teamId, member);

        for (Account account : List.of(owner, member)) {
            assertThat(data(get("/teams/" + teamId + "/matches", account))).isEmpty();
            assertError(get("/matches/" + foreign + "/live-stats", account), HttpStatus.NOT_FOUND);
            assertError(delete("/matches/" + foreign, account), HttpStatus.NOT_FOUND);
        }
        assertOk(get("/matches/" + foreign + "/live-stats", stranger));
    }

    private JsonNode liveWithNames(Long team) {
        JsonNode session = startedLive(team, member);
        String sessionId = session.get("sessionId").asString();
        assertOk(sendSnapshot(sessionId, 1, member));
        assertOk(showNames(sessionId, member));
        return session;
    }

    private String expiry(JsonNode session) {
        return jdbcTemplate.queryForObject("SELECT expires_at::text FROM live_sessions WHERE id = ?", String.class,
                UUID.fromString(session.get("sessionId").asString()));
    }

    private void assertNoAccess(Account account, String matchId, long playerId) {
        for (String path : List.of("/teams/" + teamId, "/teams/" + teamId + "/matches",
                "/teams/" + teamId + "/members", "/matches/" + matchId + "/live-stats",
                "/matches/" + matchId + "/live-stats/analysis", seasonStats(playerId, teamId))) {
            assertError(get(path, account), HttpStatus.NOT_FOUND);
        }
        assertError(addMember(teamId, account.pseudo(), account), HttpStatus.NOT_FOUND);
    }

    private static String seasonStats(long playerId, Long teamId) {
        return "/players/" + playerId + "/season-stats?teamId=" + teamId;
    }

    private static JsonNode withoutAccess(ResponseEntity<String> team) {
        ObjectNode node = (ObjectNode) data(team);
        node.remove("access");
        return node;
    }

    /** Rows of a match in the three tables that hold it. */
    private long rowsOf(String matchId) {
        return jdbcTemplate.queryForObject("""
                SELECT (SELECT count(*) FROM matches WHERE id = ?)
                     + (SELECT count(*) FROM match_live_sessions WHERE match_id = ?)
                     + (SELECT count(*) FROM match_live_set_events e JOIN match_live_sessions s ON s.id = e.session_id
                        WHERE s.match_id = ?)""", Long.class, matchId, matchId, matchId);
    }
}
