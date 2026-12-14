BEGIN;
ALTER TABLE game_daily_reports
    DROP CONSTRAINT game_daily_reports_simulation_id_completed_day_fkey,
    ADD CONSTRAINT fk_report_run FOREIGN KEY (simulation_id) REFERENCES simulation_runs(id) ON DELETE CASCADE,
    ADD CONSTRAINT ck_report_day CHECK (completed_day BETWEEN 1 AND 60);
COMMIT;
