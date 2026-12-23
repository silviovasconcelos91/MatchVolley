package vasconcelos.volleymatch.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import vasconcelos.volleymatch.dto.team.CreateTeamRequest;
import vasconcelos.volleymatch.dto.team.TeamDto;
import vasconcelos.volleymatch.dto.team.TeamMemberDto;
import vasconcelos.volleymatch.dto.team.TeamPlayerDto;
import vasconcelos.volleymatch.model.player.Player;
import vasconcelos.volleymatch.model.team.Team;
import vasconcelos.volleymatch.model.team.TeamAccess;
import vasconcelos.volleymatch.model.team.TeamMember;

@Mapper(componentModel = "spring")
public interface TeamMapper {

    @Mapping(target = "access", source = "access")
    TeamDto toDto(Team team, TeamAccess access);

    TeamPlayerDto toPlayerDto(Player player);

    @Mapping(target = "userId", source = "user.id")
    @Mapping(target = "pseudo", source = "user.pseudo")
    TeamMemberDto toMemberDto(TeamMember member);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "players", ignore = true)
    Team toEntity(CreateTeamRequest request);
}
