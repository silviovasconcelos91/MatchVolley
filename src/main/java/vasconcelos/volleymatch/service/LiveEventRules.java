package vasconcelos.volleymatch.service;

import vasconcelos.volleymatch.dto.live.LiveEventDto;
import vasconcelos.volleymatch.model.match.LiveActionKeys;
import vasconcelos.volleymatch.model.match.Side;

import java.util.List;

/**
 * Semantics of live stats events shared by validation ({@link LiveStatsPayloadValidator}), score restitution
 * ({@link LiveSetReplay}, used by {@link LivePublicViewService} and {@link LiveStatsAnalysisService}) and player stats
 * ({@link LiveStatsAnalysisService}, {@link PlayerService}). The scoring rule itself is
 * {@link vasconcelos.volleymatch.model.match.ActionCategory#scoredFor}.
 */
public final class LiveEventRules {

    private LiveEventRules() {
    }

    /**
     * A timeout is a neutral event without player: it never scores and is excluded from action stats.
     */
    public static boolean isTimeout(LiveEventDto event) {
        return event != null && event.action() != null && LiveActionKeys.TIMEOUT.equals(event.action().key());
    }

    /**
     * A malus is a start-of-set handicap without player: {@code team} starts the set at {@code -malusAmount}.
     * It is not a point and is excluded from action stats.
     */
    public static boolean isMalus(LiveEventDto event) {
        return event != null && event.action() != null && LiveActionKeys.MALUS.equals(event.action().key());
    }

    /**
     * Action of one of my players, the only events attributed to a player by the analysis and the season stats.
     * Timeouts and malus are team events: a player they carry (rows stored before the write path rejected it) is
     * ignored rather than counted as an action of that player.
     */
    public static boolean isMyPlayerAction(LiveEventDto event) {
        return event != null
                && event.team() == Side.mine
                && event.player() != null
                && event.player().id() != null
                && !isTimeout(event)
                && !isMalus(event);
    }

    /**
     * JSON value of a side for the output DTOs, which stay {@code String} for now (MV-005, hypothesis H2): the
     * constant name, i.e. exactly what Jackson writes for the enum.
     */
    public static String nameOf(Side side) {
        return side == null ? null : side.name();
    }

    /**
     * Malus points deducted from {@code team} in a set (0 without malus). Both write paths (snapshot PUT and
     * final POST) are validated, so a malus precedes every scoring event: this is the team's start-of-set
     * score (negated), whatever the order of the list.
     */
    public static int malusOf(List<LiveEventDto> events, Side team) {
        if (events == null) {
            return 0;
        }
        int total = 0;
        for (LiveEventDto event : events) {
            if (isMalus(event) && team == event.team() && event.malusAmount() != null) {
                total += event.malusAmount();
            }
        }
        return total;
    }
}
