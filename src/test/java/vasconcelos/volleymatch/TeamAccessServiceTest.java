package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import vasconcelos.volleymatch.exception.ForbiddenException;
import vasconcelos.volleymatch.model.match.Match;
import vasconcelos.volleymatch.model.match.MatchLiveSession;
import vasconcelos.volleymatch.model.team.Team;
import vasconcelos.volleymatch.model.team.TeamAccess;
import vasconcelos.volleymatch.model.team.TeamMember;
import vasconcelos.volleymatch.model.team.TeamRole;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.MatchLiveSessionRepository;
import vasconcelos.volleymatch.repository.MatchRepository;
import vasconcelos.volleymatch.repository.PlayerRepository;
import vasconcelos.volleymatch.repository.TeamMemberRepository;
import vasconcelos.volleymatch.repository.TeamRepository;
import vasconcelos.volleymatch.service.TeamAccessService;
import vasconcelos.volleymatch.service.TeamAccessService.AccessibleTeam;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TeamAccessServiceTest {

    private final TeamRepository teamRepository = mock(TeamRepository.class);
    private final TeamMemberRepository memberRepository = mock(TeamMemberRepository.class);
    private final MatchRepository matchRepository = mock(MatchRepository.class);
    private final MatchLiveSessionRepository liveStatsRepository = mock(MatchLiveSessionRepository.class);
    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final TeamAccessService service =
            new TeamAccessService(teamRepository, memberRepository, matchRepository, liveStatsRepository,
                    playerRepository);

    private final AppUser owner = user("owner");
    private final AppUser member = user("member");
    private final AppUser viewer = user("viewer");
    private final AppUser stranger = user("stranger");
    private final Team team = Team.builder().id(42L).user(owner).build();

    TeamAccessServiceTest() {
        when(teamRepository.findById(42L)).thenReturn(Optional.of(team));
        when(memberRepository.findRole(42L, owner, member)).thenReturn(Optional.of(TeamRole.RECORDER));
        when(memberRepository.findRole(42L, owner, viewer)).thenReturn(Optional.of(TeamRole.VIEWER));
        when(memberRepository.findForShare(42L, member.getId())).thenReturn(Optional.of(membership(TeamRole.RECORDER)));
        when(memberRepository.findForShare(42L, viewer.getId())).thenReturn(Optional.of(membership(TeamRole.VIEWER)));
    }

    private static AppUser user(String pseudo) {
        return AppUser.builder().id(UUID.randomUUID()).pseudo(pseudo).build();
    }

    private TeamMember membership(TeamRole role) {
        return TeamMember.builder().team(team).role(role).build();
    }

    @Test
    void should_give_access_to_owner_and_member_only_when_team_is_required() {
        assertThat(service.requireTeam(42L, owner)).isEqualTo(new AccessibleTeam(team, TeamAccess.OWNER));
        assertThat(service.requireTeam(42L, member)).isEqualTo(new AccessibleTeam(team, TeamAccess.RECORDER));
        assertThat(service.requireTeam(42L, viewer)).isEqualTo(new AccessibleTeam(team, TeamAccess.VIEWER));
        assertThatThrownBy(() -> service.requireTeam(42L, stranger))
                .isInstanceOf(NoSuchElementException.class).hasMessage("Team not found: 42");
        assertThatThrownBy(() -> service.requireTeam(7L, owner)).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void should_refuse_member_and_hide_team_from_stranger_when_owner_is_required() {
        assertThat(service.requireOwnedTeam(42L, owner)).isSameAs(team);
        assertThatThrownBy(() -> service.requireOwnedTeam(42L, member)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.requireOwnedTeam(42L, stranger)).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void should_compute_access_without_query_per_team_when_listing_teams() {
        Team own = Team.builder().id(1L).user(member).build();
        when(teamRepository.findAllByUserOrderById(member)).thenReturn(List.of(own));
        when(memberRepository.findAllByUser(member)).thenReturn(List.of(membership(TeamRole.VIEWER)));

        assertThat(service.findTeams(member)).containsExactly(
                new AccessibleTeam(own, TeamAccess.OWNER), new AccessibleTeam(team, TeamAccess.VIEWER));
        verify(memberRepository, never()).findRole(any(), any(), any());
    }

    @Test
    void should_lock_membership_when_member_records_a_match() {
        assertThat(service.findTeamForRecording(42L, member)).contains(team);
        verify(memberRepository).findForShare(42L, member.getId());
        assertThat(service.findTeamForRecording(42L, owner)).contains(team);
        verify(memberRepository, never()).findForShare(42L, owner.getId());
        assertThat(service.findTeamForRecording(42L, stranger)).isEmpty();
    }

    @Test
    void should_refuse_viewer_only_when_match_is_recorded_or_session_driven() {
        assertThatThrownBy(() -> service.findTeamForRecording(42L, viewer)).isInstanceOf(ForbiddenException.class);

        assertThat(service.canRecord(team, owner)).isTrue();
        assertThat(service.canRecord(team, member)).isTrue();
        assertThat(service.canRecord(team, viewer)).isFalse();
        assertThat(service.canRecord(team, stranger)).isFalse();
        assertThat(service.canRecord(TeamRole.RECORDER)).isTrue();
        assertThat(service.canRecord(TeamRole.VIEWER)).isFalse();
    }

    @Test
    void should_let_only_owner_delete_match_when_match_is_required_for_update() {
        Match match = Match.builder().id("m").teamId(42L).user(owner).recordedBy(member).build();
        when(matchRepository.findByIdForUpdate("m")).thenReturn(Optional.of(match));

        assertThat(service.requireOwnedMatchForUpdate("m", owner)).isSameAs(match);
        assertThatThrownBy(() -> service.requireOwnedMatchForUpdate("m", member))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.requireOwnedMatchForUpdate("m", stranger))
                .isInstanceOf(NoSuchElementException.class).hasMessage("Match not found: m");
    }

    /** The author of a match gets no right from it: access comes from the membership only. */
    @Test
    void should_hide_live_stats_when_author_is_no_longer_a_member() {
        Match match = Match.builder().id("m").teamId(42L).user(owner).recordedBy(stranger).build();
        MatchLiveSession session = MatchLiveSession.builder().match(match).build();
        when(liveStatsRepository.findByMatchId("m")).thenReturn(Optional.of(session));

        assertThat(service.requireLiveStats("m", owner)).isSameAs(session);
        assertThat(service.requireLiveStats("m", member)).isSameAs(session);
        assertThatThrownBy(() -> service.requireLiveStats("m", stranger))
                .isInstanceOf(NoSuchElementException.class).hasMessage("Match not found: m");
    }

    @Test
    void should_read_stats_of_own_players_when_owner_and_of_team_players_when_member() {
        when(playerRepository.existsByIdAndUser(7L, owner)).thenReturn(true);
        when(playerRepository.existsByIdAndUser(8L, member)).thenReturn(true);
        when(playerRepository.existsByIdAndTeams_Id(9L, 42L)).thenReturn(true);
        AccessibleTeam asOwner = new AccessibleTeam(team, TeamAccess.OWNER);
        AccessibleTeam asMember = new AccessibleTeam(team, TeamAccess.VIEWER);

        assertThat(service.canReadPlayerStats(7L, asOwner, owner)).isTrue();
        assertThat(service.canReadPlayerStats(8L, asOwner, owner)).isFalse();
        assertThat(service.canReadPlayerStats(9L, asMember, member)).isTrue();
        assertThat(service.canReadPlayerStats(8L, asMember, member)).as("own player, not in the team").isFalse();
    }

    @Test
    void should_let_owner_remove_anyone_and_member_only_themselves() {
        assertThatCode(() -> service.requireCanRemoveMember(42L, member.getId(), owner)).doesNotThrowAnyException();
        assertThatCode(() -> service.requireCanRemoveMember(42L, member.getId(), member)).doesNotThrowAnyException();
        assertThatThrownBy(() -> service.requireCanRemoveMember(42L, stranger.getId(), member))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.requireCanRemoveMember(42L, stranger.getId(), stranger))
                .isInstanceOf(NoSuchElementException.class);
    }
}
