CREATE INDEX url_mappings_owner_page_idx ON url_mappings (user_id, id DESC);
CREATE INDEX click_event_link_history_idx ON click_event (url_mapping_id, click_time DESC, id DESC);

-- Schemas originally created by Hibernate may use a different foreign key name.
DO $$
DECLARE
    foreign_key record;
BEGIN
    FOR foreign_key IN
        SELECT conname FROM pg_constraint
        WHERE contype = 'f'
          AND conrelid = 'click_event'::regclass
          AND confrelid = 'url_mappings'::regclass
          AND conkey = ARRAY[
              (SELECT attnum FROM pg_attribute
               WHERE attrelid = 'click_event'::regclass AND attname = 'url_mapping_id')
          ]
    LOOP
        EXECUTE format('ALTER TABLE click_event DROP CONSTRAINT %I', foreign_key.conname);
    END LOOP;
END $$;
ALTER TABLE click_event ADD CONSTRAINT click_event_url_mapping_id_fkey
    FOREIGN KEY (url_mapping_id) REFERENCES url_mappings (id) ON DELETE CASCADE;

-- Restore undercounted legacy analytics without discarding counts from older imports.
UPDATE url_mappings link
SET click_count = GREATEST(COALESCE(link.click_count, 0), history.total)
FROM (
    SELECT url_mapping_id, count(*) AS total
    FROM click_event
    WHERE url_mapping_id IS NOT NULL
    GROUP BY url_mapping_id
) history
WHERE link.id = history.url_mapping_id AND COALESCE(link.click_count, 0) < history.total;

UPDATE url_mappings SET click_count = 0 WHERE click_count IS NULL;
ALTER TABLE url_mappings ALTER COLUMN click_count SET DEFAULT 0;
ALTER TABLE url_mappings ALTER COLUMN click_count SET NOT NULL;
