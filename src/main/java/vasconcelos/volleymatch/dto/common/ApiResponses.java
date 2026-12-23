package vasconcelos.volleymatch.dto.common;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Builds the HTTP status and the {@link ApiResponse} envelope together, so they cannot diverge.
 */
public final class ApiResponses {

    private ApiResponses() {
    }

    public static <T> ResponseEntity<ApiResponse<T>> ok(T data, String message) {
        return of(HttpStatus.OK, data, message);
    }

    public static <T> ResponseEntity<ApiResponse<T>> created(T data, String message) {
        return of(HttpStatus.CREATED, data, message);
    }

    public static <T> ResponseEntity<ApiResponse<T>> error(HttpStatus status, String message) {
        return of(status, null, message);
    }

    private static <T> ResponseEntity<ApiResponse<T>> of(HttpStatus status, T data, String message) {
        return ResponseEntity.status(status).body(new ApiResponse<>(data, message, status.value()));
    }
}
