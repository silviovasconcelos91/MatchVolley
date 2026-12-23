package vasconcelos.volleymatch.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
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

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The only place that decides who may access a team and its matches: the owner, and the members the team is shared
 * with. Driving a live session also requires being its creator, see {@link LiveSessionService}. A member also reads the
 * season stats of the players currently in the team. Everything else about players stays filtered by owner in
 * {@link PlayerService}, including the teams they are attached to.
 * <p>
 * All members read the same data; recording a match or driving a live session takes the role {@link TeamRole#RECORDER}.
 * Anyone else gets a 404, as if the team did not exist. A member knows it exists: a refused action is a 403.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TeamAccessService {

    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final MatchRepository matchRepository;
    private final MatchLiveSessionRepository matchLiveSessionRepository;
    private final PlayerRepository playerRepository;

    public record AccessibleTeam(Team team, TeamAccess access) {}

    public List<AccessibleTeam> findTeams(AppUser user) {
        Stream<AccessibleTeam> owned = teamRepository.findAllByUserOrderById(user).stream()
                .map(team -> new AccessibleTeam(team, TeamAccess.OWNER));
        Stream<AccessibleTeam> shared = teamMemberRepository.findAllByUser(user).stream()
                .map(member -> new AccessibleTeam(member.getTeam(), accessOf(member.getRole())));
        return Stream.concat(owned, shared).toList();
    }

    public AccessibleTeam requireTeam(Long teamId, AppUser user) {
        return teamRepository.findById(teamId)
                .flatMap(team -> accessTo(team.getId(), team.getUser(), user)
                        .map(access -> new AccessibleTeam(team, access)))
                .orElseThrow(() -> teamNotFound(teamId));
    }

    public Team requireOwnedTeam(Long teamId, AppUser user) {
        AccessibleTeam accessible = requireTeam(teamId, user);
        requireOwner(accessible.access(), "Only the owner can manage the team");
        return accessible.team();
    }

    /** The owner removes any member, a member only themselves. */
    public void requireCanRemoveMember(Long teamId, UUID memberId, AppUser user) {
        TeamAccess access = requireTeam(teamId, user).access();
        if (!memberId.equals(user.getId())) {
            requireOwner(access, "Only the owner can remove another member");
        }
    }

    /** The owner reads the stats of any of their players; a member, of those currently in the shared team. */
    public boolean canReadPlayerStats(Long playerId, AccessibleTeam accessible, AppUser user) {
        return accessible.access() == TeamAccess.OWNER
                ? playerRepository.existsByIdAndUser(playerId, user)
                : playerRepository.existsByIdAndTeams_Id(playerId, accessible.team().getId());
    }

    /** Whether a member with this role may record matches and drive live sessions. */
    public boolean canRecord(TeamRole role) {
        return canRecord(accessOf(role));
    }

    /**
     * Team the user may record a match for, now and until the end of the transaction: the removal of the member, or the
     * loss of their role, waits for it and so sees what was recorded; a recording that comes after it is refused.
     *
     * @return empty when the user has no access to the team
     * @throws ForbiddenException when the user may only read the team
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Team> findTeamForRecording(Long teamId, AppUser user) {
        Optional<Team> team = teamRepository.findById(teamId);
        if (team.isEmpty() || isSame(team.get().getUser(), user)) {
            return team;
        }
        Optional<TeamMember> member = teamMemberRepository.findForShare(teamId, user.getId());
        if (member.isPresent() && !canRecord(member.get().getRole())) {
            throw new ForbiddenException("Your role does not allow recording matches for the team");
        }
        return member.isPresent() ? team : Optional.empty();
    }

    /** Same right as {@link #findTeamForRecording}, without lock: for a live session whose row is already locked. */
    public boolean canRecord(Team team, AppUser user) {
        return accessTo(team.getId(), team.getUser(), user).filter(TeamAccessService::canRecord).isPresent();
    }

    public MatchLiveSession requireLiveStats(String matchId, AppUser user) {
        return matchLiveSessionRepository.findByMatchId(matchId)
                .filter(session -> accessTo(session.getMatch(), user).isPresent())
                .orElseThrow(() -> matchNotFound(matchId));
    }

    /** Locks the match: of two simultaneous deletions, the second one finds nothing (404). */
    @Transactional(propagation = Propagation.MANDATORY)
    public Match requireOwnedMatchForUpdate(String matchId, AppUser user) {
        Match match = matchRepository.findByIdForUpdate(matchId).orElseThrow(() -> matchNotFound(matchId));
        TeamAccess access = accessTo(match, user).orElseThrow(() -> matchNotFound(matchId));
        requireOwner(access, "Only the owner of the team can delete a match");
        return match;
    }

    /** A match belongs to the owner of its team: one that references the team of another account is not shared. */
    private Optional<TeamAccess> accessTo(Match match, AppUser user) {
        return accessTo(match.getTeamId(), match.getUser(), user);
    }

    private Optional<TeamAccess> accessTo(Long teamId, AppUser owner, AppUser user) {
        if (isSame(owner, user)) {
            return Optional.of(TeamAccess.OWNER);
        }
        return teamMemberRepository.findRole(teamId, owner, user).map(TeamAccessService::accessOf);
    }

    private static TeamAccess accessOf(TeamRole role) {
        return switch (role) {
            case RECORDER -> TeamAccess.RECORDER;
            case VIEWER -> TeamAccess.VIEWER;
        };
    }

    private static boolean canRecord(TeamAccess access) {
        return switch (access) {
            case OWNER, RECORDER -> true;
            case VIEWER -> false;
        };
    }

    private static void requireOwner(TeamAccess access, String message) {
        if (access != TeamAccess.OWNER) {
            throw new ForbiddenException(message);
        }
    }

    private static boolean isSame(AppUser a, AppUser b) {
        return a.getId().equals(b.getId());
    }

    private static NoSuchElementException teamNotFound(Long teamId) {
        return new NoSuchElementException("Team not found: " + teamId);
    }

    private static NoSuchElementException matchNotFound(String matchId) {
        return new NoSuchElementException("Match not found: " + matchId);
    }
}
