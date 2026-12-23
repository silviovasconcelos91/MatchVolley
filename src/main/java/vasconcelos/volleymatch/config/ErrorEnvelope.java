package vasconcelos.volleymatch.config;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import java.io.IOException;

/**
 * {@code ApiResponse} error envelope for servlet filters, which answer before Spring MVC can serialize it.
 */
final class ErrorEnvelope {

    private ErrorEnvelope() {
    }

    /** @param message constant text only: it is written without JSON escaping */
    static void write(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(
                "{\"data\":null,\"message\":\"" + message + "\",\"status\":" + status.value() + "}");
    }
}
