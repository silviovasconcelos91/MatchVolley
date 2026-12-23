package vasconcelos.volleymatch.model.team;

/** Access of the current account to a team: its owner, or a member with one of the {@link TeamRole}s. */
public enum TeamAccess {
    OWNER,
    RECORDER,
    VIEWER
}
