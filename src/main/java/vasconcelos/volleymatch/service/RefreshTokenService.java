package vasconcelos.volleymatch.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vasconcelos.volleymatch.exception.ConflictException;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.model.user.RefreshToken;
import vasconcelos.volleymatch.repository.RefreshTokenRepository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Single-use refresh tokens. Only their SHA-256 is stored: the raw value exists in the response to the client alone.
 * No salt nor slow hash is needed, the token being random (UUID v4) and not a password.
 */
@Service
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final long refreshTokenExpirationMs;

    public RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            @Value("${app.jwt.refresh-token-expiration}") long refreshTokenExpirationMs) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.refreshTokenExpirationMs = refreshTokenExpirationMs;
    }

    /** @param value raw token for the client, not stored */
    public record IssuedToken(String value, AppUser user) {}

    @Transactional
    public IssuedToken create(AppUser user) {
        String value = UUID.randomUUID().toString();
        refreshTokenRepository.save(RefreshToken.builder()
                .token(hash(value))
                .user(user)
                .expiresAt(LocalDateTime.now().plusSeconds(refreshTokenExpirationMs / 1000))
                .build());
        return new IssuedToken(value, user);
    }

    @Transactional
    public IssuedToken rotate(String tokenValue) {
        RefreshToken existing = findValid(tokenValue);
        existing.setRevoked(true);
        refreshTokenRepository.save(existing);
        return create(existing.getUser());
    }

    @Transactional
    public void revoke(String tokenValue) {
        RequestChecks.require(tokenValue, "refreshToken");
        refreshTokenRepository.findByToken(hash(tokenValue)).ifPresent(t -> {
            t.setRevoked(true);
            refreshTokenRepository.save(t);
        });
    }

    private RefreshToken findValid(String tokenValue) {
        RequestChecks.require(tokenValue, "refreshToken");
        RefreshToken token = refreshTokenRepository.findByToken(hash(tokenValue))
                .orElseThrow(() -> new ConflictException("Refresh token not found"));
        if (token.isRevoked()) throw new ConflictException("Refresh token revoked");
        if (token.getExpiresAt().isBefore(LocalDateTime.now()))
            throw new ConflictException("Refresh token expired");
        return token;
    }

    /** Must stay identical to the hash applied to existing rows by migration V10. */
    private static String hash(String tokenValue) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(tokenValue.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is mandatory on every Java platform", e);
        }
    }
}
