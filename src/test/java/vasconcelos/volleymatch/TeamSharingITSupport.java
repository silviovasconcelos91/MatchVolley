package vasconcelos.volleymatch;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vasconcelos.volleymatch.dto.auth.LoginRequest;
import vasconcelos.volleymatch.dto.auth.RegisterRequest;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;
import vasconcelos.volleymatch.dto.live.SetsWonDto;
import vasconcelos.volleymatch.model.match.Side;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static vasconcelos.volleymatch.LiveSnapshotFixtures.attackPoint;
import static vasconcelos.volleymatch.LiveSnapshotFixtures.set;

/** Accounts, teams and matches created over HTTP, with names unique to each test: the database is shared. */
abstract class TeamSharingITSupport extends LiveSessionITSupport {

    protected static final JsonMapper JSON = JsonMapper.builder().build();

    protected record Account(UUID id, String email, String pseudo, String token) {}

    protected Account owner;
    protected Account member;
    protected Account stranger;
    protected Long teamId;

    @BeforeEach
    void createAccountsAndTeam() {
        owner = account("owner");
        member = account("member");
        stranger = account("stranger");
        teamId = createTeam("Les Lynx", owner.token());
    }

    protected static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 12);
    }

    protected Account account(String prefix) {
        String pseudo = unique(prefix);
        String email = pseudo + "@test.com";
        ResponseEntity<String> created = restTemplate.postForEntity("/api/v1/auth:register",
                new RegisterRequest(email, pseudo, PASSWORD), String.class);
        UUID id = UUID.fromString(data(created).get("id").asString());
        return new Account(id, email, pseudo, registerAndLogin(email, pseudo));
    }

    protected String login(String email) {
        return data(restTemplate.postForEntity("/api/v1/auth:login", new LoginRequest(email, PASSWORD), String.class))
                .get("accessToken").asString();
    }

    protected ResponseEntity<String> call(HttpMethod method, String path, Object body, Account account) {
        HttpHeaders headers = bearer(account.token());
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange("/api/v1" + path, method, new HttpEntity<>(body, headers), String.class);
    }

    protected ResponseEntity<String> get(String path, Account account) {
        return call(HttpMethod.GET, path, null, account);
    }

    protected ResponseEntity<String> delete(String path, Account account) {
        return call(HttpMethod.DELETE, path, null, account);
    }

    protected static JsonNode data(ResponseEntity<String> response) {
        return JSON.readTree(response.getBody()).get("data");
    }

    /** Status and envelope together: every error of the API has a null data and its own status in the body. */
    protected static void assertError(ResponseEntity<String> response, HttpStatus status) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        JsonNode body = JSON.readTree(response.getBody());
        assertThat(body.get("data").isNull()).isTrue();
        assertThat(body.get("status").asInt()).isEqualTo(status.value());
        assertThat(body.get("message").asString()).isNotBlank();
    }

    protected static void assertOk(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    protected static void assertCreated(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    /** A member with the rights every member had in MV-006. */
    protected ResponseEntity<String> addMember(Long team, String pseudo, Account caller) {
        return addMember(team, pseudo, "RECORDER", caller);
    }

    protected ResponseEntity<String> addMember(Long team, String pseudo, String role, Account caller) {
        Map<String, String> body = new HashMap<>();
        body.put("pseudo", pseudo);
        body.put("role", role);
        return call(HttpMethod.POST, "/teams/" + team + ":addMember", body, caller);
    }

    protected void share(Long team, Account with, String role) {
        assertCreated(addMember(team, with.pseudo(), role, owner));
    }

    protected ResponseEntity<String> changeRole(Long team, Account target, String role, Account caller) {
        return call(HttpMethod.PATCH, "/teams/" + team + "/members/" + target.id(), "{\"role\":\"" + role + "\"}", caller);
    }

    protected List<String> memberRoles(Long team) {
        return data(get("/teams/" + team + "/members", owner)).valueStream()
                .map(m -> m.get("pseudo").asString() + ":" + m.get("role").asString()).toList();
    }

    protected void share(Long team, Account with) {
        assertCreated(addMember(team, with.pseudo(), owner));
    }

    protected ResponseEntity<String> removeMember(Long team, Account target, Account caller) {
        return delete("/teams/" + team + "/members/" + target.id(), caller);
    }

    protected ResponseEntity<String> leave(Long team, Account account) {
        return delete("/teams/" + team + "/members/me", account);
    }

    protected List<String> memberPseudos(Long team) {
        return data(get("/teams/" + team + "/members", owner)).valueStream()
                .map(m -> m.get("pseudo").asString()).toList();
    }

    protected Long createPlayer(String name, List<Long> teamIds, Account account) {
        ResponseEntity<String> created = call(HttpMethod.POST, "/players",
                "{\"name\":\"" + name + "\",\"numero\":7,\"roles\":[\"R4\"],\"teamIds\":" + teamIds + "}", account);
        assertCreated(created);
        return data(created).get("id").asLong();
    }

    /** One set, one attack point of {@code playerId}. */
    protected static LiveStatsRequest match(String matchId, Long team, long playerId, UUID liveSessionId) {
        return new LiveStatsRequest(matchId, team, "Les Lynx", "Les Lynx vs Grenoble", "home",
                Instant.parse("2026-11-05T19:00:00Z"), new SetsWonDto(1, 0),
                List.of(set(1, Side.mine, List.of(attackPoint(1, playerId, 7, "Dupont")))), liveSessionId);
    }

    protected ResponseEntity<String> save(LiveStatsRequest match, Account account) {
        return call(HttpMethod.POST, "/matches/" + match.matchId() + "/live-stats", match, account);
    }

    protected String savedMatch(Long team, long playerId, Account account) {
        String matchId = unique("match");
        assertCreated(save(match(matchId, team, playerId, null), account));
        return matchId;
    }

    protected ResponseEntity<String> startLive(Long team, Account account) {
        return call(HttpMethod.POST, "/live-sessions",
                "{\"teamId\":" + team + ",\"title\":\"Les Lynx vs Grenoble\",\"venue\":\"home\"}", account);
    }

    protected JsonNode startedLive(Long team, Account account) {
        ResponseEntity<String> created = startLive(team, account);
        assertCreated(created);
        return data(created);
    }

    protected ResponseEntity<String> sendSnapshot(String sessionId, long revision, Account account) {
        return call(HttpMethod.PUT, "/live-sessions/" + sessionId + "/snapshot",
                Map.of("revision", revision, "payload", LiveSnapshotFixtures.simpleSnapshot()), account);
    }

    protected ResponseEntity<String> showNames(String sessionId, Account account) {
        return call(HttpMethod.PATCH, "/live-sessions/" + sessionId, "{\"showPlayerNames\":true}", account);
    }

    protected ResponseEntity<String> end(String sessionId, Account account) {
        return call(HttpMethod.POST, "/live-sessions/" + sessionId + ":end", null, account);
    }

    protected ResponseEntity<String> publicView(JsonNode session, String etag) {
        HttpHeaders headers = new HttpHeaders();
        if (etag != null) {
            headers.setIfNoneMatch(etag);
        }
        return restTemplate.exchange("/api/v1/public/live/" + session.get("code").asString(), HttpMethod.GET,
                new HttpEntity<>(headers), String.class);
    }

    /** Status seen by the public overlay. */
    protected String publicStatus(JsonNode session) {
        return data(publicView(session, null)).get("status").asString();
    }
}
