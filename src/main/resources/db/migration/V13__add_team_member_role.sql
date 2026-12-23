-- Role of a member of a shared team. Members added before this migration could record matches: they keep that right.
ALTER TABLE team_members
    ADD COLUMN role VARCHAR(20) NOT NULL DEFAULT 'RECORDER',
    ADD CONSTRAINT chk_team_members_role CHECK (role IN ('RECORDER', 'VIEWER'));

-- The application always sets the role: a missing one must fail instead of silently giving the right to record.
ALTER TABLE team_members ALTER COLUMN role DROP DEFAULT;
