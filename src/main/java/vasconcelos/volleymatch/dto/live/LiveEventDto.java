package vasconcelos.volleymatch.dto.live;

import vasconcelos.volleymatch.model.match.Side;

/**
 * @param team        team performing the action; for a timeout the team that called it, for a malus the penalized team
 * @param scoredFor   side that wins the rally, null when the action does not score ({@code ActionCategory#scoredFor})
 * @param malusAmount points removed from {@code team} at the start of the set (1 or 2), malus events only, else null
 */
public record LiveEventDto(
        String id,
        Integer sequence,
        Long ts,
        Side team,
        LivePlayerDto player,
        LiveActionDto action,
        LiveTrajectoryDto trajectory,
        Side scoredFor,
        Integer malusAmount
) {}
