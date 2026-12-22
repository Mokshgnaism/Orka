-- ddl-auto: update creates new columns but never widens existing ones. Databases created before
-- this change have varchar(255) here, which cannot hold a script's output. Safe to run repeatedly.
ALTER TABLE IF EXISTS script_execution ALTER COLUMN stdout TYPE text;
ALTER TABLE IF EXISTS script_execution ALTER COLUMN stderr TYPE text;

-- Older databases allow a single execution per state run; retries store one row per attempt.
-- Hibernate derives this name from the table and column, so it is the same everywhere.
ALTER TABLE IF EXISTS script_execution DROP CONSTRAINT IF EXISTS uktn92b0grvlfcwyybbxqkhjp9b;
