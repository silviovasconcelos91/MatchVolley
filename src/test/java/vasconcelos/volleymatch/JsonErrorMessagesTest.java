package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageNotReadableException;
import tools.jackson.databind.json.JsonMapper;
import vasconcelos.volleymatch.config.JsonErrorMessages;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.Mockito.mock;

class JsonErrorMessagesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void should_name_path_and_value_when_enum_value_is_unknown() {
        String body = "{\"sets\":[{\"setNumber\":1,\"events\":[{},{},{\"team\":\"MINE\"}]}]}";

        assertThat(messageOf(body)).isEqualTo("Invalid value 'MINE' at sets[0].events[2].team");
    }

    @Test
    void should_name_path_and_value_when_scalar_has_wrong_type() {
        String body = "{\"sets\":[{\"setNumber\":1,\"events\":[{\"sequence\":\"abc\"}]}]}";

        assertThat(messageOf(body)).isEqualTo("Invalid value 'abc' at sets[0].events[0].sequence");
    }

    @Test
    void should_name_path_only_when_value_is_not_a_scalar() {
        String body = "{\"sets\":[{\"setNumber\":1,\"events\":[{\"team\":{\"side\":\"mine\"}}]}]}";

        assertThat(messageOf(body)).isEqualTo("Invalid value at sets[0].events[0].team");
    }

    /** CRIT-005: out of range of the Java type, detected by the parser (no databind path). */
    @Test
    void should_name_path_when_number_is_out_of_range() {
        String body = "{\"sets\":[{\"setNumber\":1,\"events\":[{},{\"sequence\":99999999999}]}]}";

        assertThat(messageOf(body)).isEqualTo("Invalid value at sets[0].events[1].sequence");
    }

    @Test
    void should_name_path_when_number_overflows_double_range() {
        String body = "{\"sets\":[{\"setNumber\":1e400}]}";

        assertThat(messageOf(body)).isEqualTo("Invalid value at sets[0].setNumber");
    }

    @Test
    void should_abbreviate_rejected_value_when_it_is_long() {
        String body = "{\"sets\":[{\"wonBy\":\"" + "x".repeat(5_000) + "\"}]}";

        assertThat(messageOf(body)).isEqualTo("Invalid value '" + "x".repeat(50) + "...' at sets[0].wonBy");
    }

    @Test
    void should_return_generic_message_without_internals_when_json_is_malformed() {
        assertThat(messageOf("{\"sets\":[")).isEqualTo("Malformed JSON request body");
    }

    @Test
    void should_return_generic_message_when_body_is_missing() {
        HttpMessageNotReadableException missing =
                new HttpMessageNotReadableException("Required request body is missing", mock(HttpInputMessage.class));

        assertThat(JsonErrorMessages.of(missing)).isEqualTo("Malformed JSON request body");
    }

    private static String messageOf(String body) {
        try {
            JSON.readValue(body, LiveStatsRequest.class);
        } catch (RuntimeException jackson) {
            return JsonErrorMessages.of(new HttpMessageNotReadableException(
                    "JSON parse error: " + jackson.getMessage(), jackson, mock(HttpInputMessage.class)));
        }
        return fail("body was readable: " + body);
    }
}
