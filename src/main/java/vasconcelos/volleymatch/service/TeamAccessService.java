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

/**
 * The only place that decides who may access a team and its matches: the owner, and the members the team is shared
 * with. Driving a live session also requires being its creator, see {@link LiveSessionService}. A member also reads the
 * season stats of the players currently in the team. Everything else about players stays filtered by owner in
 * {@link PlayerService}, including the teams they are attached to.
 * <p>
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
        return teamRepository.findAllAccessibleBy(user).stream()
                .map(team -> new AccessibleTeam(team,
                        isSame(team.getUser(), user) ? TeamAccess.OWNER : TeamAccess.MEMBER))
                .toList();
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

    /**
     * Team the user may record a match for, now and until the end of the transaction: the removal of the member waits
     * for it, so it sees what was recorded, and a recording that comes after the removal is refused.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Team> findTeamForRecording(Long teamId, AppUser user) {
        return teamRepository.findById(teamId)
                .filter(team -> isSame(team.getUser(), user)
                        || teamMemberRepository.findForShare(teamId, user.getId()).isPresent());
    }

    public boolean canAccess(Team team, AppUser user) {
        return accessTo(team.getId(), team.getUser(), user).isPresent();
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
        return teamMemberRepository.existsByTeamAndOwnerAndUser(teamId, owner, user)
                ? Optional.of(TeamAccess.MEMBER)
                : Optional.empty();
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
