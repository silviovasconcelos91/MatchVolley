-- Refresh tokens are stored as SHA-256 (hex): a database leak no longer gives usable tokens.
-- Same hash as RefreshTokenService: tokens held by clients stay valid. Dead rows are dropped first.
DELETE FROM refresh_tokens WHERE revoked OR expires_at < NOW();
UPDATE refresh_tokens SET token = encode(sha256(convert_to(token, 'UTF8')), 'hex');

-- Team matches, season stats.
CREATE INDEX idx_matches_team_user ON matches (team_id, user_id);
-- Sets of a match (PostgreSQL does not index foreign keys).
CREATE INDEX idx_match_live_set_events_session ON match_live_set_events (session_id);
