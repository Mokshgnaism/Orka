-- Hibernate creates this check with the condition types known at that time and ddl-auto: update never
-- changes it, so it would reject STATE_FAILED in databases created earlier. Safe to run repeatedly.
ALTER TABLE IF EXISTS atomic_condition DROP CONSTRAINT IF EXISTS atomic_condition_condition_type_check;

-- These were varchar(255): a form with a few fields or a script of some lines could not be saved.
-- ddl-auto: update never widens a column. varchar to text does not rewrite the table.
ALTER TABLE IF EXISTS input_definition ALTER COLUMN json_schema TYPE text;
ALTER TABLE IF EXISTS output_definition ALTER COLUMN json_schema TYPE text;
ALTER TABLE IF EXISTS script_definition ALTER COLUMN entry_command TYPE text;
ALTER TABLE IF EXISTS condition ALTER COLUMN expression TYPE text;
ALTER TABLE IF EXISTS task_definition ALTER COLUMN description TYPE text;
ALTER TABLE IF EXISTS workflow_definition ALTER COLUMN description TYPE text;

-- PostgreSQL does not index foreign keys by itself, so every list read whole tables.
CREATE INDEX IF NOT EXISTS task_run_workflow_run ON task_run (workflow_run_id);
CREATE INDEX IF NOT EXISTS state_run_task_run ON state_run (task_run_id);
CREATE INDEX IF NOT EXISTS variable_workflow_run ON variable (workflow_run_id);
CREATE INDEX IF NOT EXISTS workflow_run_definition ON workflow_run (workflow_definition_id);
CREATE INDEX IF NOT EXISTS workflow_run_status ON workflow_run (status);
CREATE INDEX IF NOT EXISTS task_run_auth_run ON task_run_authorization (task_run_id);
CREATE INDEX IF NOT EXISTS task_run_auth_user ON task_run_authorization (username);
CREATE INDEX IF NOT EXISTS workflow_run_auth_run ON workflow_run_authorization (workflow_run_id);
CREATE INDEX IF NOT EXISTS workflow_run_auth_user ON workflow_run_authorization (username);
CREATE INDEX IF NOT EXISTS task_def_auth_task ON task_definition_authorization (task_definition_id);
CREATE INDEX IF NOT EXISTS workflow_def_auth_def ON workflow_definition_authorization (workflow_definition_id);
CREATE INDEX IF NOT EXISTS task_definition_workflow ON task_definition (workflow_definition_id);
CREATE INDEX IF NOT EXISTS state_definition_task ON state_definition (task_definition_id);
CREATE INDEX IF NOT EXISTS atomic_condition_condition ON atomic_condition (condition_id);
CREATE INDEX IF NOT EXISTS input_binding_definition ON input_binding (input_definition_id);
CREATE INDEX IF NOT EXISTS variable_definition_workflow ON variable_definition (workflow_definition_id);
CREATE INDEX IF NOT EXISTS workflow_definition_name ON workflow_definition (created_by, name);
CREATE INDEX IF NOT EXISTS task_run_definition ON task_run (task_definition_id);
CREATE INDEX IF NOT EXISTS task_def_auth_user ON task_definition_authorization (username);
CREATE INDEX IF NOT EXISTS workflow_def_auth_user ON workflow_definition_authorization (username);
