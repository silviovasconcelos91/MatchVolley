package vasconcelos.volleymatch.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import vasconcelos.volleymatch.dto.common.ApiResponse;
import vasconcelos.volleymatch.dto.common.ApiResponses;
import vasconcelos.volleymatch.exception.BadRequestException;
import vasconcelos.volleymatch.exception.ConflictException;
import vasconcelos.volleymatch.exception.EmailNotVerifiedException;
import vasconcelos.volleymatch.exception.ForbiddenException;
import vasconcelos.volleymatch.exception.LiveSessionEndedException;
import vasconcelos.volleymatch.exception.PayloadTooLargeException;
import vasconcelos.volleymatch.exception.TokenExpiredException;

import java.util.NoSuchElementException;

/**
 * Translates business exceptions to HTTP. Only exceptions whose message is written for the client are mapped: a
 * library exception (e.g. {@code IllegalArgumentException}) is a bug and stays a 500 without its message.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleBadCredentials(AuthenticationException ex) {
        return ApiResponses.error(HttpStatus.BAD_REQUEST, "Mauvais email ou mot de passe");
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(BadRequestException ex) {
        return ApiResponses.error(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** Path or query parameter of the wrong type (e.g. {@code /teams/abc}): names it, without the Java message. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ApiResponses.error(HttpStatus.BAD_REQUEST, "Invalid value for parameter '" + ex.getName() + "'");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParameter(MissingServletRequestParameterException ex) {
        return ApiResponses.error(HttpStatus.BAD_REQUEST, "Missing parameter '" + ex.getParameterName() + "'");
    }

    /**
     * Unreadable body (malformed JSON, wrong type, value outside a closed vocabulary such as {@code team} or
     * {@code poste}): 400 in the usual envelope, with the JSON path and rejected value, without Java internals.
     * <p>
     * A chunked body over 1 MB is cut while Jackson reads it ({@code RequestSizeLimitFilter}): Spring then wraps the
     * {@link PayloadTooLargeException} in this exception, and it must stay a 413.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        PayloadTooLargeException tooLarge = JsonErrorMessages.findCause(ex, PayloadTooLargeException.class);
        if (tooLarge != null) {
            return handlePayloadTooLarge(tooLarge);
        }
        // Jackson's full message (type, path, value) stays in the logs only, as Spring's default resolver did.
        log.warn("Unreadable request body: {}", ex.getMessage());
        return ApiResponses.error(HttpStatus.BAD_REQUEST, JsonErrorMessages.of(ex));
    }

    @ExceptionHandler({EmailNotVerifiedException.class, ForbiddenException.class})
    public ResponseEntity<ApiResponse<Void>> handleForbidden(RuntimeException ex) {
        return ApiResponses.error(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(NoSuchElementException ex) {
        return ApiResponses.error(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler({ConflictException.class, LiveSessionEndedException.class})
    public ResponseEntity<ApiResponse<Void>> handleConflict(RuntimeException ex) {
        return ApiResponses.error(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(TokenExpiredException.class)
    public ResponseEntity<ApiResponse<Void>> handleTokenExpired(TokenExpiredException ex) {
        return ApiResponses.error(HttpStatus.GONE, ex.getMessage());
    }

    @ExceptionHandler(PayloadTooLargeException.class)
    public ResponseEntity<ApiResponse<Void>> handlePayloadTooLarge(PayloadTooLargeException ex) {
        return ApiResponses.error(HttpStatus.CONTENT_TOO_LARGE, ex.getMessage());
    }
}
