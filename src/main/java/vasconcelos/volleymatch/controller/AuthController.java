package vasconcelos.volleymatch.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vasconcelos.volleymatch.dto.auth.AuthResponse;
import vasconcelos.volleymatch.dto.auth.LoginRequest;
import vasconcelos.volleymatch.dto.auth.RefreshRequest;
import vasconcelos.volleymatch.dto.auth.RegisterRequest;
import vasconcelos.volleymatch.dto.auth.ResendVerificationRequest;
import vasconcelos.volleymatch.dto.auth.UserResponse;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.common.ApiResponses;
import vasconcelos.volleymatch.service.AuthService;
import vasconcelos.volleymatch.service.EmailVerificationService;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final EmailVerificationService emailVerificationService;

    @PostMapping("/auth:register")
    public ResponseEntity<ApiResponse<UserResponse>> register(@RequestBody RegisterRequest request) {
        UserResponse user = authService.register(request);
        return ApiResponses.created(user, "User registered. Check your email to verify your account.");
    }

    @PostMapping("/auth:login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@RequestBody LoginRequest request) {
        AuthResponse auth = authService.login(request);
        return ApiResponses.ok(auth, "Login successful");
    }

    @PostMapping("/auth:refresh")
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(@RequestBody RefreshRequest request) {
        AuthResponse auth = authService.refresh(request.refreshToken());
        return ApiResponses.ok(auth, "Token refreshed");
    }

    @PostMapping("/auth:logout")
    public ResponseEntity<ApiResponse<Void>> logout(@RequestBody RefreshRequest request) {
        authService.logout(request.refreshToken());
        return ApiResponses.ok(null, "Logged out");
    }

    @GetMapping("/auth:verify")
    public ResponseEntity<ApiResponse<Void>> verify(@RequestParam UUID token) {
        emailVerificationService.verify(token);
        return ApiResponses.ok(null, "Email verified successfully");
    }

    @PostMapping("/auth:resend-verification")
    public ResponseEntity<ApiResponse<Void>> resendVerification(
            @RequestBody ResendVerificationRequest request) {
        emailVerificationService.resendVerification(request.email());
        return ApiResponses.ok(null, "If this account is awaiting verification, an email has been sent");
    }
}