package vasconcelos.volleymatch;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.exc.InvalidFormatException;
import vasconcelos.volleymatch.dto.live.LiveStatsRequest;
import vasconcelos.volleymatch.model.live.LiveStatsSnapshotConverter;
import vasconcelos.volleymatch.model.match.Side;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LiveStatsSnapshotConverterTest {

    private final LiveStatsSnapshotConverter converter = new LiveStatsSnapshotConverter();

    @Test
    void should_restore_identical_snapshot_when_round_tripped() {
        LiveStatsRequest snapshot = LiveSnapshotFixtures.snapshot(List.of(
                LiveSnapshotFixtures.set(1, Side.mine, List.of(
                        LiveSnapshotFixtures.attackPoint(1, 3L, 7, "Dupont"),
                        LiveSnapshotFixtures.opponentFault(2, 9),
                        LiveSnapshotFixtures.neutral(3, 3L, 7, "Dupont"))),
                LiveSnapshotFixtures.set(2, null, List.of(
                        LiveSnapshotFixtures.opponentPoint(1, 5)))));

        String json = converter.convertToDatabaseColumn(snapshot);

        assertThat(json).contains("\"teamId\"").contains("\"sets\"");
        assertThat(converter.convertToEntityAttribute(json)).isEqualTo(snapshot);
    }

    /** CA-2 / CA-3 (MV-005): enums are written with their JSON value, as before (lowercase). */
    @Test
    void should_write_lowercase_vocabulary_when_snapshot_is_stored() {
        String json = converter.convertToDatabaseColumn(LiveSnapshotFixtures.snapshot(List.of(
                LiveSnapshotFixtures.set(1, Side.opp, List.of(LiveSnapshotFixtures.myFault(1, 3L, 7, "Dupont"))))));

        assertThat(json).contains("\"wonBy\":\"opp\"", "\"team\":\"mine\"", "\"scoredFor\":\"opp\"",
                "\"category\":\"fault\"");
    }

    /**
     * CA-0 (MV-005), strict reading: a stored value outside the vocabulary is not silently accepted. This is why the
     * production audit must find 0 such row before the merge.
     */
    @Test
    void should_fail_when_stored_snapshot_has_value_out_of_vocabulary() {
        String stored = "{\"sets\":[{\"setNumber\":1,\"events\":[{\"sequence\":1,\"team\":\"MINE\"}]}]}";

        assertThatThrownBy(() -> converter.convertToEntityAttribute(stored))
                .isInstanceOf(InvalidFormatException.class)
                .hasMessageContaining("MINE");
    }

    @Test
    void should_return_null_when_snapshot_is_null() {
        assertThat(converter.convertToDatabaseColumn(null)).isNull();
        assertThat(converter.convertToEntityAttribute(null)).isNull();
    }
}
