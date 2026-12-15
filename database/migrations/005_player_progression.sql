BEGIN;

ALTER TABLE transactions ADD COLUMN progression_data JSONB;
ALTER TABLE startup_investments ADD COLUMN progression_data JSONB;

COMMIT;
