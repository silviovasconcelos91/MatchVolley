package vasconcelos.volleymatch.config;

import org.springframework.http.converter.HttpMessageNotReadableException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.TokenStreamContext;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.exc.InvalidFormatException;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Client-facing message of an unreadable request body (400). It names the JSON path and the rejected value, never a
 * Java type, class name or stack trace (unlike Jackson's own message, e.g. {@code Cannot deserialize value of type
 * `vasconcelos...Side` from String "MINE"}).
 */
public final class JsonErrorMessages {

    static final String MALFORMED = "Malformed JSON request body";
    private static final int MAX_VALUE_LENGTH = 50;

    private JsonErrorMessages() {
    }

    /**
     * {@code Invalid value 'MINE' at sets[0].events[2].team} for a value of the wrong type, out of range or outside an
     * enum, {@code Invalid value at <path>} when Jackson does not expose the value (e.g. an object instead of a
     * string), {@link #MALFORMED} for a syntax error, a missing body or anything without a path.
     */
    public static String of(HttpMessageNotReadableException ex) {
        DatabindException databind = findCause(ex, DatabindException.class);
        if (databind != null) {
            return messageOf(databind);
        }
        // A number out of range of its Java type (e.g. 99999999999 for an int) is detected by the parser, not by
        // databind: the exception carries no path, the parser context still knows where it was.
        InputCoercionException coercion = findCause(ex, InputCoercionException.class);
        if (coercion != null && coercion.processor() != null) {
            return messageOf(coercion.processor());
        }
        return MALFORMED;
    }

    private static String messageOf(DatabindException databind) {
        String path = pathOf(databind.getPath());
        if (path.isEmpty()) {
            return MALFORMED;
        }
        if (databind instanceof InvalidFormatException invalid && invalid.getValue() != null) {
            return invalidValue(String.valueOf(invalid.getValue()), path);
        }
        return "Invalid value at " + path;
    }

    /**
     * The parser is closed when the handler runs (its text buffer is released): the token value is no longer
     * available, only the context path is.
     */
    private static String messageOf(JsonParser parser) {
        String path = pathOf(parser.streamReadContext());
        return path.isEmpty() ? MALFORMED : "Invalid value at " + path;
    }

    private static String invalidValue(String value, String path) {
        return "Invalid value '" + abbreviate(value) + "' at " + path;
    }

    /** {@code sets[0].events[2].team}: property names joined by dots, array indices in brackets. */
    static String pathOf(List<JacksonException.Reference> references) {
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference reference : references) {
            if (reference.getPropertyName() != null) {
                appendProperty(path, reference.getPropertyName());
            } else if (reference.getIndex() >= 0) {
                path.append('[').append(reference.getIndex()).append(']');
            }
        }
        return path.toString();
    }

    /** Same format as {@link #pathOf(List)}, from the parser context (root excluded). */
    static String pathOf(TokenStreamContext context) {
        Deque<TokenStreamContext> chain = new ArrayDeque<>();
        for (TokenStreamContext ctx = context; ctx != null && !ctx.inRoot(); ctx = ctx.getParent()) {
            chain.push(ctx);
        }
        StringBuilder path = new StringBuilder();
        for (TokenStreamContext ctx : chain) {
            if (ctx.inArray()) {
                path.append('[').append(ctx.getCurrentIndex()).append(']');
            } else if (ctx.currentName() != null) {
                appendProperty(path, ctx.currentName());
            }
        }
        return path.toString();
    }

    private static void appendProperty(StringBuilder path, String name) {
        if (!path.isEmpty()) {
            path.append('.');
        }
        path.append(name);
    }

    private static String abbreviate(String value) {
        return value.length() <= MAX_VALUE_LENGTH ? value : value.substring(0, MAX_VALUE_LENGTH) + "...";
    }

    /** First exception of {@code type} in the cause chain of {@code ex} (itself included), else null. */
    static <T extends Throwable> T findCause(Throwable ex, Class<T> type) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return null;
    }
}
