package vasconcelos.volleymatch.service;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vasconcelos.volleymatch.dto.match.MatchDto;
import vasconcelos.volleymatch.dto.team.AssignPlayersRequest;
import vasconcelos.volleymatch.dto.team.CreateTeamRequest;
import vasconcelos.volleymatch.dto.team.RemovePlayersRequest;
import vasconcelos.volleymatch.dto.team.TeamDto;
import vasconcelos.volleymatch.mapper.MatchMapper;
import vasconcelos.volleymatch.mapper.TeamMapper;
import vasconcelos.volleymatch.model.player.Player;
import vasconcelos.volleymatch.model.team.Team;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.MatchRepository;
import vasconcelos.volleymatch.repository.PlayerRepository;
import vasconcelos.volleymatch.repository.TeamRepository;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.BiConsumer;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TeamService {

    private static final int MAX_CITY_LENGTH = 100;
    private static final int MAX_LOGO_COLOR_LENGTH = 20;

    private final TeamRepository teamRepository;
    private final PlayerRepository playerRepository;
    private final MatchRepository matchRepository;
    private final TeamMapper teamMapper;
    private final MatchMapper matchMapper;
    private final AuthService authService;
    private final EntityManager entityManager;

    public List<MatchDto> getMatchesByTeam(Long teamId) {
        AppUser user = authService.getCurrentUser();
        if (!teamRepository.existsByIdAndUser(teamId, user)) {
            throw new NoSuchElementException("Team not found: " + teamId);
        }
        return matchRepository.findByTeamIdAndUser(teamId, user).stream()
                .map(matchMapper::toMatchDto)
                .toList();
    }

    public List<TeamDto> getAllTeams() {
        AppUser user = authService.getCurrentUser();
        return teamRepository.findAllByUser(user).stream()
                .map(teamMapper::toDto)
                .toList();
    }

    public TeamDto getTeam(Long id) {
        AppUser user = authService.getCurrentUser();
        return teamMapper.toDto(findOwnedTeam(id, user));
    }

    @Transactional
    public TeamDto createTeam(CreateTeamRequest request) {
        RequestChecks.requireText(request.name(), "name");
        RequestChecks.requireMaxLength(request.city(), "city", MAX_CITY_LENGTH);
        RequestChecks.requireMaxLength(request.logoColor(), "logoColor", MAX_LOGO_COLOR_LENGTH);
        AppUser user = authService.getCurrentUser();
        Team entity = teamMapper.toEntity(request);
        entity.setUser(user);
        return teamMapper.toDto(teamRepository.save(entity));
    }

    @Transactional
    public TeamDto assignPlayers(Long teamId, AssignPlayersRequest request) {
        return changePlayers(teamId, request.playerIds(), Player::addTeam);
    }

    @Transactional
    public TeamDto removePlayers(Long teamId, RemovePlayersRequest request) {
        return changePlayers(teamId, request.playerIds(), Player::removeTeam);
    }

    private TeamDto changePlayers(Long teamId, List<Long> playerIds, BiConsumer<Player, Team> change) {
        RequestChecks.require(playerIds, "playerIds");
        AppUser user = authService.getCurrentUser();
        Team team = findOwnedTeam(teamId, user);
        List<Long> distinctIds = playerIds.stream().distinct().toList();
        List<Player> players = playerRepository.findAllByIdInAndUser(distinctIds, user);
        if (players.size() != distinctIds.size()) {
            throw new NoSuchElementException("One or more players not found");
        }
        players.forEach(player -> change.accept(player, team));
        playerRepository.saveAll(players);
        playerRepository.flush();
        entityManager.refresh(team);
        return teamMapper.toDto(team);
    }

    private Team findOwnedTeam(Long id, AppUser user) {
        return teamRepository.findByIdAndUser(id, user)
                .orElseThrow(() -> new NoSuchElementException("Team not found: " + id));
    }
}
