package vasconcelos.volleymatch.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vasconcelos.volleymatch.model.match.MatchLiveSession;
import vasconcelos.volleymatch.model.user.AppUser;

import java.util.List;
import java.util.Optional;

/** The match and its accounts are eager: fetched in the same query instead of one or more queries per match. */
public interface MatchLiveSessionRepository extends JpaRepository<MatchLiveSession, Long> {

    /** Does not check who asks: go through {@code TeamAccessService#requireLiveStats}. */
    @Query("""
            SELECT s FROM MatchLiveSession s JOIN FETCH s.match m JOIN FETCH m.user LEFT JOIN FETCH m.recordedBy
            WHERE m.id = :matchId
            """)
    Optional<MatchLiveSession> findByMatchId(@Param("matchId") String matchId);

    @Query("""
            SELECT s FROM MatchLiveSession s JOIN FETCH s.match m JOIN FETCH m.user LEFT JOIN FETCH m.recordedBy
            WHERE m.teamId = :teamId AND m.user = :user
            """)
    List<MatchLiveSession> findByMatch_TeamIdAndMatch_User(@Param("teamId") Long teamId, @Param("user") AppUser user);
}
