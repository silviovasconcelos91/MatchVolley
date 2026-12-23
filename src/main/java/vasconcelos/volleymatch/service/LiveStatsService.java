package vasconcelos.volleymatch.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vasconcelos.volleymatch.dto.live.LiveStatsSavedResponse;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;
import vasconcelos.volleymatch.dto.live.LiveStatsResponse;
import vasconcelos.volleymatch.exception.ConflictException;
import vasconcelos.volleymatch.mapper.LiveStatsMapper;
import vasconcelos.volleymatch.model.match.Match;
import vasconcelos.volleymatch.model.match.MatchLiveSession;
import vasconcelos.volleymatch.model.team.Team;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.MatchLiveSessionRepository;
import vasconcelos.volleymatch.repository.MatchRepository;

import java.util.NoSuchElementException;

@Service
@RequiredArgsConstructor
@Transactional
public class LiveStatsService {

    private final MatchRepository matchRepository;
    private final MatchLiveSessionRepository liveSessionRepository;
    private final TeamAccessService teamAccessService;
    private final LiveStatsMapper liveStatsMapper;
    private final AuthService authService;
    private final LiveSessionService liveSessionService;
    private final LiveStatsPayloadValidator payloadValidator;

    /**
     * An invalid payload is rejected (400) before anything is persisted, so the analysis only reads validated events.
     * The match belongs to the owner of the team, whoever records it. A team not shared with the user is a 404: its
     * existence is not revealed.
     */
    public LiveStatsSavedResponse saveLiveStats(LiveStatsRequest request) {
        payloadValidator.validateFinal(request);
        AppUser user = authService.getCurrentUser();
        Team team = teamAccessService.findTeamForRecording(request.teamId(), user)
                .orElseThrow(() -> new NoSuchElementException("Team not found: " + request.teamId()));
        if (matchRepository.existsById(request.matchId())) {
            throw new ConflictException("Match already exists: " + request.matchId());
        }
        Match match = liveStatsMapper.toMatchEntity(request);
        match.setUser(team.getUser());
        match.setRecordedBy(user);
        matchRepository.save(match);

        MatchLiveSession session = liveStatsMapper.toSessionEntity(request);
        session.setMatch(match);
        liveSessionRepository.save(session);

        if (request.liveSessionId() != null) {
            liveSessionService.attachMatch(request.liveSessionId(), match.getId(), user);
        }

        return new LiveStatsSavedResponse(match.getId());
    }

    @Transactional(readOnly = true)
    public LiveStatsResponse getLiveStats(String matchId) {
        AppUser user = authService.getCurrentUser();
        MatchLiveSession session = teamAccessService.requireLiveStats(matchId, user);
        return liveStatsMapper.toResponse(session);
    }

    /** Removes a match saved twice, with its events. The team access rules are those of {@link TeamAccessService}. */
    public void deleteMatch(String matchId) {
        Match match = teamAccessService.requireOwnedMatchForUpdate(matchId, authService.getCurrentUser());
        liveSessionRepository.findByMatchId(matchId).ifPresent(liveSessionRepository::delete);
        matchRepository.delete(match);
    }
}
