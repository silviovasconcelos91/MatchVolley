package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import vasconcelos.volleymatch.dto.auth.AuthResponse;
import vasconcelos.volleymatch.dto.auth.LoginRequest;
import vasconcelos.volleymatch.dto.auth.RegisterRequest;
import vasconcelos.volleymatch.dto.auth.UserResponse;
import vasconcelos.volleymatch.exception.ConflictException;
import vasconcelos.volleymatch.exception.EmailNotVerifiedException;
import vasconcelos.volleymatch.mapper.UserMapper;
import vasconcelos.volleymatch.model.user.AppUser;
import vasconcelos.volleymatch.repository.AppUserRepository;
import vasconcelos.volleymatch.service.AuthService;
import vasconcelos.volleymatch.service.EmailVerificationService;
import vasconcelos.volleymatch.service.JwtService;
import vasconcelos.volleymatch.service.RefreshTokenService;
import vasconcelos.volleymatch.service.RefreshTokenService.IssuedToken;
import vasconcelos.volleymatch.service.ResendEmailService;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock private AppUserRepository appUserRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtService jwtService;
    @Mock private RefreshTokenService refreshTokenService;
    @Mock private AuthenticationManager authenticationManager;
    @Mock private UserMapper userMapper;
    @Mock private EmailVerificationService emailVerificationService;
    @Mock private ResendEmailService resendEmailService;

    @InjectMocks
    private AuthService authService;

    @Test
    void should_registerUserAndSendVerificationEmail_when_emailAndPseudoAreNew() {
        RegisterRequest req = new RegisterRequest("new@test.com", "newuser", "password123");
        AppUser saved = AppUser.builder().email("new@test.com").pseudo("newuser").password("hashed").build();
        UserResponse expected = new UserResponse(UUID.randomUUID(), "new@test.com", "newuser");
        when(appUserRepository.existsByEmail("new@test.com")).thenReturn(false);
        when(appUserRepository.existsByPseudo("newuser")).thenReturn(false);
        when(passwordEncoder.encode("password123")).thenReturn("hashed");
        when(appUserRepository.save(any())).thenReturn(saved);
        when(userMapper.toResponse(saved)).thenReturn(expected);
        when(resendEmailService.isEnabled()).thenReturn(true);

        UserResponse result = authService.register(req);

        assertThat(result.email()).isEqualTo("new@test.com");
        verify(appUserRepository).save(any());
        verify(emailVerificationService).sendVerification(saved);
    }

    /** MV-006 (CRIT-003): "coach " and "coach" would look the same to the owner who adds a member by pseudo. */
    @Test
    void should_remove_spaces_around_pseudo_when_registering() {
        ArgumentCaptor<AppUser> saved = ArgumentCaptor.forClass(AppUser.class);
        when(appUserRepository.save(saved.capture())).thenAnswer(call -> call.getArgument(0));

        authService.register(new RegisterRequest("spaces@test.com", "  coach lynx ", "password123"));

        assertThat(saved.getValue().getPseudo()).isEqualTo("coach lynx");
        verify(appUserRepository).existsByPseudo("coach lynx");
    }

    @Test
    void should_throwConflict_when_emailAlreadyExists() {
        when(appUserRepository.existsByEmail("existing@test.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("existing@test.com", "user", "password123")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Email");
    }

    @Test
    void should_throwConflict_when_pseudoAlreadyExists() {
        when(appUserRepository.existsByEmail("new@test.com")).thenReturn(false);
        when(appUserRepository.existsByPseudo("taken")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("new@test.com", "taken", "password123")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Pseudo");
    }

    @Test
    void should_returnTokens_when_loginWithVerifiedEmail() {
        AppUser user = AppUser.builder()
                .email("user@test.com").pseudo("user").password("hashed")
                .emailVerified(true)
                .build();
        when(appUserRepository.findByEmail("user@test.com")).thenReturn(Optional.of(user));
        when(jwtService.generateToken(user)).thenReturn("access-jwt");
        when(refreshTokenService.create(user)).thenReturn(new IssuedToken("refresh-uuid", user));

        AuthResponse result = authService.login(new LoginRequest("user@test.com", "password123"));

        assertThat(result.accessToken()).isEqualTo("access-jwt");
        assertThat(result.refreshToken()).isEqualTo("refresh-uuid");
        verify(authenticationManager).authenticate(any(UsernamePasswordAuthenticationToken.class));
    }

    @Test
    void should_throwEmailNotVerified_when_loginWithUnverifiedEmail() {
        AppUser user = AppUser.builder()
                .email("user@test.com").pseudo("user").password("hashed")
                .emailVerified(false)
                .build();
        when(appUserRepository.findByEmail("user@test.com")).thenReturn(Optional.of(user));
        doThrow(new EmailNotVerifiedException("Please verify your email before logging in"))
                .when(emailVerificationService).attemptResendOnLogin(user);

        assertThatThrownBy(() -> authService.login(new LoginRequest("user@test.com", "password123")))
                .isInstanceOf(EmailNotVerifiedException.class)
                .hasMessageContaining("verify your email");
    }

    @Test
    void should_throwException_when_loginCredentialsAreInvalid() {
        when(authenticationManager.authenticate(any()))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("user@test.com", "wrong")))
                .isInstanceOf(BadCredentialsException.class);
    }
}