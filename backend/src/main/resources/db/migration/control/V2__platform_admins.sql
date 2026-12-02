CREATE TABLE platform_admins (
    admin_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    username VARCHAR(100) NOT NULL UNIQUE,
    email VARCHAR(255) NOT NULL,
    password_hash TEXT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- auth_audit_logs.user_id must now be able to reference either a tenant user
-- or a platform admin; enforcing an FK to a single table is no longer correct.
ALTER TABLE auth_audit_logs DROP CONSTRAINT auth_audit_logs_user_id_fkey;
