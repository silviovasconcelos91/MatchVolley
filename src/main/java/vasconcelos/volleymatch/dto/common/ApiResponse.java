package vasconcelos.volleymatch.dto.common;

public record ApiResponse<T>(
        T data,
        String message,
        int status
) {}
