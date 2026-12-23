package vasconcelos.volleymatch.model.match;

/**
 * Side of the court in the live stats vocabulary ({@code team}, {@code scoredFor}, {@code wonBy}).
 * <p>
 * Constants are named exactly as their JSON / database value (like {@link VolleyPosition}): Jackson reads and writes
 * them by name, JPA stores {@link #name()} in {@code match_live_set_events.won_by} ({@code chk_won_by}), and no Jackson
 * annotation is needed, so nothing has to be declared for the native image.
 */
public enum Side {
    mine,
    opp;

    public Side opponent() {
        return this == mine ? opp : mine;
    }
}
