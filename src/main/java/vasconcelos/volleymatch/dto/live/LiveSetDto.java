package vasconcelos.volleymatch.dto.live;

import vasconcelos.volleymatch.model.match.Side;

import java.util.List;

public record LiveSetDto(
        Integer setNumber,
        Integer scoreTeam,
        Integer scoreOpp,
        Side wonBy,
        List<LiveEventDto> events
) {}
