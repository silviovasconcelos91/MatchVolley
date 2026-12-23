package vasconcelos.volleymatch.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vasconcelos.volleymatch.model.team.Team;
import vasconcelos.volleymatch.model.user.AppUser;

import java.util.List;

public interface TeamRepository extends JpaRepository<Team, Long> {

    @Query("SELECT t FROM Team t WHERE t.id IN :ids AND t.user = :user")
    List<Team> findAllByIdInAndUser(@Param("ids") List<Long> ids, @Param("user") AppUser user);

    List<Team> findAllByUserOrderById(AppUser user);
}
