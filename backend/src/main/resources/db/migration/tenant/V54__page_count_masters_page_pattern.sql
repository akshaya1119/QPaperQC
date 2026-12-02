-- How many questions go on each content page of a paper of this kind, page 1 first, e.g. "4,4,4,3,3".
-- When set, the IDML export lays the pages out exactly so (the target), instead of filling them by height.
ALTER TABLE page_count_masters
    ADD COLUMN page_pattern VARCHAR(1000);
