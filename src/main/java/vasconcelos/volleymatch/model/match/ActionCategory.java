package vasconcelos.volleymatch.model.match;

/**
 * Category of a live stats action ({@code action.category}). Constants are named exactly as their JSON value, like
 * {@link Side} and {@link VolleyPosition}, without Jackson annotation (native image).
 */
public enum ActionCategory {
    point,
    fault,
    neutral,
    malus;

    /**
     * The only definition of the scoring rule (contract {@code EventPayload.scoredFor}): a point scores for the team
     * that acts, a fault for its opponent; neutral actions and malus score for nobody.
     *
     * @param actor team performing the action ({@code event.team})
     * @return the side that wins the rally, or {@code null} when the action does not score (same nullability as the
     * JSON field {@code scoredFor}), or when {@code actor} is null
     */
    public Side scoredFor(Side actor) {
        if (actor == null) {
            return null;
        }
        return switch (this) {
            case point -> actor;
            case fault -> actor.opponent();
            case neutral, malus -> null;
        };
    }
}
