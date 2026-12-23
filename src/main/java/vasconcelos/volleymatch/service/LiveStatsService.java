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
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.MatchLiveSessionRepository;
import vasconcelos.volleymatch.repository.MatchRepository;
import vasconcelos.volleymatch.repository.TeamRepository;

import java.util.NoSuchElementException;

@Service
@RequiredArgsConstructor
@Transactional
public class LiveStatsService {

    private final MatchRepository matchRepository;
    private final MatchLiveSessionRepository liveSessionRepository;
    private final TeamRepository teamRepository;
    private final LiveStatsMapper liveStatsMapper;
    private final AuthService authService;
    private final LiveSessionService liveSessionService;
    private final LiveStatsPayloadValidator payloadValidator;

    /**
     * An invalid payload is rejected (400) before anything is persisted, so the analysis only reads validated events.
     * A team of another user is a 404, as in {@link TeamService}: its existence is not revealed.
     */
    public LiveStatsSavedResponse saveLiveStats(LiveStatsRequest request) {
        payloadValidator.validateFinal(request);
        AppUser user = authService.getCurrentUser();
        if (!teamRepository.existsByIdAndUser(request.teamId(), user)) {
            throw new NoSuchElementException("Team not found: " + request.teamId());
        }
        if (matchRepository.existsById(request.matchId())) {
            throw new ConflictException("Match already exists: " + request.matchId());
        }
        Match match = liveStatsMapper.toMatchEntity(request);
        match.setUser(user);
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
        MatchLiveSession session = liveSessionRepository
                .findByMatch_IdAndMatch_User(matchId, user)
                .orElseThrow(() -> new NoSuchElementException("Match not found: " + matchId));
        return liveStatsMapper.toResponse(session);
    }
}
