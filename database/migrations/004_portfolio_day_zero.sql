BEGIN;

ALTER TABLE portfolio_snapshots DROP CONSTRAINT portfolio_snapshots_game_day_check;
ALTER TABLE portfolio_snapshots ADD CONSTRAINT portfolio_snapshots_game_day_check
    CHECK (game_day BETWEEN 0 AND 60);

-- Only the opening balance is known for every existing run.
INSERT INTO portfolio_snapshots (simulation_id, game_day, cash_balance_usd, holdings_value_usd,
                                 locked_capital_usd, total_value_usd, recorded_at)
SELECT id, 0, initial_cash_usd, 0, 0, initial_cash_usd, started_at FROM simulation_runs
ON CONFLICT (simulation_id, game_day) DO NOTHING;

COMMIT;
