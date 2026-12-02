CREATE TABLE tenant_api_keys (
    api_key_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    tenant_id UUID NOT NULL REFERENCES tenants(tenant_id),
    key_hash VARCHAR(64) NOT NULL,
    label VARCHAR(200),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX idx_tenant_api_keys_key_hash ON tenant_api_keys (key_hash);
CREATE INDEX idx_tenant_api_keys_tenant_id ON tenant_api_keys (tenant_id);
