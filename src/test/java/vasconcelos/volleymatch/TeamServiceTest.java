package vasconcelos.volleymatch;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import vasconcelos.volleymatch.dto.match.MatchDto;
import vasconcelos.volleymatch.dto.team.AssignPlayersRequest;
import vasconcelos.volleymatch.dto.team.CreateTeamRequest;
import vasconcelos.volleymatch.dto.team.RemovePlayersRequest;
import vasconcelos.volleymatch.dto.team.TeamDto;
import vasconcelos.volleymatch.mapper.MatchMapper;
import vasconcelos.volleymatch.mapper.TeamMapper;
import vasconcelos.volleymatch.model.match.Match;
import vasconcelos.volleymatch.model.match.MatchResult;
import vasconcelos.volleymatch.model.match.VolleyPosition;
import vasconcelos.volleymatch.model.player.Player;
import vasconcelos.volleymatch.model.team.Team;
import vasconcelos.volleymatch.model.team.TeamAccess;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.MatchRepository;
import vasconcelos.volleymatch.repository.PlayerRepository;
import vasconcelos.volleymatch.repository.TeamRepository;
import vasconcelos.volleymatch.service.AuthService;
import vasconcelos.volleymatch.service.TeamAccessService;
import vasconcelos.volleymatch.service.TeamAccessService.AccessibleTeam;
import vasconcelos.volleymatch.service.TeamService;

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TeamServiceTest {

    @Mock
    private TeamRepository teamRepository;

    @Mock
    private PlayerRepository playerRepository;

    @Mock
    private MatchRepository matchRepository;

    @Mock
    private TeamMapper teamMapper;

    @Mock
    private MatchMapper matchMapper;

    @Mock
    private AuthService authService;

    @Mock
    private EntityManager entityManager;

    @Mock
    private TeamAccessService teamAccessService;

    private AppUser testUser;

    @InjectMocks
    private TeamService teamService;

    @BeforeEach
    void setUp() {
        testUser = AppUser.builder()
                .email("test@test.com").pseudo("test").password("hashed").build();
        when(authService.getCurrentUser()).thenReturn(testUser);
    }

    private static AccessibleTeam owned(Team team) {
        return new AccessibleTeam(team, TeamAccess.OWNER);
    }

    @Test
    void should_returnMatches_when_teamExists() {
        Match match = Match.builder()
                .id("match-1").teamId(1L).date(LocalDate.of(2025, 10, 5))
                .result(MatchResult.WON).mySets(3).oppSets(1).build();
        MatchDto dto = new MatchDto("match-1", 1L, "VSL vs Grenoble",
                true, LocalDate.of(2025, 10, 5), "won", 3, 1, "test");
        when(teamAccessService.requireTeam(1L, testUser)).thenReturn(owned(Team.builder().user(testUser).build()));
        when(matchRepository.findByTeamIdAndUser(1L, testUser)).thenReturn(List.of(match));
        when(matchMapper.toMatchDto(match)).thenReturn(dto);

        List<MatchDto> result = teamService.getMatchesByTeam(1L);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().id()).isEqualTo("match-1");
        assertThat(result.getFirst().result()).isEqualTo("won");
    }

    @Test
    void should_returnEmptyList_when_teamHasNoMatches() {
        when(teamAccessService.requireTeam(2L, testUser)).thenReturn(owned(Team.builder().user(testUser).build()));
        when(matchRepository.findByTeamIdAndUser(2L, testUser)).thenReturn(List.of());

        List<MatchDto> result = teamService.getMatchesByTeam(2L);

        assertThat(result).isEmpty();
    }

    @Test
    void should_throwNoSuchElementException_when_getMatchesByTeamNotFound() {
        when(teamAccessService.requireTeam(99L, testUser)).thenThrow(new NoSuchElementException("Team not found: 99"));

        assertThatThrownBy(() -> teamService.getMatchesByTeam(99L))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("99");
    }

    @Test
    void should_returnAllTeams_when_getAllTeams() {
        Team team = Team.builder().name("Paris Volley").city("Paris").logoColor("blue").build();
        TeamDto dto = new TeamDto(1L, "Paris Volley", "Paris", "blue", List.of(), TeamAccess.OWNER);
        when(teamAccessService.findTeams(testUser)).thenReturn(List.of(owned(team)));
        when(teamMapper.toDto(team, TeamAccess.OWNER)).thenReturn(dto);

        List<TeamDto> result = teamService.getAllTeams();

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().name()).isEqualTo("Paris Volley");
    }

    @Test
    void should_returnTeam_when_teamExists() {
        Team team = Team.builder().name("Lyon").city("Lyon").logoColor("red").build();
        TeamDto dto = new TeamDto(1L, "Lyon", "Lyon", "red", List.of(), TeamAccess.OWNER);
        when(teamAccessService.requireTeam(1L, testUser)).thenReturn(owned(team));
        when(teamMapper.toDto(team, TeamAccess.OWNER)).thenReturn(dto);

        TeamDto result = teamService.getTeam(1L);

        assertThat(result.name()).isEqualTo("Lyon");
    }

    @Test
    void should_throwNoSuchElementException_when_teamNotFound() {
        when(teamAccessService.requireTeam(99L, testUser)).thenThrow(new NoSuchElementException("Team not found: 99"));

        assertThatThrownBy(() -> teamService.getTeam(99L))
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("99");
    }

    @Test
    void should_returnCreatedTeam_when_createTeam() {
        CreateTeamRequest request = new CreateTeamRequest("Nice Volley", "Nice", "green");
        Team entity = Team.builder().name("Nice Volley").city("Nice").logoColor("green").build();
        TeamDto dto = new TeamDto(1L, "Nice Volley", "Nice", "green", List.of(), TeamAccess.OWNER);
        when(teamMapper.toEntity(request)).thenReturn(entity);
        when(teamRepository.save(any())).thenReturn(entity);
        when(teamMapper.toDto(entity, TeamAccess.OWNER)).thenReturn(dto);

        TeamDto result = teamService.createTeam(request);

        assertThat(result.name()).isEqualTo("Nice Volley");
        verify(teamRepository).save(any());
    }

    @Test
    void should_addPlayerToTeam_when_assignPlayers() {
        Team team = Team.builder().name("Bordeaux").city("Bordeaux").logoColor("white").build();
        Player player = Player.builder().name("Alice").roles(List.of(VolleyPosition.Libero)).numero(7).build();
        TeamDto dto = new TeamDto(2L, "Bordeaux", "Bordeaux", "white", List.of(), TeamAccess.OWNER);
        when(teamAccessService.requireOwnedTeam(2L, testUser)).thenReturn(team);
        when(playerRepository.findAllByIdInAndUser(List.of(10L), testUser)).thenReturn(List.of(player));
        when(teamMapper.toDto(team, TeamAccess.OWNER)).thenReturn(dto);

        AssignPlayersRequest request = new AssignPlayersRequest(List.of(10L));
        TeamDto result = teamService.assignPlayers(2L, request);

        verify(playerRepository).saveAll(List.of(player));
        assertThat(result).isNotNull();
    }

    @Test
    void should_throwNoSuchElementException_when_assignPlayersTeamNotFound() {
        when(teamAccessService.requireOwnedTeam(99L, testUser))
                .thenThrow(new NoSuchElementException("Team not found: 99"));

        assertThatThrownBy(() -> teamService.assignPlayers(99L, new AssignPlayersRequest(List.of(1L))))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void should_removePlayerFromTeam_when_removePlayers() {
        Team team = Team.builder().name("Toulouse").city("Toulouse").logoColor("violet").build();
        Player player = Player.builder().name("Bob").roles(List.of(VolleyPosition.Passeur)).numero(1).build();
        player.addTeam(team);
        TeamDto dto = new TeamDto(3L, "Toulouse", "Toulouse", "violet", List.of(), TeamAccess.OWNER);
        when(teamAccessService.requireOwnedTeam(3L, testUser)).thenReturn(team);
        when(playerRepository.findAllByIdInAndUser(List.of(20L), testUser)).thenReturn(List.of(player));
        when(teamMapper.toDto(team, TeamAccess.OWNER)).thenReturn(dto);

        RemovePlayersRequest request = new RemovePlayersRequest(List.of(20L));
        teamService.removePlayers(3L, request);

        verify(playerRepository).saveAll(List.of(player));
    }
}
