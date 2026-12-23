package vasconcelos.volleymatch.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vasconcelos.volleymatch.model.match.Match;
import vasconcelos.volleymatch.model.user.AppUser;

import java.util.List;

public interface MatchRepository extends JpaRepository<Match, String> {
    List<Match> findByTeamIdAndUser(Long teamId, AppUser user);
}
