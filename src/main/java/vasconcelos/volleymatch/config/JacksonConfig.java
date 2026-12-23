package vasconcelos.volleymatch.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.cfg.EnumFeature;

@Configuration
public class JacksonConfig {

    /**
     * Closed vocabularies are enums read by name ({@code "mine"}, {@code "point"}, {@code "R4"}). Jackson also accepts
     * a JSON number as the constant index by default ({@code "team": 0} would read as {@code mine}): a value outside
     * the contract that must be rejected (400) like any other unknown value.
     */
    @Bean
    public JsonMapperBuilderCustomizer rejectNumbersForEnums() {
        return builder -> builder.enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS);
    }
}
