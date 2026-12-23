package vasconcelos.volleymatch.service;

import org.springframework.stereotype.Component;
import vasconcelos.volleymatch.dto.live.LiveActionDto;
import vasconcelos.volleymatch.dto.live.LiveEventDto;
import vasconcelos.volleymatch.dto.live.LiveSetDto;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;
import vasconcelos.volleymatch.exception.BadRequestException;
import vasconcelos.volleymatch.model.match.ActionCategory;
import vasconcelos.volleymatch.model.match.Side;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static vasconcelos.volleymatch.service.LiveEventRules.isMalus;
import static vasconcelos.volleymatch.service.LiveEventRules.isTimeout;

/**
 * Structural validation of a {@link LiveStatsRequest} according to docs/live-stats-api-contract.md.
 * Values outside the closed vocabularies ({@code team}, {@code scoredFor}, {@code wonBy}, {@code action.category},
 * {@code poste}) are already rejected by JSON deserialization (enums, 400 from {@code GlobalExceptionHandler}): this
 * validator only sees null or known values.
 */
@Component
public class LiveStatsPayloadValidator {

    /** Accepted {@code venue} values, shared with {@link LiveSessionService} (venue is not an enum yet). */
    static final Set<String> VENUES = Set.of("home", "away");
    /**
     * Sanity bound, not a volleyball rule: a set ended tied (time-limited tournament) counts for nobody, so a
     * match can go past 5 sets (front: no cap on NEXT_SET). 10 = 5 decisive sets + 5 tied sets.
     */
    private static final int MAX_SETS = 10;
    private static final Set<Integer> MALUS_AMOUNTS = Set.of(1, 2);

    public void validate(LiveStatsRequest payload) {
        if (payload == null) {
            throw new BadRequestException("payload is required");
        }
        if (payload.venue() != null && !VENUES.contains(payload.venue())) {
            throw new BadRequestException("venue must be 'home' or 'away'");
        }
        if (payload.sets() == null) {
            throw new BadRequestException("sets is required");
        }
        if (payload.sets().size() > MAX_SETS) {
            throw new BadRequestException("a match has at most " + MAX_SETS + " sets");
        }
        Set<Integer> setNumbers = new HashSet<>();
        for (LiveSetDto set : payload.sets()) {
            validateSet(set, setNumbers);
        }
    }

    /**
     * Final match submission: same rules as a snapshot, plus the fields a stored match cannot do without (a snapshot
     * may still miss them while the match is being played).
     */
    public void validateFinal(LiveStatsRequest payload) {
        validate(payload);
        RequestChecks.requireText(payload.matchId(), "matchId");
        RequestChecks.require(payload.teamId(), "teamId");
        // Blank accepted: older teams may have a blank name, and no route renames them.
        RequestChecks.require(payload.teamName(), "teamName");
        RequestChecks.requireMaxLength(payload.teamName(), "teamName", RequestChecks.MAX_TEXT_LENGTH);
        RequestChecks.requireMaxLength(payload.title(), "title", RequestChecks.MAX_TEXT_LENGTH);
        RequestChecks.require(payload.recordedAt(), "recordedAt");
        if (payload.setsWon() == null || payload.setsWon().mine() == null || payload.setsWon().opp() == null) {
            throw new BadRequestException("setsWon.mine and setsWon.opp are required");
        }
        for (LiveSetDto set : payload.sets()) {
            if (set.scoreTeam() == null || set.scoreOpp() == null) {
                throw new BadRequestException("set " + set.setNumber() + ": scoreTeam and scoreOpp are required");
            }
        }
    }

    private void validateSet(LiveSetDto set, Set<Integer> setNumbers) {
        if (set == null) {
            throw new BadRequestException("set must not be null");
        }
        Integer setNumber = set.setNumber();
        if (setNumber == null || setNumber < 1 || setNumber > MAX_SETS) {
            throw new BadRequestException("setNumber must be between 1 and " + MAX_SETS);
        }
        if (!setNumbers.add(setNumber)) {
            throw new BadRequestException("duplicate setNumber " + setNumber);
        }
        // wonBy: null or a Side, anything else was rejected by deserialization.
        if (set.events() == null) {
            throw new BadRequestException("set " + setNumber + ": events is required");
        }
        for (LiveEventDto event : set.events()) {
            validateEvent(setNumber, event);
        }
        validateMalusPlacement(setNumber, set.events());
    }

    /**
     * At most one malus per team, each one strictly before the first scoring event of the set. Order is
     * evaluated on {@code sequence}, not on the position in the list. Events are already individually valid.
     */
    private void validateMalusPlacement(int setNumber, List<LiveEventDto> events) {
        Integer firstScoringSequence = null;
        for (LiveEventDto event : events) {
            if (event.scoredFor() != null
                    && (firstScoringSequence == null || event.sequence() < firstScoringSequence)) {
                firstScoringSequence = event.sequence();
            }
        }
        Set<Side> penalizedTeams = new HashSet<>();
        for (LiveEventDto event : events) {
            if (!isMalus(event)) {
                continue;
            }
            String where = "set " + setNumber + ": event " + event.sequence() + ": ";
            if (!penalizedTeams.add(event.team())) {
                throw new BadRequestException(where + "at most one malus per team and per set");
            }
            if (firstScoringSequence != null && event.sequence() >= firstScoringSequence) {
                throw new BadRequestException(where + "malus must come before the first point of the set");
            }
        }
    }

    private void validateEvent(int setNumber, LiveEventDto event) {
        String where = "set " + setNumber + ": ";
        if (event == null) {
            throw new BadRequestException(where + "event must not be null");
        }
        if (event.sequence() == null || event.sequence() < 1) {
            throw new BadRequestException(where + "event sequence must be >= 1");
        }
        where = where + "event " + event.sequence() + ": ";
        if (event.team() == null) {
            throw new BadRequestException(where + "team must be 'mine' or 'opp'");
        }
        LiveActionDto action = event.action();
        if (action == null || action.key() == null || action.category() == null) {
            throw new BadRequestException(where + "action.key and action.category are required");
        }
        if (isMalus(event)) {
            validateMalus(where, event);
            return;
        }
        if (event.malusAmount() != null) {
            throw new BadRequestException(where + "malusAmount is only allowed on a malus event");
        }
        if (action.category() == ActionCategory.malus) {
            throw new BadRequestException(where + "action.category 'malus' requires action.key 'malus'");
        }
        if (isTimeout(event)) {
            validateTimeout(where, event);
            return;
        }
        if (event.player() == null || event.player().jersey() == null) {
            throw new BadRequestException(where + "player.jersey is required");
        }
        if (action.category().scoredFor(event.team()) != event.scoredFor()) {
            throw new BadRequestException(where + "scoredFor inconsistent with action category '" + action.category() + "'");
        }
    }

    private void validateTimeout(String where, LiveEventDto event) {
        if (event.action().category() != ActionCategory.neutral || event.scoredFor() != null) {
            throw new BadRequestException(where + "timeout must have category 'neutral' and scoredFor null");
        }
        if (event.player() != null) {
            throw new BadRequestException(where + "timeout must have player null");
        }
        if (event.trajectory() != null) {
            throw new BadRequestException(where + "timeout must have trajectory null");
        }
    }

    private void validateMalus(String where, LiveEventDto event) {
        if (event.action().category() != ActionCategory.malus) {
            throw new BadRequestException(where + "action.key 'malus' requires action.category 'malus'");
        }
        if (event.player() != null) {
            throw new BadRequestException(where + "malus must have player null");
        }
        if (event.trajectory() != null) {
            throw new BadRequestException(where + "malus must have trajectory null");
        }
        if (event.scoredFor() != null) {
            throw new BadRequestException(where + "malus must have scoredFor null");
        }
        if (event.malusAmount() == null || !MALUS_AMOUNTS.contains(event.malusAmount())) {
            throw new BadRequestException(where + "malusAmount must be 1 or 2");
        }
    }
}
