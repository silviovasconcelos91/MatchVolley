-- Accounts an owner shares a team with. The owner (teams.user_id) is never listed here.
CREATE TABLE team_members
(
    id        BIGSERIAL   PRIMARY KEY,
    team_id   BIGINT      NOT NULL REFERENCES teams (id) ON DELETE CASCADE,
    user_id   UUID        NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    joined_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_team_members_team_user UNIQUE (team_id, user_id)
);

-- Teams shared with an account (the unique constraint covers lookups by team).
CREATE INDEX idx_team_members_user ON team_members (user_id);

-- Account that recorded the match; matches.user_id stays the owner of the team. NULL for matches saved before.
ALTER TABLE matches
    ADD COLUMN recorded_by_user_id UUID REFERENCES app_users (id) ON DELETE SET NULL;
