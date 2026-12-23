package vasconcelos.volleymatch.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.common.ApiResponses;
import vasconcelos.volleymatch.dto.match.MatchDto;
import vasconcelos.volleymatch.dto.team.AddTeamMemberRequest;
import vasconcelos.volleymatch.dto.team.AssignPlayersRequest;
import vasconcelos.volleymatch.dto.team.CreateTeamRequest;
import vasconcelos.volleymatch.dto.team.RemovePlayersRequest;
import vasconcelos.volleymatch.dto.team.TeamDto;
import vasconcelos.volleymatch.dto.team.TeamMemberDto;
import vasconcelos.volleymatch.dto.team.UpdateTeamMemberRequest;
import vasconcelos.volleymatch.service.TeamMemberService;
import vasconcelos.volleymatch.service.TeamService;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/teams")
@RequiredArgsConstructor
public class TeamController {

    private final TeamService teamService;
    private final TeamMemberService teamMemberService;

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

    @GetMapping("/{id}/members")
    public ResponseEntity<ApiResponse<List<TeamMemberDto>>> getMembers(@PathVariable Long id) {
        List<TeamMemberDto> members = teamMemberService.getMembers(id);
        return ApiResponses.ok(members, "Team members retrieved successfully");
    }

    @PostMapping("/{id}:addMember")
    public ResponseEntity<ApiResponse<TeamMemberDto>> addMember(
            @PathVariable Long id,
            @RequestBody AddTeamMemberRequest request) {
        TeamMemberDto member = teamMemberService.addMember(id, request);
        return ApiResponses.created(member, "Member added successfully");
    }

    @PatchMapping("/{id}/members/{userId}")
    public ResponseEntity<ApiResponse<TeamMemberDto>> changeMemberRole(
            @PathVariable Long id,
            @PathVariable UUID userId,
            @RequestBody UpdateTeamMemberRequest request) {
        TeamMemberDto member = teamMemberService.changeRole(id, userId, request);
        return ApiResponses.ok(member, "Member role changed successfully");
    }

    /** More specific than {@code /members/{userId}}, so it wins. No account id: a login does not return it. */
    @DeleteMapping("/{id}/members/me")
    public ResponseEntity<ApiResponse<Void>> leaveTeam(@PathVariable Long id) {
        teamMemberService.leaveTeam(id);
        return ApiResponses.ok(null, "Team left successfully");
    }

    @DeleteMapping("/{id}/members/{userId}")
    public ResponseEntity<ApiResponse<Void>> removeMember(@PathVariable Long id, @PathVariable UUID userId) {
        teamMemberService.removeMember(id, userId);
        return ApiResponses.ok(null, "Member removed successfully");
    }
}
