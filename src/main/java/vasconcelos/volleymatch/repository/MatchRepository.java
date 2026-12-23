package vasconcelos.volleymatch.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vasconcelos.volleymatch.model.match.Match;
import vasconcelos.volleymatch.model.user.AppUser;

import java.util.List;
import java.util.Optional;

public interface MatchRepository extends JpaRepository<Match, String> {

    /** Fetches the accounts too: they are eager and would otherwise cost one query per distinct account. */
    @Query("""
            SELECT m FROM Match m JOIN FETCH m.user LEFT JOIN FETCH m.recordedBy
            WHERE m.teamId = :teamId AND m.user = :user
            """)
    List<Match> findByTeamIdAndUser(@Param("teamId") Long teamId, @Param("user") AppUser user);

    /** Does not check who asks: go through {@code TeamAccessService#requireOwnedMatchForUpdate}. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM Match m WHERE m.id = :id")
    Optional<Match> findByIdForUpdate(@Param("id") String id);
}
