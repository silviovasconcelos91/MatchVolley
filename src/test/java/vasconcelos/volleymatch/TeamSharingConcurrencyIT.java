package vasconcelos.volleymatch;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import vasconcelos.volleymatch.dto.livesession.CreateLiveSessionRequest;
import vasconcelos.volleymatch.dto.livesession.LiveSnapshotRequest;
import vasconcelos.volleymatch.dto.livesession.UpdateLiveSessionRequest;
import vasconcelos.volleymatch.dto.team.AddTeamMemberRequest;
import vasconcelos.volleymatch.dto.team.UpdateTeamMemberRequest;
import vasconcelos.volleymatch.model.team.TeamRole;
import vasconcelos.volleymatch.service.LiveSessionService;
import vasconcelos.volleymatch.service.LiveStatsService;
import vasconcelos.volleymatch.service.TeamMemberService;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MV-006, MV-007: simultaneous changes of a membership. One operation runs in a transaction kept open by the test; the HTTP
 * request that competes with it is awaited until PostgreSQL reports it blocked, then the transaction commits. The
 * interleaving is therefore the same on every run.
 */
class TeamSharingConcurrencyIT extends TeamSharingITSupport {

    @Autowired
    private TeamMemberService teamMemberService;
    @Autowired
    private LiveSessionService liveSessionService;
    @Autowired
    private LiveStatsService liveStatsService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // ── CA-3: two additions ──────────────────────────────────────────────────

    @Test
    void should_return409_when_same_pseudo_is_being_added_by_another_request() {
        ResponseEntity<String> second = whileUncommitted(owner,
                () -> teamMemberService.addMember(teamId, new AddTeamMemberRequest(member.pseudo(), TeamRole.RECORDER)),
                () -> addMember(teamId, member.pseudo(), owner));

        assertError(second, HttpStatus.CONFLICT);
        assertThat(memberPseudos(teamId)).containsExactly(member.pseudo());
    }

    @Test
    void should_add_member_once_and_never_return500_when_requests_are_sent_together() throws Exception {
        int requests = 8;
        CyclicBarrier start = new CyclicBarrier(requests);
        List<CompletableFuture<HttpStatusCode>> responses = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            responses.add(CompletableFuture.supplyAsync(() -> {
                await(start);
                return addMember(teamId, member.pseudo(), owner).getStatusCode();
            }, task -> new Thread(task).start()));
        }
        List<HttpStatusCode> statuses = new ArrayList<>();
        for (CompletableFuture<HttpStatusCode> response : responses) {
            statuses.add(response.get(30, TimeUnit.SECONDS));
        }

        assertThat(statuses).containsOnlyOnce(HttpStatus.CREATED).containsOnly(HttpStatus.CREATED, HttpStatus.CONFLICT);
        assertThat(memberPseudos(teamId)).containsExactly(member.pseudo());
    }

    // ── CA-16, CA-18: the removal comes first ────────────────────────────────

    @Test
    void should_return404_and_save_nothing_when_member_is_being_removed_while_saving_match() {
        share(teamId, member);
        String matchId = unique("match");

        ResponseEntity<String> saved = whileUncommitted(owner, this::removeTheMember,
                () -> save(match(matchId, teamId, 3L, null), member));

        assertError(saved, HttpStatus.NOT_FOUND);
        assertThat(count("SELECT count(*) FROM matches WHERE id = ?", matchId)).isZero();
    }

    @Test
    void should_return403_and_create_nothing_when_member_is_being_removed_while_starting_live() {
        share(teamId, member);

        ResponseEntity<String> started = whileUncommitted(owner, this::removeTheMember,
                () -> startLive(teamId, member));

        assertError(started, HttpStatus.FORBIDDEN);
        assertThat(count("SELECT count(*) FROM live_sessions WHERE team_id = ?", teamId)).isZero();
    }

    /** Without a lock on the session, the late update would write back the status it had read: LIVE. */
    @ParameterizedTest
    @ValueSource(strings = {"snapshot", "patch", "end"})
    void should_return403_and_stay_ended_when_member_is_being_removed_while_driving_session(String action) {
        share(teamId, member);
        JsonNode session = startedLive(teamId, member);
        String sessionId = session.get("sessionId").asString();

        ResponseEntity<String> response = whileUncommitted(owner, this::removeTheMember, () -> switch (action) {
            case "snapshot" -> sendSnapshot(sessionId, 1, member);
            case "patch" -> showNames(sessionId, member);
            default -> end(sessionId, member);
        });

        assertError(response, HttpStatus.FORBIDDEN);
        assertThat(publicStatus(session)).isEqualTo("ENDED");
    }

    // ── CA-16, CA-18: the member comes first ─────────────────────────────────

    @Test
    void should_keep_match_when_member_is_removed_while_match_is_being_saved() {
        share(teamId, member);
        String matchId = unique("match");

        ResponseEntity<String> removed = whileUncommitted(member,
                () -> liveStatsService.saveLiveStats(match(matchId, teamId, 3L, null)),
                () -> removeMember(teamId, member, owner));

        assertOk(removed);
        assertThat(data(get("/teams/" + teamId + "/matches", owner)).get(0).get("recordedBy").asString())
                .isEqualTo(member.pseudo());
        assertError(get("/matches/" + matchId + "/live-stats", member), HttpStatus.NOT_FOUND);
    }

    @Test
    void should_end_new_session_when_member_is_removed_while_session_is_being_created() {
        share(teamId, member);

        ResponseEntity<String> removed = whileUncommitted(member,
                () -> liveSessionService.create(new CreateLiveSessionRequest(teamId, "Live", "home", false)),
                () -> removeMember(teamId, member, owner));

        assertOk(removed);
        assertThat(jdbcTemplate.queryForList("SELECT status FROM live_sessions WHERE team_id = ?", String.class, teamId))
                .containsExactly("ENDED");
    }

    @Test
    void should_end_session_and_keep_last_snapshot_when_member_is_removed_while_sending_it() {
        share(teamId, member);
        JsonNode session = startedLive(teamId, member);
        UUID sessionId = UUID.fromString(session.get("sessionId").asString());

        ResponseEntity<String> removed = whileUncommitted(member, () -> {
            liveSessionService.updateSnapshot(sessionId,
                    new LiveSnapshotRequest(5L, LiveSnapshotFixtures.simpleSnapshot()));
            liveSessionService.update(sessionId, new UpdateLiveSessionRequest(true));
        }, () -> removeMember(teamId, member, owner));

        assertOk(removed);
        assertThat(publicStatus(session)).isEqualTo("ENDED");
        assertThat(count("SELECT revision FROM live_sessions WHERE id = ?", sessionId)).isEqualTo(5);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT show_player_names FROM live_sessions WHERE id = ?", Boolean.class, sessionId)).isFalse();
    }

    // ── MV-007, CA-15: change of role against recording ───────────────────────

    @Test
    void should_return403_and_save_nothing_when_member_is_becoming_viewer_while_saving_match() {
        share(teamId, member);
        UUID sessionId = UUID.fromString(startedLive(teamId, member).get("sessionId").asString());
        String matchId = unique("match");

        ResponseEntity<String> saved = whileUncommitted(owner, () -> changeRoleOfMember(TeamRole.VIEWER),
                () -> save(match(matchId, teamId, 3L, sessionId), member));

        assertError(saved, HttpStatus.FORBIDDEN);
        assertThat(count("SELECT count(*) FROM matches WHERE id = ?", matchId)).isZero();
        assertEndedWithMatch(sessionId, null);
    }

    @Test
    void should_return403_and_create_nothing_when_member_is_becoming_viewer_while_starting_live() {
        share(teamId, member);

        ResponseEntity<String> started = whileUncommitted(owner, () -> changeRoleOfMember(TeamRole.VIEWER),
                () -> startLive(teamId, member));

        assertError(started, HttpStatus.FORBIDDEN);
        assertThat(count("SELECT count(*) FROM live_sessions WHERE team_id = ?", teamId)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"snapshot", "patch", "end"})
    void should_return403_and_stay_ended_when_member_is_becoming_viewer_while_driving_session(String action) {
        share(teamId, member);
        JsonNode session = startedLive(teamId, member);
        String sessionId = session.get("sessionId").asString();

        ResponseEntity<String> response = whileUncommitted(owner, () -> changeRoleOfMember(TeamRole.VIEWER),
                () -> switch (action) {
                    case "snapshot" -> sendSnapshot(sessionId, 1, member);
                    case "patch" -> showNames(sessionId, member);
                    default -> end(sessionId, member);
                });

        assertError(response, HttpStatus.FORBIDDEN);
        assertThat(publicStatus(session)).isEqualTo("ENDED");
        assertThat(namesShown(sessionId)).isFalse();
    }

    @Test
    void should_keep_match_when_member_becomes_viewer_while_match_is_being_saved() {
        share(teamId, member);
        UUID sessionId = UUID.fromString(startedLive(teamId, member).get("sessionId").asString());
        String matchId = unique("match");

        ResponseEntity<String> changed = whileUncommitted(member,
                () -> liveStatsService.saveLiveStats(match(matchId, teamId, 3L, sessionId)),
                () -> changeRole(teamId, member, "VIEWER", owner));

        assertOk(changed);
        assertOk(get("/matches/" + matchId + "/live-stats", member));
        assertEndedWithMatch(sessionId, matchId);
    }

    private void assertEndedWithMatch(UUID sessionId, String matchId) {
        assertThat(jdbcTemplate.queryForMap("SELECT status, match_id FROM live_sessions WHERE id = ?", sessionId))
                .containsEntry("status", "ENDED")
                .containsEntry("match_id", matchId);
    }

    @Test
    void should_end_new_session_when_member_becomes_viewer_while_session_is_being_created() {
        share(teamId, member);

        ResponseEntity<String> changed = whileUncommitted(member,
                () -> liveSessionService.create(new CreateLiveSessionRequest(teamId, "Live", "home", true)),
                () -> changeRole(teamId, member, "VIEWER", owner));

        assertOk(changed);
        assertThat(jdbcTemplate.queryForList("SELECT status || show_player_names FROM live_sessions WHERE team_id = ?",
                String.class, teamId)).containsExactly("ENDEDfalse");
    }

    @Test
    void should_end_session_and_hide_names_when_member_becomes_viewer_while_showing_them() {
        share(teamId, member);
        JsonNode session = startedLive(teamId, member);
        String sessionId = session.get("sessionId").asString();

        ResponseEntity<String> changed = whileUncommitted(member,
                () -> liveSessionService.update(UUID.fromString(sessionId), new UpdateLiveSessionRequest(true)),
                () -> changeRole(teamId, member, "VIEWER", owner));

        assertOk(changed);
        assertThat(publicStatus(session)).isEqualTo("ENDED");
        assertThat(namesShown(sessionId)).isFalse();
    }

    // ── MV-007: change of role against another change of the same membership ───

    @Test
    void should_return404_when_member_is_being_removed_while_role_changes() {
        share(teamId, member);

        ResponseEntity<String> changed = whileUncommitted(owner, this::removeTheMember,
                () -> changeRole(teamId, member, "VIEWER", owner));

        assertError(changed, HttpStatus.NOT_FOUND);
        assertThat(memberPseudos(teamId)).isEmpty();
    }

    @Test
    void should_remove_member_when_role_is_being_changed() {
        share(teamId, member);

        ResponseEntity<String> removed = whileUncommitted(owner, () -> changeRoleOfMember(TeamRole.VIEWER),
                () -> removeMember(teamId, member, owner));

        assertOk(removed);
        assertThat(memberPseudos(teamId)).isEmpty();
    }

    /** The second change must start from the committed role: from the older one, it would look like no change. */
    @Test
    void should_apply_last_role_when_two_changes_are_simultaneous() {
        share(teamId, member);

        ResponseEntity<String> second = whileUncommitted(owner, () -> changeRoleOfMember(TeamRole.VIEWER),
                () -> changeRole(teamId, member, "RECORDER", owner));

        assertOk(second);
        assertThat(memberRoles(teamId)).containsExactly(member.pseudo() + ":RECORDER");
        savedMatch(teamId, 3L, member);
    }

    // ── CA-12: two deletions ─────────────────────────────────────────────────

    @Test
    void should_return404_when_match_is_being_deleted_by_another_request() {
        String matchId = savedMatch(teamId, 3L, owner);

        ResponseEntity<String> second = whileUncommitted(owner, () -> liveStatsService.deleteMatch(matchId),
                () -> delete("/matches/" + matchId, owner));

        assertError(second, HttpStatus.NOT_FOUND);
    }

    private void changeRoleOfMember(TeamRole role) {
        teamMemberService.changeRole(teamId, member.id(), new UpdateTeamMemberRequest(role));
    }

    private boolean namesShown(String sessionId) {
        return jdbcTemplate.queryForObject("SELECT show_player_names FROM live_sessions WHERE id = ?", Boolean.class,
                UUID.fromString(sessionId));
    }

    private void removeTheMember() {
        teamMemberService.removeMember(teamId, member.id());
    }

    /** Runs {@code first} as {@code account}, sends {@code second}, and commits once {@code second} is blocked. */
    private ResponseEntity<String> whileUncommitted(Account account, Runnable first,
                                                    Supplier<ResponseEntity<String>> second) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(account.email(), null, List.of()));
        CompletableFuture<ResponseEntity<String>> response =
                new TransactionTemplate(transactionManager).execute(status -> {
                    first.run();
                    int pid = jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
                    CompletableFuture<ResponseEntity<String>> sent = CompletableFuture.supplyAsync(second);
                    awaitBlockedBy(pid, sent);
                    return sent;
                });
        return response.orTimeout(30, TimeUnit.SECONDS).join();
    }

    private void awaitBlockedBy(int pid, CompletableFuture<?> request) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        while (count("SELECT count(*) FROM pg_stat_activity WHERE ? = ANY (pg_blocking_pids(pid))", pid) == 0) {
            assertThat(request).as("the request must wait for the open transaction").isNotDone();
            assertThat(Instant.now()).as("the request never waited for the open transaction").isBefore(deadline);
            sleep();
        }
    }

    private long count(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, Long.class, argument);
    }

    private static void sleep() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
