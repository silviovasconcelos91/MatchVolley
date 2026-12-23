package vasconcelos.volleymatch.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vasconcelos.volleymatch.dto.match.StatsDto;
import vasconcelos.volleymatch.dto.player.CreatePlayerRequest;
import vasconcelos.volleymatch.dto.player.PlayerDto;
import vasconcelos.volleymatch.dto.player.PlayerSeasonStatsResponse;
import vasconcelos.volleymatch.dto.player.PositionStatsDto;
import vasconcelos.volleymatch.dto.player.UpdatePlayerRequest;
import vasconcelos.volleymatch.mapper.PlayerMapper;
import vasconcelos.volleymatch.dto.live.LiveEventDto;
import vasconcelos.volleymatch.model.match.ActionCategory;
import vasconcelos.volleymatch.model.match.LiveActionKeys;
import vasconcelos.volleymatch.model.match.MatchLiveSession;
import vasconcelos.volleymatch.model.match.MatchLiveSetEvent;
import vasconcelos.volleymatch.model.player.Player;
import vasconcelos.volleymatch.model.team.Team;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.MatchLiveSessionRepository;
import vasconcelos.volleymatch.repository.PlayerRepository;
import vasconcelos.volleymatch.repository.TeamRepository;
import vasconcelos.volleymatch.service.TeamAccessService.AccessibleTeam;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayerService {

    private final PlayerRepository playerRepository;
    private final TeamRepository teamRepository;
    private final MatchLiveSessionRepository liveSessionRepository;
    private final PlayerMapper playerMapper;
    private final AuthService authService;
    private final TeamAccessService teamAccessService;

    public PlayerSeasonStatsResponse getPlayerSeasonStats(Long playerId, Long teamId) {
        AppUser user = authService.getCurrentUser();
        AccessibleTeam accessible = teamAccessService.requireTeam(teamId, user);
        if (!teamAccessService.canReadPlayerStats(playerId, accessible, user)) {
            throw new NoSuchElementException("Player not found: " + playerId);
        }
        List<MatchLiveSession> sessions = liveSessionRepository
                .findByMatch_TeamIdAndMatch_User(teamId, accessible.team().getUser());

        int matchCount = 0;
        int setCount = 0;
        List<LiveEventDto> allEvents = new ArrayList<>();
        Map<String, List<LiveEventDto>> eventsByPoste = new LinkedHashMap<>();
        Map<String, Set<String>> matchesByPoste = new LinkedHashMap<>();
        Map<String, Integer> setsByPoste = new LinkedHashMap<>();

        for (MatchLiveSession session : sessions) {
            boolean played = false;
            for (MatchLiveSetEvent set : session.getSets()) {
                List<LiveEventDto> playerEvents = LiveEventRules.playerActionsOf(set, playerId);
                if (playerEvents.isEmpty()) continue;
                played = true;
                setCount++;
                allEvents.addAll(playerEvents);
                String poste = LiveStatsAnalysisService.posteOf(playerEvents);
                if (poste != null) {
                    eventsByPoste.computeIfAbsent(poste, k -> new ArrayList<>()).addAll(playerEvents);
                    matchesByPoste.computeIfAbsent(poste, k -> new HashSet<>()).add(session.getMatch().getId());
                    setsByPoste.merge(poste, 1, Integer::sum);
                }
            }
            if (played) matchCount++;
        }

        Map<String, PositionStatsDto> byPosition = new LinkedHashMap<>();
        eventsByPoste.forEach((poste, events) -> byPosition.put(poste, new PositionStatsDto(
                matchesByPoste.get(poste).size(), setsByPoste.get(poste), toStats(events))));

        return new PlayerSeasonStatsResponse(playerId, matchCount, setCount, toStats(allEvents), byPosition);
    }

    /** Aggregates live events into the season stats format. */
    private StatsDto toStats(List<LiveEventDto> events) {
        int points = 0, attackPoints = 0, blockPoints = 0, acePoints = 0;
        int attackErrors = 0, serviceErrors = 0, receptions = 0, faults = 0;
        for (LiveEventDto e : events) {
            if (e.action() == null) continue;
            if (e.action().category() == ActionCategory.point) points++;
            if (e.action().category() == ActionCategory.fault) faults++;
            if (e.action().key() == null) continue; // legacy row without key: counted by category only
            switch (e.action().key()) {
                case LiveActionKeys.ATTACK_PT -> attackPoints++;
                case LiveActionKeys.BLOCK_PT -> blockPoints++;
                case LiveActionKeys.ACE -> acePoints++;
                case LiveActionKeys.ATTACK_FAULT -> attackErrors++;
                case LiveActionKeys.SERVE_FAULT -> serviceErrors++;
                case LiveActionKeys.GOOD_RECV, LiveActionKeys.BAD_RECV, LiveActionKeys.RECV_FAULT -> receptions++;
                default -> { }
            }
        }
        return new StatsDto(points, attackPoints, blockPoints, acePoints, attackErrors, serviceErrors, receptions, faults);
    }

    public List<PlayerDto> getAllPlayers() {
        AppUser user = authService.getCurrentUser();
        return playerRepository.findAllByUser(user).stream()
                .map(playerMapper::toDto).toList();
    }

    public PlayerDto getPlayer(Long id) {
        AppUser user = authService.getCurrentUser();
        return playerMapper.toDto(findOwnedPlayer(id, user));
    }

    @Transactional
    public PlayerDto createPlayer(CreatePlayerRequest request) {
        RequestChecks.requireText(request.name(), "name");
        RequestChecks.require(request.numero(), "numero");
        AppUser user = authService.getCurrentUser();
        Player player = playerMapper.toEntity(request);
        player.setUser(user);
        if (request.teamIds() != null && !request.teamIds().isEmpty()) {
            findOwnedTeams(request.teamIds(), user).forEach(player::addTeam);
        }
        return playerMapper.toDto(playerRepository.save(player));
    }

    @Transactional
    public PlayerDto updatePlayer(Long id, UpdatePlayerRequest request) {
        AppUser user = authService.getCurrentUser();
        Player player = findOwnedPlayer(id, user);
        if (request.name() != null) {
            RequestChecks.requireText(request.name(), "name");
            player.setName(request.name());
        }
        if (request.roles() != null) player.setRoles(request.roles());
        if (request.numero() != null) player.setNumero(request.numero());
        if (request.teamIds() != null) {
            List<Team> newTeams = findOwnedTeams(request.teamIds(), user);
            player.getTeams().retainAll(newTeams);
            newTeams.forEach(player::addTeam);
        }
        return playerMapper.toDto(player);
    }

    @Transactional
    public void deletePlayer(Long id) {
        AppUser user = authService.getCurrentUser();
        if (!playerRepository.existsByIdAndUser(id, user)) {
            throw new NoSuchElementException("Player not found: " + id);
        }
        playerRepository.deleteById(id);
    }

    private Player findOwnedPlayer(Long id, AppUser user) {
        return playerRepository.findByIdAndUser(id, user)
                .orElseThrow(() -> new NoSuchElementException("Player not found: " + id));
    }

    private List<Team> findOwnedTeams(List<Long> teamIds, AppUser user) {
        List<Long> distinctIds = teamIds.stream().distinct().toList();
        List<Team> teams = teamRepository.findAllByIdInAndUser(distinctIds, user);
        if (teams.size() != distinctIds.size()) {
            throw new NoSuchElementException("One or more teams not found");
        }
        return teams;
    }
}
