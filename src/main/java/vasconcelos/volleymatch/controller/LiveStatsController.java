package vasconcelos.volleymatch.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.common.ApiResponses;
import vasconcelos.volleymatch.dto.live.LiveStatsSavedResponse;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;
import vasconcelos.volleymatch.dto.live.LiveStatsResponse;
import vasconcelos.volleymatch.dto.live.LiveMatchAnalysisResponse;
import vasconcelos.volleymatch.exception.ConflictException;
import vasconcelos.volleymatch.service.LiveStatsAnalysisService;
import vasconcelos.volleymatch.service.LiveStatsService;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class LiveStatsController {

    private final LiveStatsService liveStatsService;
    private final LiveStatsAnalysisService liveStatsAnalysisService;

    @PostMapping("/matches/{matchId}/live-stats")
    public ResponseEntity<ApiResponse<LiveStatsSavedResponse>> saveLiveStats(
            @PathVariable String matchId,
            @RequestBody LiveStatsRequest request) {

        if (!matchId.equals(request.matchId())) {
            throw new ConflictException("Path matchId and body matchId must match");
        }
        LiveStatsSavedResponse data = liveStatsService.saveLiveStats(request);

        return ApiResponses.created(data, "Live stats saved successfully");
    }

    @GetMapping("/matches/{matchId}/live-stats")
    public ResponseEntity<ApiResponse<LiveStatsResponse>> getLiveStats(
            @PathVariable String matchId) {

        LiveStatsResponse data = liveStatsService.getLiveStats(matchId);

        return ApiResponses.ok(data, "Live stats retrieved successfully");
    }

    @GetMapping("/matches/{matchId}/live-stats/analysis")
    public ResponseEntity<ApiResponse<LiveMatchAnalysisResponse>> getLiveStatsAnalysis(
            @PathVariable String matchId) {

        LiveMatchAnalysisResponse data = liveStatsAnalysisService.getMatchAnalysis(matchId);

        return ApiResponses.ok(data, "Live stats analysis retrieved successfully");
    }

    @DeleteMapping("/matches/{matchId}")
    public ResponseEntity<ApiResponse<Void>> deleteMatch(@PathVariable String matchId) {
        liveStatsService.deleteMatch(matchId);
        return ApiResponses.ok(null, "Match deleted successfully");
    }
}
