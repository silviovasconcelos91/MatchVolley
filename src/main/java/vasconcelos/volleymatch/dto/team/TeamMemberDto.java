package vasconcelos.volleymatch.dto.team;

import java.time.Instant;
import java.util.UUID;

public record TeamMemberDto(
        UUID userId,
        String pseudo,
        Instant joinedAt
) {}
