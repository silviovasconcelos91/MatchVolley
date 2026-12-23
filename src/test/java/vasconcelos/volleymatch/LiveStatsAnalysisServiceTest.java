package vasconcelos.volleymatch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vasconcelos.volleymatch.dto.live.LiveActionDto;
import vasconcelos.volleymatch.dto.live.LiveAttackZoneDto;
import vasconcelos.volleymatch.dto.live.LiveEventDto;
import vasconcelos.volleymatch.dto.live.LiveMatchAnalysisResponse;
import vasconcelos.volleymatch.dto.live.LivePlayerAnalysisDto;
import vasconcelos.volleymatch.dto.live.LivePlayerDto;
import vasconcelos.volleymatch.dto.live.LivePlayerSetAnalysisDto;
import vasconcelos.volleymatch.dto.live.LiveScopeStatsDto;
import vasconcelos.volleymatch.dto.live.LiveScoreDto;
import vasconcelos.volleymatch.dto.live.LiveTimeoutDto;
import vasconcelos.volleymatch.dto.live.LiveTrajectoryDto;
import vasconcelos.volleymatch.dto.live.TimelineEntryDto;
import vasconcelos.volleymatch.model.match.ActionCategory;
import vasconcelos.volleymatch.model.match.Match;
import vasconcelos.volleymatch.model.match.MatchLiveSession;
import vasconcelos.volleymatch.model.match.MatchLiveSetEvent;
import vasconcelos.volleymatch.model.match.MatchResult;
import vasconcelos.volleymatch.model.match.Side;
import vasconcelos.volleymatch.model.match.VolleyPosition;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.MatchLiveSessionRepository;
import vasconcelos.volleymatch.service.AuthService;
import vasconcelos.volleymatch.service.LiveStatsAnalysisService;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.when;


@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LiveStatsAnalysisServiceTest {

    @Mock private MatchLiveSessionRepository liveSessionRepository;
    @Mock private AuthService authService;
    @InjectMocks private LiveStatsAnalysisService service;

    private AppUser testUser;

    @BeforeEach
    void setUp() {
        testUser = AppUser.builder().email("t@t.com").pseudo("t").password("h").build();
        when(authService.getCurrentUser()).thenReturn(testUser);
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private LiveEventDto event(int seq, Side team, String key, ActionCategory category, String label,
                               Side scoredFor, Long playerId, Integer playerPos,
                               Integer trajFrom, Integer trajTo) {
        LivePlayerDto player = playerId != null
                ? new LivePlayerDto(playerId, 7, "Dupont", playerPos, null)
                : new LivePlayerDto(null, 5, "Adv #5", playerPos, null);
        LiveActionDto action = new LiveActionDto(key, label, category);
        LiveTrajectoryDto traj = (trajFrom != null || trajTo != null) ? new LiveTrajectoryDto(trajFrom, trajTo) : null;
        return new LiveEventDto("ev-" + seq, seq, 1000L * seq, team, player, action, traj, scoredFor, null);
    }

    private LiveEventDto mineEventWithPoste(int seq, String key, ActionCategory category, Long playerId, VolleyPosition poste) {
        return new LiveEventDto("ev-" + seq, seq, 1000L * seq, Side.mine,
                new LivePlayerDto(playerId, 7, "Dupont", 4, poste),
                new LiveActionDto(key, key, category), null, category == ActionCategory.point ? Side.mine : null, null);
    }

    private MatchLiveSetEvent setEvent(int setNum, List<LiveEventDto> events) {
        return MatchLiveSetEvent.builder()
                .set(setNum).scoreTeam(4).scoreOpp(2).wonBy(Side.mine).events(events).build();
    }

    private MatchLiveSession sessionWith(String matchId, List<MatchLiveSetEvent> sets) {
        Match match = Match.builder().id(matchId).teamId(1L).home(true)
                .date(LocalDate.now()).mySets(2).oppSets(1).result(MatchResult.WON).build();
        MatchLiveSession sess = MatchLiveSession.builder()
                .teamName("Les Lynx").recordedAt(Instant.now())
                .setsWonMine(2).setsWonOpp(1).sets(sets).build();
        sess.setMatch(match);
        return sess;
    }

    // ── computeActions ────────────────────────────────────────────────────────

    @Test
    void should_countPointActions_when_mineTeamScores() {
        var events = List.of(
                event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1),
                event(2, Side.mine, "ace",       ActionCategory.point, "Ace",     Side.mine, 5L, 1, null, 5)
        );
        var stats = service.computeScopeStats(events);
        assertThat(stats.actions().points()).hasSize(2);
        assertThat(stats.actions().points()).extracting("key").containsExactlyInAnyOrder("attack_pt", "ace");
        assertThat(stats.actions().points()).extracting("count").containsExactlyInAnyOrder(1, 1);
    }

    @Test
    void should_countFaultActions_when_mineTeamFaults() {
        var events = List.of(
                event(1, Side.mine, "attack_fault", ActionCategory.fault, "Faute attaque", Side.opp, 3L, 4, null, null),
                event(2, Side.mine, "serve_fault",  ActionCategory.fault, "Faute service", Side.opp, 5L, 1, null, null)
        );
        var stats = service.computeScopeStats(events);
        assertThat(stats.actions().faults()).hasSize(2);
        assertThat(stats.actions().points()).isEmpty();
    }

    @Test
    void should_countNeutralActions_when_noScoring() {
        var events = List.of(
                event(1, Side.mine, "good_recv", ActionCategory.neutral, "Bonne réception", null, 3L, 6, null, null)
        );
        var stats = service.computeScopeStats(events);
        assertThat(stats.actions().neutral()).hasSize(1);
        assertThat(stats.actions().neutral().get(0).key()).isEqualTo("good_recv");
        assertThat(stats.actions().neutral().get(0).count()).isEqualTo(1);
    }

    @Test
    void should_aggregateSameAction_when_actionAppearsMultipleTimes() {
        var events = List.of(
                event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1),
                event(2, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 6)
        );
        var stats = service.computeScopeStats(events);
        assertThat(stats.actions().points()).hasSize(1);
        assertThat(stats.actions().points().get(0).count()).isEqualTo(2);
    }

    @Test
    void should_excludeOppTeamActions_from_scope() {
        var events = List.of(
                event(1, Side.opp, "attack_pt", ActionCategory.point, "Attaque", Side.opp, null, 4, 4, 1)
        );
        var stats = service.computeScopeStats(events);
        assertThat(stats.actions().points()).isEmpty();
    }

    // ── computeAcesByZone ──────────────────────────────────────────────────────

    @Test
    void should_countAcesByLandingZone_when_aceEventsExist() {
        var events = List.of(
                event(1, Side.mine, "ace", ActionCategory.point, "Ace", Side.mine, 5L, 1, null, 5),
                event(2, Side.mine, "ace", ActionCategory.point, "Ace", Side.mine, 5L, 1, null, 5),
                event(3, Side.mine, "ace", ActionCategory.point, "Ace", Side.mine, 11L, 1, null, 2)
        );
        var stats = service.computeScopeStats(events);
        assertThat(stats.acesByZone()).hasSize(2);
        var zone5 = stats.acesByZone().stream().filter(z -> z.zone() == 5).findFirst().orElseThrow();
        var zone2 = stats.acesByZone().stream().filter(z -> z.zone() == 2).findFirst().orElseThrow();
        assertThat(zone5.count()).isEqualTo(2);
        assertThat(zone2.count()).isEqualTo(1);
    }

    @Test
    void should_returnEmptyAcesByZone_when_noAceEvents() {
        var events = List.of(
                event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1)
        );
        assertThat(service.computeScopeStats(events).acesByZone()).isEmpty();
    }

    // ── computeAttacks ─────────────────────────────────────────────────────────

    @Test
    void should_groupAttacksByPositionAndZone_when_attackEventsExist() {
        var events = List.of(
                event(1, Side.mine, "attack_pt",    ActionCategory.point,   "Attaque",      Side.mine, 3L, 4, 4, 1),
                event(2, Side.mine, "attack_pt",    ActionCategory.point,   "Attaque",      Side.mine, 3L, 4, 4, 1),
                event(3, Side.mine, "attack_no_pt", ActionCategory.neutral, "Attaque(spt)", null,   3L, 4, 4, 6)
        );
        var stats = service.computeScopeStats(events);
        assertThat(stats.attacks()).hasSize(2);
        var hit = stats.attacks().stream()
                .filter(a -> "attack_pt".equals(a.result()) && a.to() == 1).findFirst().orElseThrow();
        assertThat(hit.count()).isEqualTo(2);
        assertThat(hit.playerPosition()).isEqualTo(4);
        assertThat(hit.from()).isEqualTo(4);
    }

    @Test
    void should_includeAttackFault_in_attacks_with_nullTrajectory() {
        var events = List.of(
                event(1, Side.mine, "attack_fault", ActionCategory.fault, "Faute attaque", Side.opp, 3L, 4, null, null)
        );
        var stats = service.computeScopeStats(events);
        assertThat(stats.attacks()).hasSize(1);
        assertThat(stats.attacks().get(0).result()).isEqualTo("attack_fault");
        assertThat(stats.attacks().get(0).from()).isNull();
        assertThat(stats.attacks().get(0).to()).isNull();
    }

    // ── buildTimeline ──────────────────────────────────────────────────────────

    @Test
    void should_buildTimeline_with_runningScore() {
        var events = List.of(
                event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1),
                event(2, Side.opp,  "attack_pt", ActionCategory.point, "Attaque", Side.opp,  null, 4, 4, 6)
        );
        var timeline = service.buildTimeline(events);
        assertThat(timeline).hasSize(2);
        assertThat(timeline.get(0).myScore()).isEqualTo(1);
        assertThat(timeline.get(0).oppScore()).isZero();
        assertThat(timeline.get(1).myScore()).isEqualTo(1);
        assertThat(timeline.get(1).oppScore()).isEqualTo(1);
    }

    @Test
    void should_setNullPlayerId_in_timeline_when_oppScores() {
        var events = List.of(
                event(1, Side.opp, "attack_pt", ActionCategory.point, "Attaque", Side.opp, null, 4, 4, 6)
        );
        assertThat(service.buildTimeline(events).get(0).playerId()).isNull();
    }

    // ── timeouts ───────────────────────────────────────────────────────────────

    @Test
    void should_placeTimeouts_after_points_played_with_score_at_call() {
        var events = List.of(
                LiveSnapshotFixtures.timeout(1, Side.mine),
                event(2, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1),
                event(3, Side.opp,  "attack_pt", ActionCategory.point, "Attaque", Side.opp,  null, 4, 4, 6),
                event(4, Side.opp,  "attack_pt", ActionCategory.point, "Attaque", Side.opp,  null, 4, 4, 6),
                LiveSnapshotFixtures.timeout(5, Side.mine),
                event(6, Side.mine, "good_recv", ActionCategory.neutral, "Bonne réception", null, 3L, 4, null, null),
                LiveSnapshotFixtures.timeout(7, Side.opp)
        );

        List<LiveTimeoutDto> timeouts = service.buildTimeouts(events);

        assertThat(timeouts).containsExactly(
                new LiveTimeoutDto("mine", 0, 0, 0, Instant.ofEpochMilli(1_001L)),
                new LiveTimeoutDto("mine", 3, 1, 2, Instant.ofEpochMilli(1_005L)),
                new LiveTimeoutDto("opp", 3, 1, 2, Instant.ofEpochMilli(1_007L)));
    }

    @Test
    void should_returnEmptyTimeouts_when_noTimeoutCalled() {
        var events = List.of(event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1));
        assertThat(service.buildTimeouts(events)).isEmpty();
        assertThat(service.buildTimeouts(List.of())).isEmpty();
    }

    @Test
    void should_keepTimeline_unchanged_when_timeoutsPresent() {
        var events = List.of(
                event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1),
                LiveSnapshotFixtures.timeout(2, Side.opp),
                event(3, Side.opp,  "attack_pt", ActionCategory.point, "Attaque", Side.opp,  null, 4, 4, 6)
        );
        assertThat(service.buildTimeline(events)).hasSize(2);
    }

    /**
     * CRIT-006 / PERF-002 (MV-005): rows written before validation may hold an action without category or key; the
     * analysis reads them (category missing → neutral, like the existing default) instead of failing with a 500.
     */
    @Test
    void should_count_as_neutral_and_not_fail_when_stored_action_has_no_category_or_key() {
        var events = List.of(
                event(1, Side.mine, "good_recv", null, "Bonne réception", null, 3L, 6, null, null),
                event(2, Side.mine, null, ActionCategory.point, "?", Side.mine, 3L, 4, 4, 1));

        var stats = service.computeScopeStats(events);

        assertThat(stats.actions().neutral()).extracting("key").containsExactly("good_recv");
        assertThat(stats.actions().points()).hasSize(1);
        assertThat(stats.attacks()).isEmpty();
    }

    @Test
    void should_excludeTimeouts_from_actionStats() {
        var events = List.of(
                event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1),
                LiveSnapshotFixtures.timeout(2, Side.mine)
        );
        var stats = service.computeScopeStats(events);
        assertThat(stats.actions().neutral()).isEmpty();
        assertThat(stats.actions().points()).extracting("key").containsExactly("attack_pt");
    }

    @Test
    void should_includeTimeouts_per_set_when_analysisRequested() {
        var events = List.of(
                event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1),
                LiveSnapshotFixtures.timeout(2, Side.opp)
        );
        var sess = sessionWith("m-to", List.of(setEvent(1, events)));
        when(liveSessionRepository.findByMatch_IdAndMatch_User("m-to", testUser)).thenReturn(Optional.of(sess));

        LiveMatchAnalysisResponse result = service.getMatchAnalysis("m-to");

        assertThat(result.sets().get(0).timeouts()).extracting(LiveTimeoutDto::team, LiveTimeoutDto::afterPoint)
                .containsExactly(tuple("opp", 1));
        assertThat(result.players()).hasSize(1);
    }

    // ── malus ──────────────────────────────────────────────────────────────────

    @Test
    void should_startTimeline_from_malus_score_without_malus_entry() {
        var events = List.of(
                LiveSnapshotFixtures.malus(1, Side.mine, 2),
                event(2, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1)
        );

        List<TimelineEntryDto> timeline = service.buildTimeline(events);

        assertThat(timeline).hasSize(1);
        assertThat(timeline.get(0).myScore()).isEqualTo(-1);
        assertThat(timeline.get(0).oppScore()).isZero();
    }

    @Test
    void should_deductMalus_in_timeline_when_events_are_not_in_sequence_order() {
        var events = List.of(
                event(2, Side.opp, "attack_pt", ActionCategory.point, "Attaque", Side.opp, null, 4, 4, 6),
                LiveSnapshotFixtures.malus(1, Side.opp, 1)
        );

        assertThat(service.buildTimeline(events).get(0).oppScore()).isZero();
    }

    @Test
    void should_scoreTimeout_with_malus_and_count_afterPoint_as_points_played() {
        var events = List.of(
                LiveSnapshotFixtures.malus(1, Side.mine, 2),
                event(2, Side.opp, "attack_pt", ActionCategory.point, "Attaque", Side.opp, null, 4, 4, 6),
                LiveSnapshotFixtures.timeout(3, Side.mine)
        );

        assertThat(service.buildTimeouts(events)).containsExactly(
                new LiveTimeoutDto("mine", 1, -2, 1, Instant.ofEpochMilli(1_003L)));
    }

    @Test
    void should_excludeMalus_from_team_and_set_actionStats() {
        var events = List.of(
                LiveSnapshotFixtures.malus(1, Side.mine, 2),
                event(2, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1)
        );
        var sess = sessionWith("m-malus", List.of(setEvent(1, events)));
        when(liveSessionRepository.findByMatch_IdAndMatch_User("m-malus", testUser)).thenReturn(Optional.of(sess));

        LiveMatchAnalysisResponse result = service.getMatchAnalysis("m-malus");

        assertThat(allActionKeys(result.globalStats())).containsExactly("attack_pt");
        assertThat(allActionKeys(result.sets().get(0).stats())).containsExactly("attack_pt");
        assertThat(result.players()).hasSize(1);
        assertThat(allActionKeys(result.players().get(0).matchStats())).containsExactly("attack_pt");
    }

    @Test
    void should_excludeMalus_from_player_actionStats_when_malus_carries_a_player() {
        var malusWithPlayer = new LiveEventDto("ev-1", 1, 1_000L, Side.mine,
                new LivePlayerDto(3L, 7, "Dupont", 4, null),
                new LiveActionDto("malus", "Malus", ActionCategory.malus), null, null, 2);
        var events = List.of(
                malusWithPlayer,
                event(2, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1)
        );
        var sess = sessionWith("m-malus-player", List.of(setEvent(1, events)));
        when(liveSessionRepository.findByMatch_IdAndMatch_User("m-malus-player", testUser)).thenReturn(Optional.of(sess));

        LiveMatchAnalysisResponse result = service.getMatchAnalysis("m-malus-player");

        assertThat(result.players()).hasSize(1);
        assertThat(allActionKeys(result.players().get(0).matchStats())).containsExactly("attack_pt");
        assertThat(allActionKeys(result.players().get(0).setStats().get(0).stats())).containsExactly("attack_pt");
    }

    @Test
    void should_exposeStartScore_with_both_malus_when_set_has_malus() {
        var events = List.of(
                LiveSnapshotFixtures.malus(1, Side.mine, 2),
                LiveSnapshotFixtures.malus(2, Side.opp, 1),
                event(3, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1)
        );
        var sess = sessionWith("m-start", List.of(setEvent(1, events)));
        when(liveSessionRepository.findByMatch_IdAndMatch_User("m-start", testUser)).thenReturn(Optional.of(sess));

        LiveMatchAnalysisResponse result = service.getMatchAnalysis("m-start");

        assertThat(result.sets().get(0).startScore()).isEqualTo(new LiveScoreDto(-2, -1));
        assertThat(result.sets().get(0).timeline().get(0).myScore()).isEqualTo(-1);
    }

    @Test
    void should_exposeZeroStartScore_when_set_has_no_malus_or_no_events() {
        var withEvents = setEvent(1, List.of(event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1)));
        var noEvents = setEvent(2, null);
        var sess = sessionWith("m-zero", List.of(withEvents, noEvents));
        when(liveSessionRepository.findByMatch_IdAndMatch_User("m-zero", testUser)).thenReturn(Optional.of(sess));

        LiveMatchAnalysisResponse result = service.getMatchAnalysis("m-zero");

        assertThat(result.sets()).extracting(s -> s.startScore())
                .containsExactly(new LiveScoreDto(0, 0), new LiveScoreDto(0, 0));
    }

    // ── characterization of timeline / timeouts (MV-002) ─────────────────────

    @Test
    void should_exposeFullTimelineAndTimeouts_when_orderedSetWithMalusTimeoutAndNeutral() {
        var events = List.of(
                LiveSnapshotFixtures.malus(1, Side.opp, 1),
                LiveSnapshotFixtures.attackPoint(2, 3L, 7, "Dupont"),
                LiveSnapshotFixtures.neutral(3, 4L, 1, "Martin"),
                LiveSnapshotFixtures.timeout(4, Side.opp),
                LiveSnapshotFixtures.opponentPoint(5, 12),
                LiveSnapshotFixtures.opponentFault(6, 9),
                LiveSnapshotFixtures.myFault(7, 8L, 2, "Leroy")
        );
        var sess = sessionWith("m-char", List.of(setEvent(1, events)));
        when(liveSessionRepository.findByMatch_IdAndMatch_User("m-char", testUser)).thenReturn(Optional.of(sess));

        var set = service.getMatchAnalysis("m-char").sets().get(0);

        assertThat(set.startScore()).isEqualTo(new LiveScoreDto(0, -1));
        assertThat(set.timeline()).containsExactly(
                new TimelineEntryDto(1, -1, 3L, "attack_pt", Instant.ofEpochMilli(1_002L)),
                new TimelineEntryDto(1, 0, null, "attack_pt", Instant.ofEpochMilli(1_005L)),
                new TimelineEntryDto(2, 0, null, "serve_fault", Instant.ofEpochMilli(1_006L)),
                new TimelineEntryDto(2, 1, 8L, "attack_fault", Instant.ofEpochMilli(1_007L)));
        assertThat(set.timeouts()).containsExactly(
                new LiveTimeoutDto("opp", 1, 1, -1, Instant.ofEpochMilli(1_004L)));
    }

    @Test
    void should_returnEmptyTimelineAndTimeouts_when_eventsNullOrEmpty() {
        assertThat(service.buildTimeline(null)).isEmpty();
        assertThat(service.buildTimeline(List.of())).isEmpty();
        assertThat(service.buildTimeouts(null)).isEmpty();
    }

    // ── replay order = sequence (MV-002) ─────────────────────────────────────

    @Test
    void should_buildTimeline_in_sequence_order_when_events_stored_unordered() {
        var events = List.of(
                LiveSnapshotFixtures.opponentPoint(3, 12),
                LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont"),
                LiveSnapshotFixtures.opponentFault(2, 9)
        );
        var sess = sessionWith("m-unordered", List.of(setEvent(1, events)));
        when(liveSessionRepository.findByMatch_IdAndMatch_User("m-unordered", testUser)).thenReturn(Optional.of(sess));

        List<TimelineEntryDto> timeline = service.getMatchAnalysis("m-unordered").sets().get(0).timeline();

        assertThat(timeline).containsExactly(
                new TimelineEntryDto(1, 0, 3L, "attack_pt", Instant.ofEpochMilli(1_001L)),
                new TimelineEntryDto(2, 0, null, "serve_fault", Instant.ofEpochMilli(1_002L)),
                new TimelineEntryDto(2, 1, null, "attack_pt", Instant.ofEpochMilli(1_003L)));
    }

    @Test
    void should_placeTimeout_by_sequence_when_events_stored_unordered() {
        var events = List.of(
                LiveSnapshotFixtures.opponentPoint(3, 12),
                LiveSnapshotFixtures.timeout(2, Side.opp),
                LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont")
        );
        var sess = sessionWith("m-unordered-to", List.of(setEvent(1, events)));
        when(liveSessionRepository.findByMatch_IdAndMatch_User("m-unordered-to", testUser)).thenReturn(Optional.of(sess));

        List<LiveTimeoutDto> timeouts = service.getMatchAnalysis("m-unordered-to").sets().get(0).timeouts();

        assertThat(timeouts).containsExactly(new LiveTimeoutDto("opp", 1, 1, 0, Instant.ofEpochMilli(1_002L)));
    }

    @Test
    void should_replay_null_sequence_events_last_when_legacy_events() {
        var legacyTimeout = new LiveEventDto("legacy-to", null, 900L, Side.mine, null,
                new LiveActionDto("timeout", "Temps mort", ActionCategory.neutral), null, null, null);
        var legacyPoint = new LiveEventDto("legacy-pt", null, 901L, Side.opp, null,
                new LiveActionDto("attack_pt", "Attaque", ActionCategory.point), null, Side.opp, null);
        var events = List.of(
                legacyTimeout,
                legacyPoint,
                LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont")
        );

        assertThat(service.buildTimeline(events)).extracting(TimelineEntryDto::myScore, TimelineEntryDto::oppScore)
                .containsExactly(tuple(1, 0), tuple(1, 1));
        assertThat(service.buildTimeouts(events)).containsExactly(
                new LiveTimeoutDto("mine", 1, 1, 0, Instant.ofEpochMilli(900L)));
    }

    @Test
    void should_align_timeline_and_timeouts_when_unvalidated_timeout_carries_scoredFor() {
        // Pre-MV-001 matches were stored without validation: a timeout carrying scoredFor is still not a point.
        var timeoutWithScoredFor = new LiveEventDto("legacy-to", 2, 1_002L, Side.mine, null,
                new LiveActionDto("timeout", "Temps mort", ActionCategory.neutral), null, Side.mine, null);
        var events = List.of(
                LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont"),
                timeoutWithScoredFor,
                LiveSnapshotFixtures.opponentPoint(3, 12)
        );
        var sess = sessionWith("m-legacy-to", List.of(setEvent(1, events)));
        when(liveSessionRepository.findByMatch_IdAndMatch_User("m-legacy-to", testUser)).thenReturn(Optional.of(sess));

        var set = service.getMatchAnalysis("m-legacy-to").sets().get(0);

        assertThat(set.timeline()).extracting(TimelineEntryDto::myScore, TimelineEntryDto::oppScore)
                .containsExactly(tuple(1, 0), tuple(1, 1));
        assertThat(set.timeouts()).containsExactly(new LiveTimeoutDto("mine", 1, 1, 0, Instant.ofEpochMilli(1_002L)));
    }

    @Test
    void should_keep_stored_relative_order_when_events_share_a_sequence() {
        var events = List.of(
                LiveSnapshotFixtures.opponentPoint(1, 12),
                LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont")
        );

        assertThat(service.buildTimeline(events)).extracting(TimelineEntryDto::myScore, TimelineEntryDto::oppScore)
                .containsExactly(tuple(0, 1), tuple(1, 1));
    }

    private static List<String> allActionKeys(LiveScopeStatsDto stats) {
        List<String> keys = new ArrayList<>();
        stats.actions().points().forEach(a -> keys.add(a.key()));
        stats.actions().faults().forEach(a -> keys.add(a.key()));
        stats.actions().neutral().forEach(a -> keys.add(a.key()));
        return keys;
    }

    // ── computePlayerAnalysis ──────────────────────────────────────────────────

    @Test
    void should_excludeOpponentPlayers_from_playerList() {
        var se = setEvent(1, List.of(
                event(1, Side.opp, "attack_pt", ActionCategory.point, "Attaque", Side.opp, null, 4, 4, 6)
        ));
        assertThat(service.computePlayerAnalysis(List.of(se))).isEmpty();
    }

    @Test
    void should_aggregatePlayerScopeStats_across_sets() {
        var se1 = setEvent(1, List.of(
                event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1)
        ));
        var se2 = setEvent(2, List.of(
                event(1, Side.mine, "ace", ActionCategory.point, "Ace", Side.mine, 3L, 1, null, 5)
        ));
        var players = service.computePlayerAnalysis(List.of(se1, se2));
        assertThat(players).hasSize(1);
        assertThat(players.get(0).matchStats().actions().points()).hasSize(2); // attack_pt + ace
        assertThat(players.get(0).setStats()).hasSize(2);
    }

    @Test
    void should_includePoste_per_set_when_eventsCarryPoste() {
        var se1 = setEvent(1, List.of(mineEventWithPoste(1, "attack_pt", ActionCategory.point, 3L, VolleyPosition.R4)));
        var se2 = setEvent(2, List.of(mineEventWithPoste(1, "ace", ActionCategory.point, 3L, VolleyPosition.Passeur)));

        var players = service.computePlayerAnalysis(List.of(se1, se2));
        assertThat(players).hasSize(1);
        var setStats = players.get(0).setStats();
        assertThat(setStats).hasSize(2);
        assertThat(setStats.get(0).poste()).isEqualTo("R4");
        assertThat(setStats.get(1).poste()).isEqualTo("Passeur");
    }

    @Test
    void should_returnNullPoste_when_eventsHaveNoPoste() {
        var se = setEvent(1, List.of(event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1)));

        var players = service.computePlayerAnalysis(List.of(se));

        assertThat(players.get(0).setStats().get(0).poste()).isNull();
    }

    /**
     * CA-12 (MV-005): a timeout stored with a player (before the write path rejected it) is a team event: neither
     * a player of its own (77) nor a set played by player 3 (set 2).
     */
    @Test
    void should_ignore_player_of_timeout_when_computing_player_analysis() {
        var se1 = setEvent(1, List.of(
                event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1),
                timeoutCarrying(2, 77L)));
        var se2 = setEvent(2, List.of(timeoutCarrying(1, 3L)));

        var players = service.computePlayerAnalysis(List.of(se1, se2));

        assertThat(players).extracting(LivePlayerAnalysisDto::playerId).containsExactly(3L);
        assertThat(players.get(0).setStats()).extracting(LivePlayerSetAnalysisDto::setNumber).containsExactly(1);
        assertThat(allActionKeys(players.get(0).matchStats())).containsExactly("attack_pt");
    }

    private static LiveEventDto timeoutCarrying(int seq, Long playerId) {
        return new LiveEventDto("ev-to-" + seq, seq, 1000L * seq, Side.mine,
                new LivePlayerDto(playerId, 9, "Fantome", 2, VolleyPosition.Central),
                new LiveActionDto("timeout", "Temps mort", ActionCategory.neutral), null, null, null);
    }

    // ── getMatchAnalysis ───────────────────────────────────────────────────────

    @Test
    void should_throw404_when_matchNotFound() {
        when(liveSessionRepository.findByMatch_IdAndMatch_User("x", testUser)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getMatchAnalysis("x"))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void should_returnFullAnalysis_when_matchExists() {
        var events = List.of(
                event(1, Side.mine, "attack_pt", ActionCategory.point, "Attaque", Side.mine, 3L, 4, 4, 1),
                event(2, Side.mine, "ace",       ActionCategory.point, "Ace",     Side.mine, 5L, 1, null, 5)
        );
        var sess = sessionWith("m-01", List.of(setEvent(1, events)));
        when(liveSessionRepository.findByMatch_IdAndMatch_User("m-01", testUser))
                .thenReturn(Optional.of(sess));

        LiveMatchAnalysisResponse result = service.getMatchAnalysis("m-01");

        assertThat(result.matchId()).isEqualTo("m-01");
        assertThat(result.globalStats().actions().points()).hasSize(2);
        assertThat(result.sets()).hasSize(1);
        assertThat(result.sets().get(0).timeline()).hasSize(2);
        assertThat(result.players()).hasSize(2);
    }
}
