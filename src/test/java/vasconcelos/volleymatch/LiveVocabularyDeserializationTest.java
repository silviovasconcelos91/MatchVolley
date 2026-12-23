package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.json.JsonMapper;
import vasconcelos.volleymatch.config.JacksonConfig;
import vasconcelos.volleymatch.dto.live.LiveActionDto;
import vasconcelos.volleymatch.dto.live.LiveEventDto;
import vasconcelos.volleymatch.dto.live.LiveSetDto;
import vasconcelos.volleymatch.model.match.ActionCategory;
import vasconcelos.volleymatch.model.match.Side;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MV-005: the closed vocabularies are enforced by deserialization, with the HTTP mapper's configuration
 * ({@link JacksonConfig}), before {@code LiveStatsPayloadValidator} runs. End-to-end 400s: LiveStatsControllerIT and
 * LiveSessionControllerIT.
 */
class LiveVocabularyDeserializationTest {

    private static final JsonMapper JSON = httpMapper();

    @Test
    void should_reject_when_wonBy_is_unknown() {
        assertThatThrownBy(() -> JSON.readValue("{\"setNumber\":1,\"wonBy\":\"draw\",\"events\":[]}", LiveSetDto.class))
                .isInstanceOf(InvalidFormatException.class)
                .hasMessageContaining("draw");
    }

    @Test
    void should_reject_when_category_is_unknown() {
        assertThatThrownBy(() -> JSON.readValue("{\"key\":\"x\",\"label\":\"X\",\"category\":\"bonus\"}",
                LiveActionDto.class))
                .isInstanceOf(InvalidFormatException.class)
                .hasMessageContaining("bonus");
    }

    @Test
    void should_reject_when_value_differs_by_case() {
        assertThatThrownBy(() -> JSON.readValue("{\"team\":\"MINE\"}", LiveEventDto.class))
                .isInstanceOf(InvalidFormatException.class);
    }

    @Test
    void should_reject_when_enum_value_is_a_number() {
        assertThatThrownBy(() -> JSON.readValue("{\"team\":0}", LiveEventDto.class))
                .isInstanceOf(InvalidFormatException.class);
    }

    /**
     * CRIT-003: Jackson's enum lookup retries after {@code String.trim()}, unconditionally (Jackson 2 and 3,
     * EnumDeserializer). Accepted and documented: the value is normalized, the stored JSON is canonical.
     */
    @Test
    void should_read_value_when_surrounded_by_whitespace() {
        LiveEventDto event = JSON.readValue(
                "{\"team\":\" mine\",\"scoredFor\":\"opp \",\"action\":{\"category\":\"\\tfault\"}}", LiveEventDto.class);

        assertThat(event.team()).isEqualTo(Side.mine);
        assertThat(event.scoredFor()).isEqualTo(Side.opp);
        assertThat(event.action().category()).isEqualTo(ActionCategory.fault);
        assertThat(JSON.writeValueAsString(event)).contains("\"team\":\"mine\"", "\"scoredFor\":\"opp\"",
                "\"category\":\"fault\"");
    }

    private static JsonMapper httpMapper() {
        JsonMapper.Builder builder = JsonMapper.builder();
        new JacksonConfig().rejectNumbersForEnums().customize(builder);
        return builder.build();
    }
}
