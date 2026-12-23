package vasconcelos.volleymatch.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.common.ApiResponses;
import vasconcelos.volleymatch.dto.player.CreatePlayerRequest;
import vasconcelos.volleymatch.dto.player.PlayerDto;
import vasconcelos.volleymatch.dto.player.PlayerSeasonStatsResponse;
import vasconcelos.volleymatch.dto.player.UpdatePlayerRequest;
import vasconcelos.volleymatch.service.PlayerService;

import java.util.List;

@RestController
@RequestMapping("/api/v1/players")
@RequiredArgsConstructor
public class PlayerController {

    private final PlayerService playerService;

    @GetMapping
    public ResponseEntity<ApiResponse<List<PlayerDto>>> getAllPlayers() {
        List<PlayerDto> players = playerService.getAllPlayers();
        return ApiResponses.ok(players, "Players retrieved successfully");
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<PlayerDto>> getPlayer(@PathVariable Long id) {
        PlayerDto player = playerService.getPlayer(id);
        return ApiResponses.ok(player, "Player retrieved successfully");
    }

    @GetMapping("/{id}/season-stats")
    public ResponseEntity<ApiResponse<PlayerSeasonStatsResponse>> getPlayerSeasonStats(
            @PathVariable Long id,
            @RequestParam Long teamId) {
        PlayerSeasonStatsResponse stats = playerService.getPlayerSeasonStats(id, teamId);
        return ApiResponses.ok(stats, "Player season stats retrieved successfully");
    }

    @PostMapping
    public ResponseEntity<ApiResponse<PlayerDto>> createPlayer(@RequestBody CreatePlayerRequest request) {
        PlayerDto created = playerService.createPlayer(request);
        return ApiResponses.created(created, "Player created successfully");
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<PlayerDto>> updatePlayer(
            @PathVariable Long id,
            @RequestBody UpdatePlayerRequest request) {
        PlayerDto updated = playerService.updatePlayer(id, request);
        return ApiResponses.ok(updated, "Player updated successfully");
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> deletePlayer(@PathVariable Long id) {
        playerService.deletePlayer(id);
        return ApiResponses.ok(null, "Player deleted successfully");
    }
}
