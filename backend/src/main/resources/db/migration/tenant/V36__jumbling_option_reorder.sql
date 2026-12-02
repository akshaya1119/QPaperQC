ALTER TABLE jumbling_runs ADD COLUMN option_position_sequence VARCHAR(100);

CREATE TABLE jumbling_run_copy_option_orders (
    copy_id UUID NOT NULL REFERENCES jumbling_run_copies(id),
    position_index INT NOT NULL,
    option_order VARCHAR(100) NOT NULL,
    PRIMARY KEY (copy_id, position_index)
);
