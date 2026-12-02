CREATE TABLE transaction_logs (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    entity_type VARCHAR(50) NOT NULL,
    record_id UUID NOT NULL,
    change_type VARCHAR(10) NOT NULL CHECK (change_type IN ('ADD', 'EDIT', 'DELETE')),
    before_data TEXT,
    after_data TEXT,
    changed_by_username VARCHAR(100) NOT NULL,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_transaction_logs_changed_at ON transaction_logs (changed_at);
CREATE INDEX idx_transaction_logs_entity_type ON transaction_logs (entity_type);
CREATE INDEX idx_transaction_logs_username ON transaction_logs (changed_by_username);
