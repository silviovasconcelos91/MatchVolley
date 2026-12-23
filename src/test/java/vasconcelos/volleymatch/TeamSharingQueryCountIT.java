package vasconcelos.volleymatch;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** MV-006: {@code access} and {@code recordedBy} cost no query per team or per match. */
class TeamSharingQueryCountIT extends TeamSharingITSupport {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Statistics statistics;

    @BeforeEach
    void enableStatistics() {
        statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
    }

    @AfterEach
    void disableStatistics() {
        statistics.setStatisticsEnabled(false);
    }

    @Test
    void should_run_same_number_of_queries_when_matches_have_more_authors() {
        savedMatch(teamId, 3L, owner);
        long oneAuthor = queriesOf("/teams/" + teamId + "/matches", owner);

        for (Account author : List.of(member, stranger, account("third"))) {
            share(teamId, author);
            savedMatch(teamId, 3L, author);
        }

        assertThat(queriesOf("/teams/" + teamId + "/matches", owner)).isEqualTo(oneAuthor);
    }

    @Test
    void should_run_as_many_queries_for_shared_teams_as_for_own_teams_when_listing_teams() {
        for (int i = 0; i < 3; i++) {
            createTeam("Own " + i, member.token());
            Account otherOwner = account("other-owner");
            assertThat(addMember(createTeam("Shared " + i, otherOwner.token()), stranger.pseudo(), otherOwner)
                    .getStatusCode().value()).isEqualTo(201);
        }

        assertThat(queriesOf("/teams", stranger)).isEqualTo(queriesOf("/teams", member));
    }

    /** Season stats read the sets of each match (one query, as before), but nothing more for its author. */
    @Test
    void should_run_one_query_per_match_when_reading_season_stats_with_several_authors() {
        long playerId = createPlayer("Dupont", List.of(teamId), owner);
        String path = "/players/" + playerId + "/season-stats?teamId=" + teamId;
        savedMatch(teamId, playerId, owner);
        long oneMatch = queriesOf(path, owner);

        for (Account author : List.of(member, stranger)) {
            share(teamId, author);
            savedMatch(teamId, playerId, author);
        }

        assertThat(queriesOf(path, owner)).isEqualTo(oneMatch + 2);
    }

    private long queriesOf(String path, Account account) {
        statistics.clear();
        assertOk(get(path, account));
        return statistics.getPrepareStatementCount();
    }
}
