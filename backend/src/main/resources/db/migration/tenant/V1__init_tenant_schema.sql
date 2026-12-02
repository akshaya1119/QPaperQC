CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

CREATE TABLE system_settings_masters (
    setting_master_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    setting_key VARCHAR(100) NOT NULL,
    version_number INT NOT NULL DEFAULT 1,
    setting_value JSONB NOT NULL,
    created_by UUID NOT NULL,
    effective_from TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    effective_to TIMESTAMP WITH TIME ZONE,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_setting_key_version UNIQUE (setting_key, version_number)
);

CREATE OR REPLACE FUNCTION prevent_master_deletion()
RETURNS TRIGGER AS $$ BEGIN
    RAISE EXCEPTION 'Deletion of master records is prohibited. Update effective_to timestamp instead.';
    RETURN NULL;
END; $$ LANGUAGE plpgsql;

CREATE TRIGGER trg_no_delete_masters
BEFORE DELETE ON system_settings_masters
FOR EACH ROW EXECUTE FUNCTION prevent_master_deletion();

CREATE TABLE audit_logs (
    audit_id UUID DEFAULT uuid_generate_v4(),
    user_id UUID NOT NULL,
    activity_type VARCHAR(100) NOT NULL,
    activity_description TEXT,
    duration_ms INT NOT NULL,
    ip_address VARCHAR(45) NOT NULL,
    user_agent TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (audit_id, created_at)
) PARTITION BY RANGE (created_at);
