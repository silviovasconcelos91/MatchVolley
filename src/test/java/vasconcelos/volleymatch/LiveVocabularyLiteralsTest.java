package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CA-9 (MV-005): the closed live vocabularies are typed ({@code Side}, {@code ActionCategory}) and the action keys
 * interpreted by the backend live in {@code LiveActionKeys}: no string literal of them may come back in
 * {@code service/}, where a typo would compile. Scans the sources (run from the project root by Maven).
 */
class LiveVocabularyLiteralsTest {

    private static final Path MAIN = Path.of("src", "main", "java", "vasconcelos", "volleymatch");
    private static final Pattern VOCABULARY_LITERAL = Pattern.compile(
            "\"(mine|opp|point|fault|neutral|malus|timeout|ace|attack_[a-z_]+|block_pt|serve_fault"
                    + "|good_recv|bad_recv|recv_fault)\"");
    private static final Pattern VENUES_DEFINITION = Pattern.compile("\\bVENUES\\s*=");

    @Test
    void should_find_no_vocabulary_literal_when_scanning_services() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path source : javaSources(MAIN.resolve("service"))) {
            Matcher matcher = VOCABULARY_LITERAL.matcher(Files.readString(source, StandardCharsets.UTF_8));
            while (matcher.find()) {
                offenders.add(source.getFileName() + ": " + matcher.group());
            }
        }

        assertThat(javaSources(MAIN.resolve("service"))).isNotEmpty();
        assertThat(offenders).isEmpty();
    }

    @Test
    void should_define_venues_once_when_scanning_main_sources() throws IOException {
        List<String> definitions = new ArrayList<>();
        for (Path source : javaSources(MAIN)) {
            if (VENUES_DEFINITION.matcher(Files.readString(source, StandardCharsets.UTF_8)).find()) {
                definitions.add(source.getFileName().toString());
            }
        }

        assertThat(definitions).hasSize(1);
    }

    private static List<Path> javaSources(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }
}
