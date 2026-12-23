package vasconcelos.volleymatch.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vasconcelos.volleymatch.repository.RefreshTokenRepository;

import java.time.LocalDateTime;

/**
 * Hourly purge of refresh tokens that can no longer be used. Each refresh revokes a row and creates another, every
 * two minutes per active client.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefreshTokenCleanupJob {

    private final RefreshTokenRepository refreshTokenRepository;

    @Scheduled(cron = "0 30 * * * *")
    @Transactional
    public void purgeDeadTokens() {
        int deleted = refreshTokenRepository.deleteRevokedOrExpired(LocalDateTime.now());
        if (deleted > 0) {
            log.info("Purged {} dead refresh token(s)", deleted);
        }
    }
}
