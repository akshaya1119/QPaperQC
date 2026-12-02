-- "As Per Excel" jumbling re-fills pages by question height, so a copy's pages can hold different numbers of
-- questions than the master's. This records how many questions each content page of the copy holds
-- (empty for the other logics, whose pages keep the master's sizes).
CREATE TABLE jumbling_run_copy_page_sizes (
    copy_id UUID NOT NULL REFERENCES jumbling_run_copies(id),
    position_index INT NOT NULL,
    page_size INT NOT NULL,
    PRIMARY KEY (copy_id, position_index)
);
