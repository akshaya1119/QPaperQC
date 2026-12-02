-- Tracks who performed an action ON another user (e.g. an Administrator resetting
-- someone else's password) — distinct from user_id, which is the user the action
-- is ABOUT. Null for self-initiated activity types (login, self-service reset, etc.)
-- where user_id already identifies the actor.
ALTER TABLE auth_audit_logs ADD COLUMN performed_by_user_id UUID;
