package vasconcelos.volleymatch.dto.team;

import vasconcelos.volleymatch.model.team.TeamRole;

/** @param role optional: the member is a {@link TeamRole#VIEWER} without it */
public record AddTeamMemberRequest(
        String pseudo,
        TeamRole role
) {}
