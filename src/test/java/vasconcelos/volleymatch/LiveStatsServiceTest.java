package vasconcelos.volleymatch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;
import vasconcelos.volleymatch.dto.live.LiveStatsResponse;
import vasconcelos.volleymatch.dto.live.LiveStatsSavedResponse;
import vasconcelos.volleymatch.dto.live.SetsWonDto;
import vasconcelos.volleymatch.exception.ConflictException;
import vasconcelos.volleymatch.exception.BadRequestException;
import vasconcelos.volleymatch.exception.ForbiddenException;
import vasconcelos.volleymatch.mapper.LiveStatsMapper;
import vasconcelos.volleymatch.model.match.Match;
import vasconcelos.volleymatch.model.match.MatchLiveSession;
import vasconcelos.volleymatch.model.match.MatchResult;
import vasconcelos.volleymatch.model.match.Side;
import vasconcelos.volleymatch.model.team.Team;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.MatchLiveSessionRepository;
import vasconcelos.volleymatch.repository.MatchRepository;
import vasconcelos.volleymatch.service.AuthService;
import vasconcelos.volleymatch.service.LiveSessionService;
import vasconcelos.volleymatch.service.LiveStatsPayloadValidator;
import vasconcelos.volleymatch.service.LiveStatsService;
import vasconcelos.volleymatch.service.TeamAccessService;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LiveStatsServiceTest {

    @Mock
    private MatchRepository matchRepository;

    @Mock
    private MatchLiveSessionRepository liveSessionRepository;

    @Mock
    private TeamAccessService teamAccessService;

    @Mock
    private LiveStatsMapper liveStatsMapper;

    @Mock
    private AuthService authService;

    @Mock
    private LiveSessionService liveSessionService;

    @Spy
    private LiveStatsPayloadValidator payloadValidator = new LiveStatsPayloadValidator();

    @InjectMocks
    private LiveStatsService liveStatsService;

    private AppUser testUser;
    private AppUser teamOwner;

    @BeforeEach
    void setUp() {
        testUser = AppUser.builder()
                .email("test@test.com").pseudo("test").password("hashed").build();
        when(authService.getCurrentUser()).thenReturn(testUser);
        teamOwner = AppUser.builder().email("owner@test.com").pseudo("owner").password("hashed").build();
        when(teamAccessService.findTeamForRecording(42L, testUser))
                .thenReturn(Optional.of(Team.builder().id(42L).user(teamOwner).build()));
    }

    @Test
    void should_create_match_and_session_when_payload_is_valid() {
        LiveStatsRequest request = buildRequest("match-live-01", 2, 1);
        Match match = buildMatch("match-live-01", 2, 1, MatchResult.WON);
        MatchLiveSession session = MatchLiveSession.builder()
                .teamName("Les Lynx").recordedAt(Instant.now())
                .setsWonMine(2).setsWonOpp(1).build();

        when(matchRepository.existsById("match-live-01")).thenReturn(false);
        when(liveStatsMapper.toMatchEntity(request)).thenReturn(match);
        when(matchRepository.save(match)).thenReturn(match);
        when(liveStatsMapper.toSessionEntity(request)).thenReturn(session);
        when(liveSessionRepository.save(session)).thenReturn(session);

        LiveStatsSavedResponse response = liveStatsService.saveLiveStats(request);

        assertThat(response.matchId()).isEqualTo("match-live-01");
        verify(matchRepository).save(match);
        assertThat(match.getUser()).as("the match belongs to the owner of the team").isSameAs(teamOwner);
        assertThat(match.getRecordedBy()).isSameAs(testUser);
        verify(liveSessionRepository).save(session);
    }

    @Test
    void should_reject_and_persist_nothing_when_payload_is_invalid() {
        LiveStatsRequest base = buildRequest("match-invalid", 0, 0);
        LiveStatsRequest request = new LiveStatsRequest(base.matchId(), base.teamId(), base.teamName(), base.title(),
                base.venue(), base.recordedAt(), base.setsWon(),
                List.of(LiveSnapshotFixtures.set(1, null, List.of(LiveSnapshotFixtures.malus(1, Side.mine, 3)))));

        assertThatThrownBy(() -> liveStatsService.saveLiveStats(request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("malusAmount");
        verify(matchRepository, never()).save(any());
        verify(liveSessionRepository, never()).save(any());
        verify(liveSessionService, never()).attachMatch(any(), any(), any());
    }

    @Test
    void should_throw_409_when_match_id_already_exists() {
        LiveStatsRequest request = buildRequest("match-dup", 2, 1);
        when(matchRepository.existsById("match-dup")).thenReturn(true);

        assertThatThrownBy(() -> liveStatsService.saveLiveStats(request))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("match-dup");
    }

    @Test
    void should_throw_404_and_persist_nothing_when_team_is_not_accessible() {
        LiveStatsRequest request = buildRequest("match-foreign", 2, 1);
        when(teamAccessService.findTeamForRecording(42L, testUser)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> liveStatsService.saveLiveStats(request))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessage("Team not found: 42");
        verify(matchRepository, never()).save(any());
    }

    @Test
    void should_delete_match_with_or_without_live_stats_when_user_owns_it() {
        Match match = buildMatch("match-del", 2, 1, MatchResult.WON);
        MatchLiveSession session = MatchLiveSession.builder().match(match).build();
        when(teamAccessService.requireOwnedMatchForUpdate("match-del", testUser)).thenReturn(match);
        when(liveSessionRepository.findByMatchId("match-del")).thenReturn(Optional.of(session), Optional.empty());

        liveStatsService.deleteMatch("match-del");
        liveStatsService.deleteMatch("match-del");

        verify(liveSessionRepository, times(1)).delete(session);
        verify(matchRepository, times(2)).delete(match);
    }

    @Test
    void should_delete_nothing_when_user_does_not_own_match() {
        when(teamAccessService.requireOwnedMatchForUpdate("match-del", testUser))
                .thenThrow(new ForbiddenException("Only the owner of the team can delete a match"));

        assertThatThrownBy(() -> liveStatsService.deleteMatch("match-del")).isInstanceOf(ForbiddenException.class);
        verify(liveSessionRepository, never()).delete(any());
        verify(matchRepository, never()).delete(any());
    }

    @Test
    void should_return_reconstructed_payload_when_match_exists() {
        LiveStatsResponse expected = new LiveStatsResponse(
                "match-live-02", 42L, "Les Lynx", "VSL vs Grenoble", "home",
                Instant.now(), new SetsWonDto(2, 0), List.of());
        MatchLiveSession session = MatchLiveSession.builder()
                .teamName("Les Lynx").recordedAt(Instant.now())
                .setsWonMine(2).setsWonOpp(0).build();

        when(teamAccessService.requireLiveStats("match-live-02", testUser)).thenReturn(session);
        when(liveStatsMapper.toResponse(session)).thenReturn(expected);

        LiveStatsResponse result = liveStatsService.getLiveStats("match-live-02");

        assertThat(result.matchId()).isEqualTo("match-live-02");
        assertThat(result.teamName()).isEqualTo("Les Lynx");
    }

    @Test
    void should_throw_404_when_match_not_found() {
        when(teamAccessService.requireLiveStats("unknown", testUser))
                .thenThrow(new NoSuchElementException("Match not found: unknown"));

        assertThatThrownBy(() -> liveStatsService.getLiveStats("unknown"))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("unknown");
    }

    @Test
    void should_attach_live_session_when_liveSessionId_present() {
        UUID liveSessionId = UUID.randomUUID();
        LiveStatsRequest base = buildRequest("match-live-attach", 2, 1);
        LiveStatsRequest request = new LiveStatsRequest(base.matchId(), base.teamId(), base.teamName(), base.title(),
                base.venue(), base.recordedAt(), base.setsWon(), base.sets(), liveSessionId);
        Match match = buildMatch("match-live-attach", 2, 1, MatchResult.WON);
        when(matchRepository.existsById("match-live-attach")).thenReturn(false);
        when(liveStatsMapper.toMatchEntity(request)).thenReturn(match);
        when(liveStatsMapper.toSessionEntity(request)).thenReturn(MatchLiveSession.builder().build());

        liveStatsService.saveLiveStats(request);

        verify(liveSessionService).attachMatch(liveSessionId, "match-live-attach", testUser);
    }

    @Test
    void should_not_touch_live_sessions_when_liveSessionId_absent() {
        LiveStatsRequest request = buildRequest("match-live-noattach", 2, 1);
        when(matchRepository.existsById("match-live-noattach")).thenReturn(false);
        when(liveStatsMapper.toMatchEntity(request)).thenReturn(buildMatch("match-live-noattach", 2, 1, MatchResult.WON));
        when(liveStatsMapper.toSessionEntity(request)).thenReturn(MatchLiveSession.builder().build());

        liveStatsService.saveLiveStats(request);

        verify(liveSessionService, never()).attachMatch(any(), any(), any());
    }

    private LiveStatsRequest buildRequest(String matchId, int mine, int opp) {
        return new LiveStatsRequest(
                matchId, 42L, "Les Lynx", "VSL vs Grenoble", "home",
                Instant.now(), new SetsWonDto(mine, opp), List.of());
    }

    private Match buildMatch(String id, int mySets, int oppSets, MatchResult result) {
        return Match.builder()
                .id(id).teamId(42L).home(true)
                .date(LocalDate.now()).mySets(mySets).oppSets(oppSets).result(result)
                .build();
    }
}
