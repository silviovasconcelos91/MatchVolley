package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import vasconcelos.volleymatch.dto.auth.RefreshRequest;
import vasconcelos.volleymatch.repository.AppUserRepository;
import vasconcelos.volleymatch.service.RefreshTokenCleanupJob;
import vasconcelos.volleymatch.service.RefreshTokenService;

import static org.assertj.core.api.Assertions.assertThat;

class RefreshTokenCleanupJobIT extends BaseIT {

    @Autowired
    private RefreshTokenCleanupJob job;
    @Autowired
    private RefreshTokenService refreshTokenService;
    @Autowired
    private AppUserRepository appUserRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void should_delete_only_revoked_and_expired_tokens_when_purging() {
        jdbcTemplate.update("DELETE FROM refresh_tokens");
        var user = appUserRepository.findByEmail("it_user@test.com").orElseThrow();
        refreshTokenService.create(user);
        jdbcTemplate.update("UPDATE refresh_tokens SET expires_at = expires_at - interval '60 days'");
        refreshTokenService.revoke(refreshTokenService.create(user).value());
        String valid = refreshTokenService.create(user).value();

        job.purgeDeadTokens();

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM refresh_tokens", Long.class)).isEqualTo(1);
        assertThat(restTemplate.postForEntity("/api/v1/auth:refresh", new RefreshRequest(valid), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
