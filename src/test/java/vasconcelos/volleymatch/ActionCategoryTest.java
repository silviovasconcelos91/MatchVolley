package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import vasconcelos.volleymatch.model.match.ActionCategory;
import vasconcelos.volleymatch.model.match.Side;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ActionCategoryTest {

    /** CA-8: point → acting team, fault → its opponent. */
    @ParameterizedTest
    @CsvSource({
            "point, mine, mine",
            "point, opp,  opp",
            "fault, mine, opp",
            "fault, opp,  mine"})
    void should_score_for_expected_side_when_category_scores(ActionCategory category, Side actor, Side expected) {
        assertThat(category.scoredFor(actor)).isEqualTo(expected);
    }

    /** CA-8: neutral and malus never score, whoever acts. */
    @ParameterizedTest
    @CsvSource({"neutral, mine", "neutral, opp", "malus, mine", "malus, opp"})
    void should_score_for_nobody_when_category_does_not_score(ActionCategory category, Side actor) {
        assertThat(category.scoredFor(actor)).isNull();
    }

    @ParameterizedTest
    @EnumSource(ActionCategory.class)
    void should_score_for_nobody_when_actor_is_null(ActionCategory category) {
        assertThat(category.scoredFor(null)).isNull();
    }

    @Test
    void should_return_other_side_when_asking_opponent() {
        assertThat(Side.mine.opponent()).isEqualTo(Side.opp);
        assertThat(Side.opp.opponent()).isEqualTo(Side.mine);
    }

    /** CA-10 / Q4: constants named exactly as the JSON values, no Jackson annotation (native image). */
    @Test
    void should_name_constants_as_json_values_without_annotation_when_declaring_vocabularies() {
        assertThat(Arrays.stream(Side.values()).map(Side::name)).containsExactly("mine", "opp");
        assertThat(Arrays.stream(ActionCategory.values()).map(ActionCategory::name))
                .containsExactly("point", "fault", "neutral", "malus");
        assertThat(Side.mine.toString()).isEqualTo("mine");
        assertThat(ActionCategory.point.toString()).isEqualTo("point");
        assertThat(jacksonAnnotationsOn(Side.class)).isEmpty();
        assertThat(jacksonAnnotationsOn(ActionCategory.class)).isEmpty();
    }

    private static List<String> jacksonAnnotationsOn(Class<? extends Enum<?>> type) {
        List<Annotation> annotations = new ArrayList<>(Arrays.asList(type.getAnnotations()));
        for (Field field : type.getDeclaredFields()) {
            annotations.addAll(Arrays.asList(field.getAnnotations()));
        }
        for (Method method : type.getDeclaredMethods()) {
            annotations.addAll(Arrays.asList(method.getAnnotations()));
        }
        return annotations.stream()
                .map(a -> a.annotationType().getName())
                .filter(name -> name.contains("jackson"))
                .toList();
    }
}
