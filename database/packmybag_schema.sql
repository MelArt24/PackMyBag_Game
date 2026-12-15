-- PackMyBag Game. Initialize a separate empty PostgreSQL 13+ database.
BEGIN;

-- A. Identity and permanent user progress
CREATE TABLE users (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    nickname       VARCHAR(50) NOT NULL,
    email          VARCHAR(320) NOT NULL,
    password_hash  TEXT NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_users_nickname CHECK (length(btrim(nickname)) BETWEEN 2 AND 50),
    CONSTRAINT ck_users_email_not_blank CHECK (length(btrim(email)) > 0)
);

-- Store a normalized email in the backend and enforce case-insensitive uniqueness.
CREATE UNIQUE INDEX ux_users_email_lower ON users (lower(email));

CREATE TABLE auth_sessions (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ NOT NULL,
    revoked_at  TIMESTAMPTZ,

    CONSTRAINT ck_auth_sessions_expiry
        CHECK (expires_at > created_at),

    CONSTRAINT ck_auth_sessions_revoked
        CHECK (revoked_at IS NULL OR revoked_at >= created_at)
);

CREATE INDEX ix_auth_sessions_user
    ON auth_sessions (user_id);

CREATE INDEX ix_auth_sessions_expiry
    ON auth_sessions (expires_at);

CREATE TABLE refresh_tokens (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id  UUID NOT NULL
        REFERENCES auth_sessions(id) ON DELETE CASCADE,
    token_hash  TEXT NOT NULL UNIQUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ NOT NULL,
    used_at     TIMESTAMPTZ,

    CONSTRAINT ck_refresh_tokens_hash
        CHECK (token_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_refresh_tokens_expiry
        CHECK (expires_at > created_at),

    CONSTRAINT ck_refresh_tokens_used
        CHECK (used_at IS NULL OR (
            used_at >= created_at
            AND used_at < expires_at
        ))
);

CREATE INDEX ix_refresh_tokens_session
    ON refresh_tokens (session_id);

CREATE UNIQUE INDEX ux_refresh_tokens_one_unused_per_session
    ON refresh_tokens (session_id)
    WHERE used_at IS NULL;

CREATE TABLE user_progress (
    user_id        UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    total_xp       INTEGER NOT NULL DEFAULT 0,
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_user_progress_xp CHECK (total_xp >= 0)
);

CREATE TABLE achievements (
    id              SMALLINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code            VARCHAR(100) NOT NULL UNIQUE,
    name            VARCHAR(100) NOT NULL,
    description     TEXT NOT NULL,
    xp_reward       INTEGER NOT NULL DEFAULT 0,
    icon_key        TEXT NOT NULL,
    unlocked_color  VARCHAR(7),
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT ck_achievements_xp CHECK (xp_reward >= 0),
    CONSTRAINT ck_achievements_color CHECK (
        unlocked_color IS NULL OR unlocked_color ~ '^#[0-9A-Fa-f]{6}$'
    )
);

CREATE TABLE user_achievements (
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    achievement_id  SMALLINT NOT NULL REFERENCES achievements(id) ON DELETE RESTRICT,
    unlocked_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, achievement_id)
);

-- B. Run lifecycle. Lock this row FOR UPDATE for every game action.
-- Signed rates are fractions throughout, including effect_pct (0.01 = 1%).
CREATE TABLE simulation_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    initial_cash_usd NUMERIC(20,2) NOT NULL DEFAULT 10000 CHECK (initial_cash_usd = 10000),
    cash_balance_usd NUMERIC(20,2) NOT NULL DEFAULT 10000 CHECK (cash_balance_usd >= 0 AND cash_balance_usd <> 'NaN'),
    current_day SMALLINT NOT NULL DEFAULT 1 CHECK (current_day BETWEEN 1 AND 60),
    status VARCHAR(6) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'WON', 'LOST')),
    seed BIGINT NOT NULL,
    market_trend VARCHAR(8) NOT NULL CHECK (market_trend IN ('BULL', 'BEAR', 'SIDEWAYS')),
    market_trend_rate NUMERIC(12,8) NOT NULL CHECK (market_trend_rate > -1 AND market_trend_rate <> 'NaN'),
    market_trend_days_left SMALLINT NOT NULL CHECK (market_trend_days_left >= 0),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ended_at TIMESTAMPTZ CHECK (ended_at >= started_at),
    final_value_usd NUMERIC(20,2) CHECK (final_value_usd >= 0 AND final_value_usd <> 'NaN'),
    completion_xp INTEGER CHECK (completion_xp >= 0),
    CONSTRAINT ck_run_completion CHECK (
        (status = 'ACTIVE' AND ended_at IS NULL AND final_value_usd IS NULL AND completion_xp IS NULL)
        OR (status IN ('WON', 'LOST') AND ended_at IS NOT NULL
            AND final_value_usd IS NOT NULL AND completion_xp IS NOT NULL)
    ),
    CHECK (status <> 'WON' OR current_day = 60),
    CHECK (status <> 'LOST' OR current_day = 60 OR completion_xp = 0)
);

CREATE UNIQUE INDEX ux_sim_one_active_per_user ON simulation_runs (user_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_sim_user_start ON simulation_runs (user_id, started_at DESC);

-- C. Shared catalog and independent markets
CREATE TABLE assets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    ticker VARCHAR(30) NOT NULL UNIQUE CHECK (btrim(ticker) <> ''),
    name VARCHAR(150) NOT NULL CHECK (btrim(name) <> ''),
    description TEXT NOT NULL CHECK (btrim(description) <> ''),
    sector VARCHAR(30) NOT NULL CHECK (sector IN ('TECHNOLOGY', 'ENERGY', 'HEALTHCARE', 'FINANCE', 'CONSUMER_GOODS')),
    risk_level VARCHAR(6) NOT NULL CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH')),
    base_price_usd NUMERIC(20,2) NOT NULL CHECK (base_price_usd > 0 AND base_price_usd <> 'NaN')
);

CREATE TABLE game_asset_states (
    simulation_id UUID NOT NULL REFERENCES simulation_runs(id) ON DELETE CASCADE,
    asset_id UUID NOT NULL REFERENCES assets(id) ON DELETE RESTRICT,
    price_usd NUMERIC(20,2) NOT NULL,
    status VARCHAR(8) NOT NULL DEFAULT 'ACTIVE',
    trend_rate NUMERIC(12,8) NOT NULL CHECK (trend_rate > -1 AND trend_rate <> 'NaN'),
    trend_days_left SMALLINT NOT NULL CHECK (trend_days_left >= 0),
    PRIMARY KEY (simulation_id, asset_id),
    CHECK ((status = 'ACTIVE' AND price_usd > 0 AND price_usd <> 'NaN')
        OR (status = 'BANKRUPT' AND price_usd = 0))
);

CREATE INDEX ix_states_asset ON game_asset_states (asset_id);

CREATE TABLE game_price_history (
    simulation_id UUID NOT NULL,
    asset_id UUID NOT NULL,
    game_day SMALLINT NOT NULL CHECK (game_day BETWEEN 0 AND 60),
    price_usd NUMERIC(20,2) NOT NULL CHECK (price_usd >= 0 AND price_usd <> 'NaN'),
    PRIMARY KEY (simulation_id, asset_id, game_day),
    FOREIGN KEY (simulation_id, asset_id) REFERENCES game_asset_states ON DELETE CASCADE,
    CHECK (game_day > 0 OR price_usd > 0)
);

-- D. Positions and executions
CREATE TABLE holdings (
    simulation_id UUID NOT NULL,
    asset_id UUID NOT NULL,
    quantity NUMERIC(28,6) NOT NULL CHECK (quantity > 0 AND quantity <> 'NaN'),
    average_cost_usd NUMERIC(28,8) NOT NULL CHECK (average_cost_usd >= 0 AND average_cost_usd <> 'NaN'),
    close_price_usd NUMERIC(20,2) CHECK (close_price_usd >= 0 AND close_price_usd <> 'NaN'),
    close_value_usd NUMERIC(20,2) CHECK (close_value_usd >= 0 AND close_value_usd <> 'NaN'),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (simulation_id, asset_id),
    FOREIGN KEY (simulation_id, asset_id) REFERENCES game_asset_states ON DELETE CASCADE,
    CHECK ((close_price_usd IS NULL) = (close_value_usd IS NULL)),
    CHECK (close_price_usd <> 0 OR close_value_usd = 0)
);

CREATE TABLE transactions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    simulation_id UUID NOT NULL,
    asset_id UUID NOT NULL,
    client_request_id UUID NOT NULL,
    progression_data JSONB,
    game_day SMALLINT NOT NULL CHECK (game_day BETWEEN 1 AND 60),
    side VARCHAR(4) NOT NULL CHECK (side IN ('BUY', 'SELL')),
    quantity NUMERIC(28,6) NOT NULL CHECK (quantity > 0 AND quantity <> 'NaN'),
    unit_price_usd NUMERIC(20,2) NOT NULL CHECK (unit_price_usd > 0 AND unit_price_usd <> 'NaN'),
    gross_amount_usd NUMERIC(20,2) NOT NULL CHECK (gross_amount_usd >= 0),
    fee_usd NUMERIC(20,2) NOT NULL CHECK (fee_usd >= 0 AND fee_usd <> 'NaN'),
    realized_pnl_usd NUMERIC(20,2) CHECK (realized_pnl_usd <> 'NaN'),
    executed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (simulation_id, asset_id) REFERENCES game_asset_states ON DELETE CASCADE,
    CONSTRAINT uq_trades_request UNIQUE (simulation_id, client_request_id),
    CHECK (gross_amount_usd = round(quantity * unit_price_usd, 2)),
    CHECK ((side = 'BUY' AND gross_amount_usd >= 1 AND realized_pnl_usd IS NULL)
        OR (side = 'SELL' AND fee_usd <= gross_amount_usd AND realized_pnl_usd IS NOT NULL))
);

CREATE INDEX ix_trades_sim_day ON transactions (simulation_id, game_day DESC, executed_at DESC);
CREATE INDEX ix_trades_position ON transactions (simulation_id, asset_id);

-- E. Completed days
CREATE TABLE portfolio_snapshots (
    simulation_id UUID NOT NULL REFERENCES simulation_runs(id) ON DELETE CASCADE,
    game_day SMALLINT NOT NULL CHECK (game_day BETWEEN 0 AND 60),
    cash_balance_usd NUMERIC(20,2) NOT NULL CHECK (cash_balance_usd >= 0 AND cash_balance_usd <> 'NaN'),
    holdings_value_usd NUMERIC(20,2) NOT NULL CHECK (holdings_value_usd >= 0 AND holdings_value_usd <> 'NaN'),
    locked_capital_usd NUMERIC(20,2) NOT NULL CHECK (locked_capital_usd >= 0 AND locked_capital_usd <> 'NaN'),
    total_value_usd NUMERIC(20,2) NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (simulation_id, game_day),
    CHECK (total_value_usd = cash_balance_usd + holdings_value_usd + locked_capital_usd)
);

CREATE TABLE game_daily_reports (
    simulation_id UUID NOT NULL,
    completed_day SMALLINT NOT NULL,
    client_request_id UUID NOT NULL,
    report_data JSONB NOT NULL CHECK (jsonb_typeof(report_data) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (simulation_id, completed_day),
    UNIQUE (simulation_id, client_request_id),
    CONSTRAINT fk_report_run FOREIGN KEY (simulation_id) REFERENCES simulation_runs(id) ON DELETE CASCADE,
    CONSTRAINT ck_report_day CHECK (completed_day BETWEEN 1 AND 60)
);

CREATE TABLE game_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    simulation_id UUID NOT NULL REFERENCES simulation_runs(id) ON DELETE CASCADE,
    game_day SMALLINT NOT NULL CHECK (game_day BETWEEN 1 AND 60),
    event_type VARCHAR(32) NOT NULL,
    target_asset_id UUID,
    target_sector VARCHAR(30) CHECK (target_sector IN ('TECHNOLOGY', 'ENERGY', 'HEALTHCARE', 'FINANCE', 'CONSUMER_GOODS')),
    effect_pct NUMERIC(12,8) CHECK (effect_pct >= -1 AND effect_pct <> 'NaN'),
    cash_loss_usd NUMERIC(20,2) CHECK (cash_loss_usd >= 0 AND cash_loss_usd <> 'NaN'),
    UNIQUE (simulation_id, game_day),
    FOREIGN KEY (simulation_id, target_asset_id) REFERENCES game_asset_states ON DELETE CASCADE,
    CONSTRAINT ck_event_target CHECK (
        (target_asset_id IS NOT NULL) = (event_type IN ('COMPANY_SUCCESS', 'CORPORATE_SCANDAL', 'BANKRUPTCY'))
        AND (target_sector IS NOT NULL) = (event_type IN ('SECTOR_BOOM', 'SECTOR_CRISIS'))
    ),
    CONSTRAINT ck_event_effect CHECK (
        (event_type = 'UNEXPECTED_EXPENSES' AND cash_loss_usd IS NOT NULL AND effect_pct IS NULL)
        OR (cash_loss_usd IS NULL AND effect_pct IS NOT NULL AND (
            (event_type IN ('ECONOMIC_BOOM', 'SECTOR_BOOM', 'COMPANY_SUCCESS') AND effect_pct > 0)
            OR (event_type IN ('MARKET_CRASH', 'SECTOR_CRISIS', 'CORPORATE_SCANDAL') AND effect_pct > -1 AND effect_pct < 0)
            OR (event_type = 'BANKRUPTCY' AND effect_pct = -1)
        ))
    )
);

-- F. Startup opportunities and capital commitments
CREATE TABLE startup_offers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    simulation_id UUID NOT NULL REFERENCES simulation_runs(id) ON DELETE CASCADE,
    template_code VARCHAR(100) NOT NULL CHECK (btrim(template_code) <> ''),
    category VARCHAR(16) NOT NULL CHECK (category IN ('ESTABLISHED', 'GROWTH', 'MOONSHOT')),
    available_from_day SMALLINT NOT NULL CHECK (available_from_day BETWEEN 1 AND 60),
    available_until_day SMALLINT NOT NULL CHECK (available_until_day BETWEEN available_from_day AND 60),
    UNIQUE (simulation_id, id),
    UNIQUE (simulation_id, available_from_day)
);

CREATE TABLE startup_investments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    simulation_id UUID NOT NULL,
    offer_id UUID NOT NULL UNIQUE,
    client_request_id UUID NOT NULL,
    progression_data JSONB,
    amount_usd NUMERIC(20,2) NOT NULL CHECK (amount_usd BETWEEN 100 AND 3000),
    invested_day SMALLINT NOT NULL CHECK (invested_day BETWEEN 1 AND 60),
    maturity_day SMALLINT NOT NULL CHECK (maturity_day > invested_day AND maturity_day <= 60),
    status VARCHAR(8) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'RESOLVED')),
    outcome VARCHAR(12) CHECK (outcome IN ('SUCCESS', 'PARTIAL_LOSS', 'FAILURE')),
    payout_usd NUMERIC(20,2) CHECK (payout_usd >= 0 AND payout_usd <> 'NaN'),
    FOREIGN KEY (simulation_id, offer_id) REFERENCES startup_offers (simulation_id, id) ON DELETE CASCADE,
    UNIQUE (simulation_id, client_request_id),
    CONSTRAINT ck_investment_resolution CHECK (
        (status = 'ACTIVE' AND outcome IS NULL AND payout_usd IS NULL)
        OR (status = 'RESOLVED' AND outcome IS NOT NULL AND payout_usd IS NOT NULL AND (
            (outcome = 'SUCCESS' AND payout_usd > amount_usd)
            OR (outcome = 'PARTIAL_LOSS' AND payout_usd > 0 AND payout_usd < amount_usd)
            OR (outcome = 'FAILURE' AND payout_usd = 0)
        ))
    )
);

CREATE INDEX ix_investments_due ON startup_investments (simulation_id, maturity_day) WHERE status = 'ACTIVE';

COMMIT;

-- See docs/database.md for transaction boundaries, replay and progression rules.

-- Authentication invariants:
-- 1. Create a session and its initial refresh token atomically.
-- 2. Store only SHA-256 hashes of refresh tokens.
-- 3. Enforce a 365-day absolute session lifetime.
-- 4. Enforce a 30-day sliding refresh token lifetime,
--    capped by the absolute session expiration.
-- 5. Serialize refresh and revocation operations per session
--    by locking the auth_sessions row FOR UPDATE.
-- 6. Rotate refresh tokens atomically.
-- 7. Revoke the session on reuse of a consumed refresh token.
-- 8. Retain consumed tokens until the session expires.
-- 9. Revoke all user sessions on password change.
-- 10. Starting a new run must not affect authentication sessions.
