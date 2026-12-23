package vasconcelos.volleymatch.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vasconcelos.volleymatch.dto.team.AddTeamMemberRequest;
import vasconcelos.volleymatch.dto.team.TeamMemberDto;
import vasconcelos.volleymatch.dto.team.UpdateTeamMemberRequest;
import vasconcelos.volleymatch.exception.ConflictException;
import vasconcelos.volleymatch.mapper.TeamMapper;
import vasconcelos.volleymatch.model.team.Team;
import vasconcelos.volleymatch.model.team.TeamAccess;
import vasconcelos.volleymatch.model.team.TeamMember;
import vasconcelos.volleymatch.model.team.TeamRole;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.AppUserRepository;
import vasconcelos.volleymatch.repository.TeamMemberRepository;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/** Accounts a team is shared with. */
@Service
@RequiredArgsConstructor
@Transactional
public class TeamMemberService {

    private final TeamMemberRepository teamMemberRepository;
    private final AppUserRepository appUserRepository;
    private final TeamAccessService teamAccessService;
    private final LiveSessionService liveSessionService;
    private final AuthService authService;
    private final TeamMapper teamMapper;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<TeamMemberDto> getMembers(Long teamId) {
        teamAccessService.requireOwnedTeam(teamId, authService.getCurrentUser());
        return teamMemberRepository.findAllByTeam(teamId).stream()
                .map(teamMapper::toMemberDto)
                .toList();
    }

    public TeamMemberDto addMember(Long teamId, AddTeamMemberRequest request) {
        String pseudo = request.pseudo() == null ? null : request.pseudo().strip();
        RequestChecks.requireText(pseudo, "pseudo", AuthService.MAX_PSEUDO_LENGTH);
        AppUser owner = authService.getCurrentUser();
        Team team = teamAccessService.requireOwnedTeam(teamId, owner);
        AppUser added = appUserRepository.findByPseudo(pseudo)
                // Older accounts may have spaces around their pseudo: found only when typed exactly.
                .or(() -> appUserRepository.findByPseudo(request.pseudo()))
                .orElseThrow(() -> new NoSuchElementException("User not found: " + pseudo));
        if (added.getId().equals(owner.getId())) {
            throw new ConflictException("The owner already has access to the team");
        }
        if (teamMemberRepository.findRole(teamId, owner, added).isPresent()) {
            throw alreadyMember(pseudo);
        }
        TeamMember member = TeamMember.builder()
                .team(team)
                .user(added)
                .joinedAt(clock.instant().truncatedTo(ChronoUnit.MILLIS))
                .role(request.role() == null ? TeamRole.VIEWER : request.role())
                .build();
        try {
            return teamMapper.toMemberDto(teamMemberRepository.saveAndFlush(member));
        } catch (DataIntegrityViolationException e) {
            // Same pseudo added at the same time: the unique constraint kept the first one.
            throw alreadyMember(pseudo);
        }
    }

    /**
     * The membership is locked first, as in {@link #endMembership}: a match or a live session being recorded by the
     * member is committed before the change, or refused after it.
     */
    public TeamMemberDto changeRole(Long teamId, UUID userId, UpdateTeamMemberRequest request) {
        TeamRole role = request.role();
        RequestChecks.require(role, "role");
        teamAccessService.requireOwnedTeam(teamId, authService.getCurrentUser());
        TeamMember member = lockMember(teamId, userId);
        if (member.getRole() != role) {
            member.setRole(role);
            if (!teamAccessService.canRecord(role)) {
                liveSessionService.revokeSessionsOf(teamId, userId);
            }
        }
        return teamMapper.toMemberDto(member);
    }

    /** The owner removes a member. A member may also name themselves, which is the same as leaving. */
    public void removeMember(Long teamId, UUID userId) {
        teamAccessService.requireCanRemoveMember(teamId, userId, authService.getCurrentUser());
        endMembership(teamId, userId);
    }

    public void leaveTeam(Long teamId) {
        AppUser user = authService.getCurrentUser();
        if (teamAccessService.requireTeam(teamId, user).access() == TeamAccess.OWNER) {
            throw new ConflictException("The owner cannot leave the team");
        }
        endMembership(teamId, user.getId());
    }

    /**
     * The membership is locked before its live sessions are read: a session being created by the member is committed
     * first and ended here, or refused.
     */
    private void endMembership(Long teamId, UUID userId) {
        TeamMember member = lockMember(teamId, userId);
        liveSessionService.revokeSessionsOf(teamId, userId);
        teamMemberRepository.delete(member);
    }

    private TeamMember lockMember(Long teamId, UUID userId) {
        return teamMemberRepository.findForUpdate(teamId, userId)
                .orElseThrow(() -> new NoSuchElementException("Member not found: " + userId));
    }

    private static ConflictException alreadyMember(String pseudo) {
        return new ConflictException("Already a member of the team: " + pseudo);
    }
}
