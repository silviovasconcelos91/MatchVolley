-- The default account (V4) is no longer used to log in: '!' matches no password. It keeps its teams, players and matches.
UPDATE app_users
SET password = '!'
WHERE id = '00000000-0000-0000-0000-000000000001';

-- Sessions already open end with their access token (2 minutes).
DELETE FROM refresh_tokens
WHERE user_id = '00000000-0000-0000-0000-000000000001';
