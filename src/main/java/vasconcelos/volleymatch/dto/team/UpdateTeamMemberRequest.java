package vasconcelos.volleymatch.dto.team;

import vasconcelos.volleymatch.model.team.TeamRole;

public record UpdateTeamMemberRequest(
        TeamRole role
) {}
