package vasconcelos.volleymatch.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.common.ApiResponses;
import vasconcelos.volleymatch.dto.match.MatchDto;
import vasconcelos.volleymatch.dto.team.AssignPlayersRequest;
import vasconcelos.volleymatch.dto.team.CreateTeamRequest;
import vasconcelos.volleymatch.dto.team.RemovePlayersRequest;
import vasconcelos.volleymatch.dto.team.TeamDto;
import vasconcelos.volleymatch.service.TeamService;

import java.util.List;

@RestController
@RequestMapping("/api/v1/teams")
@RequiredArgsConstructor
public class TeamController {

    private final TeamService teamService;

    @GetMapping
    public ResponseEntity<ApiResponse<List<TeamDto>>> getAllTeams() {
        List<TeamDto> teams = teamService.getAllTeams();
        return ApiResponses.ok(teams, "Teams retrieved successfully");
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<TeamDto>> getTeam(@PathVariable Long id) {
        TeamDto team = teamService.getTeam(id);
        return ApiResponses.ok(team, "Team retrieved successfully");
    }

    @PostMapping
    public ResponseEntity<ApiResponse<TeamDto>> createTeam(@RequestBody CreateTeamRequest request) {
        TeamDto created = teamService.createTeam(request);
        return ApiResponses.created(created, "Team created successfully");
    }

    @GetMapping("/{id}/matches")
    public ResponseEntity<ApiResponse<List<MatchDto>>> getTeamMatches(@PathVariable Long id) {
        List<MatchDto> matches = teamService.getMatchesByTeam(id);
        return ApiResponses.ok(matches, "Team matches retrieved successfully");
    }

    @PostMapping("/{id}:assignPlayers")
    public ResponseEntity<ApiResponse<TeamDto>> assignPlayers(
            @PathVariable Long id,
            @RequestBody AssignPlayersRequest request) {
        TeamDto team = teamService.assignPlayers(id, request);
        return ApiResponses.ok(team, "Players assigned successfully");
    }

    @PostMapping("/{id}:removePlayers")
    public ResponseEntity<ApiResponse<TeamDto>> removePlayers(
            @PathVariable Long id,
            @RequestBody RemovePlayersRequest request) {
        TeamDto team = teamService.removePlayers(id, request);
        return ApiResponses.ok(team, "Players removed successfully");
    }
}
