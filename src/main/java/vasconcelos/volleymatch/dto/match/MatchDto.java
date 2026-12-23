package vasconcelos.volleymatch.dto.match;

import java.time.LocalDate;

/** @param recordedBy pseudo of the account that saved the match, null for matches saved before it was stored */
public record MatchDto(
        String id,
        Long teamId,
        String title,
        Boolean home,
        LocalDate date,
        String result,
        Integer mySets,
        Integer oppSets,
        String recordedBy
) {}
