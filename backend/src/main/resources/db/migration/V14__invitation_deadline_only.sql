UPDATE group_invitation SET status = CASE WHEN expires_at > CURRENT_TIMESTAMP THEN 'ACTIVE' ELSE 'EXPIRED' END
WHERE status = 'EXHAUSTED';
ALTER TABLE group_invitation DROP COLUMN max_uses;
ALTER TABLE group_invitation DROP COLUMN used_count;
