package vasconcelos.volleymatch.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vasconcelos.volleymatch.model.team.TeamMember;
import vasconcelos.volleymatch.model.user.AppUser;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TeamMemberRepository extends JpaRepository<TeamMember, Long> {

    /** {@code owner} must be the owner of the team, otherwise the answer is false. */
    @Query("""
            SELECT COUNT(m) > 0 FROM TeamMember m
            WHERE m.team.id = :teamId AND m.team.user = :owner AND m.user = :user
            """)
    boolean existsByTeamAndOwnerAndUser(@Param("teamId") Long teamId, @Param("owner") AppUser owner,
                                        @Param("user") AppUser user);

    /** Does not check who asks: call {@code TeamAccessService#requireOwnedTeam} first. */
    @Query("SELECT m FROM TeamMember m JOIN FETCH m.user WHERE m.team.id = :teamId ORDER BY m.joinedAt, m.id")
    List<TeamMember> findAllByTeam(@Param("teamId") Long teamId);

    /** Shared lock: a removal waits for the end of the transaction, other reads and recordings do not. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT m FROM TeamMember m WHERE m.team.id = :teamId AND m.user.id = :userId")
    Optional<TeamMember> findForShare(@Param("teamId") Long teamId, @Param("userId") UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM TeamMember m WHERE m.team.id = :teamId AND m.user.id = :userId")
    Optional<TeamMember> findForUpdate(@Param("teamId") Long teamId, @Param("userId") UUID userId);
}
