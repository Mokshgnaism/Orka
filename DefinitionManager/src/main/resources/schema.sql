-- Hibernate creates this check with the condition types known at that time and ddl-auto: update never
-- changes it, so it would reject STATE_FAILED in databases created earlier. Safe to run repeatedly.
ALTER TABLE IF EXISTS atomic_condition DROP CONSTRAINT IF EXISTS atomic_condition_condition_type_check;
