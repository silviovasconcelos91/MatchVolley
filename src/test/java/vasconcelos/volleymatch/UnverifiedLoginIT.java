package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import vasconcelos.volleymatch.dto.auth.LoginRequest;
import vasconcelos.volleymatch.dto.auth.RegisterRequest;
import vasconcelos.volleymatch.service.ResendEmailService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The 403 of an unverified login must not roll back the token it has just emailed: only a real transaction shows it,
 * unit tests with mocked repositories cannot.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@AutoConfigureTestRestTemplate
class UnverifiedLoginIT {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private ResendEmailService resendEmailService;

    @Test
    void should_email_one_working_link_when_unverified_user_logs_in_twice_after_cooldown() {
        String email = "unverified@test.com";
        when(resendEmailService.isEnabled()).thenReturn(true);
        when(resendEmailService.sendVerificationEmail(any(), any())).thenReturn(true);
        restTemplate.postForEntity("/api/v1/auth:register",
                new RegisterRequest(email, "unverified", "password123"), String.class);
        jdbcTemplate.update("UPDATE email_verification_tokens SET last_sent_at = last_sent_at - interval '2 hours'");

        ResponseEntity<String> first = login(email);
        ResponseEntity<String> second = login(email);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        // One at registration, one at the first login; the second login is within the cooldown.
        verify(resendEmailService, times(2)).sendVerificationEmail(eq(email), link.capture());
        String token = link.getValue().substring(link.getValue().indexOf("token=") + "token=".length());
        assertThat(restTemplate.getForEntity("/api/v1/auth:verify?token=" + token, String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(login(email).getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(resendEmailService, times(2)).sendVerificationEmail(any(), any());
    }

    private ResponseEntity<String> login(String email) {
        return restTemplate.postForEntity("/api/v1/auth:login", new LoginRequest(email, "password123"), String.class);
    }
}
