package vasconcelos.volleymatch.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vasconcelos.volleymatch.exception.EmailNotVerifiedException;
import vasconcelos.volleymatch.exception.TokenExpiredException;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.model.user.EmailVerificationToken;
import vasconcelos.volleymatch.repository.AppUserRepository;
import vasconcelos.volleymatch.repository.EmailVerificationTokenRepository;

import java.time.LocalDateTime;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class EmailVerificationService {

    private static final int COOLDOWN_HOURS = 1;

    private final EmailVerificationTokenRepository tokenRepository;
    private final AppUserRepository appUserRepository;
    private final ResendEmailService resendEmailService;
    private final String baseUrl;

    public EmailVerificationService(
            EmailVerificationTokenRepository tokenRepository,
            AppUserRepository appUserRepository,
            ResendEmailService resendEmailService,
            @Value("${app.base-url}") String baseUrl) {
        this.tokenRepository = tokenRepository;
        this.appUserRepository = appUserRepository;
        this.resendEmailService = resendEmailService;
        this.baseUrl = baseUrl;
    }

    @Transactional
    public void sendVerification(AppUser user) {
        renewAndSend(tokenRepository.findByUser(user)
                .orElseGet(() -> EmailVerificationToken.builder().user(user).build()));
    }

    @Transactional
    public void verify(UUID tokenValue) {
        EmailVerificationToken token = tokenRepository.findByToken(tokenValue)
                .orElseThrow(() -> new NoSuchElementException("Verification token not found"));
        if (token.isVerified()) return;
        if (token.getExpiresAt().isBefore(LocalDateTime.now()))
            throw new TokenExpiredException("Verification link expired. Request a new one.");
        token.setVerified(true);
        tokenRepository.save(token);
        AppUser user = token.getUser();
        user.setEmailVerified(true);
        appUserRepository.save(user);
    }

    /**
     * Sends a new link when the account exists, is unverified and out of cooldown. Silent otherwise: this public
     * endpoint must not tell whether an email has an account.
     */
    @Transactional
    public void resendVerification(String email) {
        appUserRepository.findByEmail(email)
                .filter(user -> !user.isEmailVerified())
                .filter(user -> tokenRepository.findByUser(user).filter(this::isInCooldown).isEmpty())
                .ifPresent(this::sendVerification);
    }

    /** Always throws: {@code noRollbackFor} keeps the token whose link has just been emailed. */
    @Transactional(noRollbackFor = EmailNotVerifiedException.class)
    public void attemptResendOnLogin(AppUser user) {
        tokenRepository.findByUser(user)
                .filter(token -> !isInCooldown(token))
                .ifPresent(this::renewAndSend);
        throw new EmailNotVerifiedException("Please verify your email before logging in");
    }

    /**
     * When the email cannot be sent, a link already received stays valid and no cooldown starts, so the user can
     * retry at once.
     */
    private void renewAndSend(EmailVerificationToken token) {
        UUID newValue = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        boolean sent = resendEmailService.sendVerificationEmail(token.getUser().getEmail(), buildLink(newValue));
        if (sent || token.getToken() == null) {
            token.setToken(newValue);
            token.setExpiresAt(now.plusHours(24));
            token.setLastSentAt(sent ? now : now.minusHours(COOLDOWN_HOURS));
            tokenRepository.save(token);
        }
    }

    private String buildLink(UUID tokenValue) {
        return baseUrl + "/api/v1/auth:verify?token=" + tokenValue;
    }

    private boolean isInCooldown(EmailVerificationToken token) {
        return token.getLastSentAt().isAfter(LocalDateTime.now().minusHours(COOLDOWN_HOURS));
    }
}
