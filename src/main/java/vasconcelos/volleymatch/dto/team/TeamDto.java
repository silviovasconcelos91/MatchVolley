package vasconcelos.volleymatch.dto.team;

import vasconcelos.volleymatch.model.team.TeamAccess;

import java.util.List;

public record TeamDto(
        Long id,
        String name,
        String city,
        String logoColor,
        List<TeamPlayerDto> players,
        TeamAccess access
) {}
