package vasconcelos.volleymatch.service;

import vasconcelos.volleymatch.exception.BadRequestException;

/**
 * Checks on request fields shared by the services: a violation is a 400 naming the field.
 */
final class RequestChecks {

    /** Length of the VARCHAR columns holding names and titles. */
    static final int MAX_TEXT_LENGTH = 255;

    private RequestChecks() {
    }

    static void require(Object value, String field) {
        if (value == null) {
            throw new BadRequestException(field + " is required");
        }
    }

    /** Optional text: null is accepted, a value longer than its column is not. */
    static void requireMaxLength(String value, String field, int maxLength) {
        if (value != null && value.length() > maxLength) {
            throw new BadRequestException(field + " is too long (max " + maxLength + " chars)");
        }
    }

    static void requireText(String value, String field) {
        requireText(value, field, MAX_TEXT_LENGTH);
    }

    static void requireText(String value, String field, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new BadRequestException(field + " is required (max " + maxLength + " chars)");
        }
    }
}
