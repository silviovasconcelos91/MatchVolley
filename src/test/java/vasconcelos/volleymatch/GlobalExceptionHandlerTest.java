package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import tools.jackson.databind.json.JsonMapper;
import vasconcelos.volleymatch.config.GlobalExceptionHandler;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;
import vasconcelos.volleymatch.exception.PayloadTooLargeException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.Mockito.mock;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    /** CRIT-004 (MV-005): the client gets a clean message, the server log keeps Jackson's full diagnosis. */
    @Test
    void should_log_jackson_message_and_return_clean_message_when_body_is_unreadable(CapturedOutput output) {
        HttpMessageNotReadableException ex = unreadable("{\"sets\":[{\"events\":[{\"team\":\"MINE\"}]}]}");

        ResponseEntity<ApiResponse<Void>> response = handler.handleNotReadable(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("Invalid value 'MINE' at sets[0].events[0].team");
        assertThat(output).contains("Unreadable request body", "MINE", "vasconcelos.volleymatch.model.match.Side");
    }

    @Test
    void should_return413_without_warning_when_cause_is_payload_too_large(CapturedOutput output) {
        HttpMessageNotReadableException ex = new HttpMessageNotReadableException("I/O error",
                new PayloadTooLargeException("Request body exceeds 1 MB"), mock(HttpInputMessage.class));

        ResponseEntity<ApiResponse<Void>> response = handler.handleNotReadable(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(response.getBody().message()).isEqualTo("Request body exceeds 1 MB");
        assertThat(output).doesNotContain("Unreadable request body");
    }

    private static HttpMessageNotReadableException unreadable(String body) {
        try {
            JSON.readValue(body, LiveStatsRequest.class);
        } catch (RuntimeException jackson) {
            return new HttpMessageNotReadableException("JSON parse error: " + jackson.getMessage(), jackson,
                    mock(HttpInputMessage.class));
        }
        return fail("body was readable: " + body);
    }
}
