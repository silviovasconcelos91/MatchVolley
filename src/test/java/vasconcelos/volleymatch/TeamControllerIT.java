package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.player.CreatePlayerRequest;
import vasconcelos.volleymatch.dto.player.PlayerDto;
import vasconcelos.volleymatch.dto.team.AssignPlayersRequest;
import vasconcelos.volleymatch.dto.team.CreateTeamRequest;
import vasconcelos.volleymatch.dto.team.RemovePlayersRequest;
import vasconcelos.volleymatch.dto.team.TeamDto;
import vasconcelos.volleymatch.model.match.VolleyPosition;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TeamControllerIT extends BaseIT {

    @Test
    void should_return200AndList_when_getAllTeams() {
        ResponseEntity<ApiResponse> response = restTemplate.exchange("/api/v1/teams", HttpMethod.GET, authEntity(), ApiResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().status()).isEqualTo(200);
    }

    @Test
    void should_return201AndCreatedTeam_when_validRequestIsPosted() {
        CreateTeamRequest request = new CreateTeamRequest("Volley Club", "Paris", "blue");

        ResponseEntity<ApiResponse<TeamDto>> response = restTemplate.exchange(
                "/api/v1/teams", HttpMethod.POST, authEntity(request),
                new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        TeamDto team = response.getBody().data();
        assertThat(team.id()).isNotNull();
        assertThat(team.name()).isEqualTo("Volley Club");
        assertThat(team.city()).isEqualTo("Paris");
    }

    /** CA-6 (MV-005): an unreadable body is a 400 in the usual envelope on any endpoint, not only live stats. */
    @Test
    void should_return400_envelope_when_team_body_is_malformed_or_mistyped() {
        HttpHeaders headers = authHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<ApiResponse> malformed = restTemplate.exchange("/api/v1/teams", HttpMethod.POST,
                new HttpEntity<>("{\"name\":\"Volley", headers), ApiResponse.class);
        ResponseEntity<ApiResponse> mistyped = restTemplate.exchange("/api/v1/players", HttpMethod.POST,
                new HttpEntity<>("{\"name\":\"Jean\",\"roles\":[\"Libero\",\"Goal\"],\"numero\":\"seven\"}", headers),
                ApiResponse.class);

        LiveStatsControllerIT.assertBadRequestEnvelope(malformed, "Malformed JSON request body");
        LiveStatsControllerIT.assertBadRequestEnvelope(mistyped, "Invalid value 'Goal' at roles[1]");
    }

    @Test
    void should_return200AndTeam_when_teamExists() {
        Long teamId = createTeam("Lyon Volley", "Lyon");

        ResponseEntity<ApiResponse<TeamDto>> response = restTemplate.exchange(
                "/api/v1/teams/" + teamId, HttpMethod.GET, authEntity(),
                new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().data().id()).isEqualTo(teamId);
        assertThat(response.getBody().data().name()).isEqualTo("Lyon Volley");
    }

    @Test
    void should_return200AndTeamWithPlayer_when_playerIsAssigned() {
        Long teamId = createTeam("Assign Team", "Bordeaux");
        Long playerId = createPlayer("Player A", 11);

        AssignPlayersRequest request = new AssignPlayersRequest(List.of(playerId));
        ResponseEntity<ApiResponse<TeamDto>> response = restTemplate.exchange(
                "/api/v1/teams/" + teamId + ":assignPlayers", HttpMethod.POST, authEntity(request),
                new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().data().players()).hasSize(1);
        assertThat(response.getBody().data().players().getFirst().name()).isEqualTo("Player A");
    }

    @Test
    void should_return200AndTeamWithoutPlayer_when_playerIsRemoved() {
        Long teamId = createTeam("Remove Team", "Marseille");
        Long playerId = createPlayer("Player B", 22);

        restTemplate.exchange("/api/v1/teams/" + teamId + ":assignPlayers", HttpMethod.POST,
                authEntity(new AssignPlayersRequest(List.of(playerId))),
                new ParameterizedTypeReference<ApiResponse<TeamDto>>() {});

        RemovePlayersRequest removeRequest = new RemovePlayersRequest(List.of(playerId));
        ResponseEntity<ApiResponse<TeamDto>> response = restTemplate.exchange(
                "/api/v1/teams/" + teamId + ":removePlayers", HttpMethod.POST, authEntity(removeRequest),
                new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().data().players()).isEmpty();
    }

    private Long createTeam(String name, String city) {
        ResponseEntity<ApiResponse<TeamDto>> response = restTemplate.exchange(
                "/api/v1/teams", HttpMethod.POST,
                authEntity(new CreateTeamRequest(name, city, "red")),
                new ParameterizedTypeReference<>() {});
        return response.getBody().data().id();
    }

    private Long createPlayer(String name, Integer numero) {
        ResponseEntity<ApiResponse<PlayerDto>> response = restTemplate.exchange(
                "/api/v1/players", HttpMethod.POST,
                authEntity(new CreatePlayerRequest(name, List.of(VolleyPosition.Libero), numero, List.of())),
                new ParameterizedTypeReference<>() {});
        return response.getBody().data().id();
    }
}
