package vasconcelos.volleymatch.model.team;

/** Role the owner gives to a member. What each role allows is decided in {@code TeamAccessService}. */
public enum TeamRole {
    /** Reads the team and records its matches. */
    RECORDER,
    /** Reads the team only. */
    VIEWER
}
