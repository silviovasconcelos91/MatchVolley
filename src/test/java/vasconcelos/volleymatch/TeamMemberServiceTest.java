package vasconcelos.volleymatch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import vasconcelos.volleymatch.dto.team.AddTeamMemberRequest;
import vasconcelos.volleymatch.dto.team.TeamMemberDto;
import vasconcelos.volleymatch.exception.BadRequestException;
import vasconcelos.volleymatch.exception.ConflictException;
import vasconcelos.volleymatch.exception.ForbiddenException;
import vasconcelos.volleymatch.mapper.TeamMapper;
import vasconcelos.volleymatch.model.team.Team;
import vasconcelos.volleymatch.model.team.TeamAccess;
import vasconcelos.volleymatch.model.team.TeamMember;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.AppUserRepository;
import vasconcelos.volleymatch.repository.TeamMemberRepository;
import vasconcelos.volleymatch.service.AuthService;
import vasconcelos.volleymatch.service.LiveSessionService;
import vasconcelos.volleymatch.service.TeamAccessService;
import vasconcelos.volleymatch.service.TeamAccessService.AccessibleTeam;
import vasconcelos.volleymatch.service.TeamMemberService;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TeamMemberServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-05T19:00:00Z");

    private final TeamMemberRepository memberRepository = mock(TeamMemberRepository.class);
    private final AppUserRepository userRepository = mock(AppUserRepository.class);
    private final TeamAccessService teamAccessService = mock(TeamAccessService.class);
    private final LiveSessionService liveSessionService = mock(LiveSessionService.class);
    private final AuthService authService = mock(AuthService.class);
    private final TeamMemberService service = new TeamMemberService(memberRepository, userRepository,
            teamAccessService, liveSessionService, authService, Mappers.getMapper(TeamMapper.class),
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final AppUser owner = user("owner");
    private final AppUser coach = user("coach");
    private final Team team = Team.builder().id(42L).user(owner).build();

    private static AppUser user(String pseudo) {
        return AppUser.builder().id(UUID.randomUUID()).pseudo(pseudo).build();
    }

    @BeforeEach
    void setUp() {
        when(authService.getCurrentUser()).thenReturn(owner);
        when(teamAccessService.requireOwnedTeam(42L, owner)).thenReturn(team);
        when(userRepository.findByPseudo("coach")).thenReturn(Optional.of(coach));
        when(userRepository.findByPseudo("owner")).thenReturn(Optional.of(owner));
        when(memberRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
    }

    private TeamMemberDto add(String pseudo) {
        return service.addMember(42L, new AddTeamMemberRequest(pseudo));
    }

    @Test
    void should_ignore_spaces_around_pseudo_when_adding_member() {
        assertThat(add("  coach ")).isEqualTo(new TeamMemberDto(coach.getId(), "coach", NOW));
    }

    @Test
    void should_prefer_account_without_spaces_when_both_exist() {
        when(userRepository.findByPseudo("coach ")).thenReturn(Optional.of(user("coach ")));

        assertThat(add("coach ").userId()).isEqualTo(coach.getId());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void should_reject_when_pseudo_is_missing(String pseudo) {
        assertThatThrownBy(() -> add(pseudo)).isInstanceOf(BadRequestException.class);
        verifyNoInteractions(memberRepository);
    }

    @Test
    void should_reject_when_pseudo_is_unknown_owner_or_already_member() {
        assertThatThrownBy(() -> add("nobody")).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> add("owner")).isInstanceOf(ConflictException.class);
        when(memberRepository.existsByTeamAndOwnerAndUser(42L, owner, coach)).thenReturn(true);
        assertThatThrownBy(() -> add("coach")).isInstanceOf(ConflictException.class);
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void should_throw_conflict_when_unique_constraint_rejects_simultaneous_addition() {
        when(memberRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThatThrownBy(() -> add("coach")).isInstanceOf(ConflictException.class);
    }

    @Test
    void should_lock_membership_then_revoke_sessions_then_delete_when_member_is_removed() {
        TeamMember membership = membershipOf(coach);

        service.removeMember(42L, coach.getId());

        InOrder order = inOrder(memberRepository, liveSessionService);
        order.verify(memberRepository).findForUpdate(42L, coach.getId());
        order.verify(liveSessionService).revokeSessionsOf(42L, coach.getId());
        order.verify(memberRepository).delete(membership);
    }

    @Test
    void should_remove_nothing_when_removal_is_refused() {
        membershipOf(coach);
        doThrow(new ForbiddenException("refused"))
                .when(teamAccessService).requireCanRemoveMember(42L, coach.getId(), owner);

        assertThatThrownBy(() -> service.removeMember(42L, coach.getId())).isInstanceOf(ForbiddenException.class);
        verify(memberRepository, never()).delete(any());
        verifyNoInteractions(liveSessionService);
    }

    @Test
    void should_end_own_membership_when_member_leaves() {
        when(authService.getCurrentUser()).thenReturn(coach);
        when(teamAccessService.requireTeam(42L, coach)).thenReturn(new AccessibleTeam(team, TeamAccess.MEMBER));
        TeamMember membership = membershipOf(coach);

        service.leaveTeam(42L);

        verify(liveSessionService).revokeSessionsOf(42L, coach.getId());
        verify(memberRepository).delete(membership);
    }

    @Test
    void should_throw_conflict_when_owner_leaves() {
        when(teamAccessService.requireTeam(42L, owner)).thenReturn(new AccessibleTeam(team, TeamAccess.OWNER));

        assertThatThrownBy(() -> service.leaveTeam(42L)).isInstanceOf(ConflictException.class);
        verify(memberRepository, never()).delete(any());
    }

    private TeamMember membershipOf(AppUser user) {
        TeamMember membership = TeamMember.builder().team(team).user(user).joinedAt(NOW).build();
        when(memberRepository.findForUpdate(42L, user.getId())).thenReturn(Optional.of(membership));
        return membership;
    }
}
