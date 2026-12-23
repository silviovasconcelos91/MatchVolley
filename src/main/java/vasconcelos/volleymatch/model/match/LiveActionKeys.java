package vasconcelos.volleymatch.model.match;

import java.util.Set;

/**
 * Values of {@code action.key} that the backend interprets. {@code action.key} stays an open String: the action
 * catalogue belongs to the front, unknown keys are stored and counted under their own name. Only the keys below carry
 * a backend rule (score replay, analysis, season stats); this is their single definition.
 */
public final class LiveActionKeys {

    public static final String ACE = "ace";
    public static final String ATTACK_PT = "attack_pt";
    public static final String ATTACK_NO_PT = "attack_no_pt";
    public static final String ATTACK_FAULT = "attack_fault";
    public static final String BLOCK_PT = "block_pt";
    public static final String SERVE_FAULT = "serve_fault";
    public static final String GOOD_RECV = "good_recv";
    public static final String BAD_RECV = "bad_recv";
    public static final String RECV_FAULT = "recv_fault";
    /** Team event without player: never scores, excluded from action stats. */
    public static final String TIMEOUT = "timeout";
    /** Start-of-set handicap without player: never scores, excluded from action stats. */
    public static final String MALUS = "malus";

    /** Attack outcomes, broken down by zone in the analysis. */
    public static final Set<String> ATTACKS = Set.of(ATTACK_PT, ATTACK_NO_PT, ATTACK_FAULT);

    private LiveActionKeys() {
    }
}
