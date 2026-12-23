package vasconcelos.volleymatch.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vasconcelos.volleymatch.dto.auth.AuthResponse;
import vasconcelos.volleymatch.dto.auth.LoginRequest;
import vasconcelos.volleymatch.dto.auth.RegisterRequest;
import vasconcelos.volleymatch.dto.auth.UserResponse;
import vasconcelos.volleymatch.exception.BadRequestException;
import vasconcelos.volleymatch.exception.ConflictException;
import vasconcelos.volleymatch.exception.EmailNotVerifiedException;
import vasconcelos.volleymatch.mapper.UserMapper;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.AppUserRepository;
import vasconcelos.volleymatch.service.RefreshTokenService.IssuedToken;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AuthService {

    static final int MAX_PSEUDO_LENGTH = 100;
    private static final int MIN_PASSWORD_CHARS = 8;
    /** BCrypt limit: bytes beyond it cannot be hashed. */
    private static final int MAX_PASSWORD_BYTES = 72;
    /** Typo guard only: the verification email is the real check. */
    private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final AuthenticationManager authenticationManager;
    private final UserMapper userMapper;
    private final EmailVerificationService emailVerificationService;
    private final ResendEmailService resendEmailService;

    @Transactional
    public UserResponse register(RegisterRequest request) {
        // Spaces around a pseudo are invisible: they would make two accounts look the same.
        String pseudo = request.pseudo() == null ? null : request.pseudo().strip();
        validateRegistration(request, pseudo);
        if (appUserRepository.existsByEmail(request.email()))
            throw new ConflictException("Email already in use");
        if (appUserRepository.existsByPseudo(pseudo))
            throw new ConflictException("Pseudo already in use");
        AppUser user = AppUser.builder()
                .email(request.email())
                .pseudo(pseudo)
                .password(passwordEncoder.encode(request.password()))
                .build();
        AppUser saved = appUserRepository.save(user);
        if (!resendEmailService.isEnabled()) {
            saved.setEmailVerified(true);
            appUserRepository.save(saved);
        } else {
            emailVerificationService.sendVerification(saved);
        }
        return userMapper.toResponse(saved);
    }

    /** An unverified account gets a 403 after a new link is emailed: the exception must not roll that link back. */
    @Transactional(noRollbackFor = EmailNotVerifiedException.class)
    public AuthResponse login(LoginRequest request) {
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.email(), request.password()));
        AppUser user = appUserRepository.findByEmail(request.email()).orElseThrow();
        if (!user.isEmailVerified()) {
            emailVerificationService.attemptResendOnLogin(user);
        }
        String accessToken = jwtService.generateToken(user);
        IssuedToken refreshToken = refreshTokenService.create(user);
        return new AuthResponse(accessToken, refreshToken.value());
    }

    public AuthResponse refresh(String refreshTokenValue) {
        IssuedToken newToken = refreshTokenService.rotate(refreshTokenValue);
        String accessToken = jwtService.generateToken(newToken.user());
        return new AuthResponse(accessToken, newToken.value());
    }

    public void logout(String refreshTokenValue) {
        refreshTokenService.revoke(refreshTokenValue);
    }

    public AppUser getCurrentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return appUserRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalStateException("Authenticated user not found"));
    }

    private static void validateRegistration(RegisterRequest request, String pseudo) {
        String email = request.email();
        if (email == null || email.length() > RequestChecks.MAX_TEXT_LENGTH || !EMAIL.matcher(email).matches()) {
            throw new BadRequestException("email must be a valid address");
        }
        RequestChecks.requireText(pseudo, "pseudo", MAX_PSEUDO_LENGTH);
        String password = request.password();
        if (password == null || password.length() < MIN_PASSWORD_CHARS
                || password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new BadRequestException("password must be between " + MIN_PASSWORD_CHARS + " characters and "
                    + MAX_PASSWORD_BYTES + " bytes");
        }
    }
}
