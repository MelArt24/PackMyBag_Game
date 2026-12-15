# PackMyBag Game database

## Initialization

Use a separate, empty PostgreSQL 13+ database. Point GAME_DATABASE_URL at
that database only. From the repository root, run the schema once, then
load the game catalog. Stop if either command fails.

```sh
psql -X -v ON_ERROR_STOP=1 "$GAME_DATABASE_URL" -f database/packmybag_schema.sql
psql -X -v ON_ERROR_STOP=1 "$GAME_DATABASE_URL" -f database/packmybag_seed.sql
```

The [schema](../database/packmybag_schema.sql) creates 17 tables in one
transaction. In PowerShell use "$env:GAME_DATABASE_URL" for the connection
argument. Leave the simulator database, migrations and seeds untouched.

The [game seed](../database/packmybag_seed.sql) loads 20 companies and
10 achievements in a separate transaction. Rerun only the seed to refresh
definitions by ticker and achievement code. It preserves existing IDs,
activation flags, colors, unlocks and run data. It leaves unrelated rows
in place. Verify a fresh database with the following queries.

```sql
SELECT count(*) FROM assets; -- 20
SELECT count(*), sum(xp_reward) FROM achievements; -- 10, 360
```

[Server configuration](../backend/src/main/kotlin/game/config) defines
balance, difficulty, events, startup templates and completion XP.
The game evaluator uses the ten achievement codes in the game seed.
The simulator achievement seed applies to the legacy database.

PostgreSQL is authoritative. The transaction protocols below specify
required backend behavior. The current [API](api.md) still describes
the simulator. See the [GDD](GDD.md) for balance and the
[architecture](architecture.md) for service boundaries.

## Storage conventions

- USD amounts, fees and prices use NUMERIC(20,2), share quantities
  NUMERIC(28,6) and per-share weighted average cost NUMERIC(28,8).
  Use BigDecimal and validate input precision before PostgreSQL rounds it.
- All rates, including market_trend_rate, trend_rate and effect_pct,
  use signed NUMERIC(12,8) fractions. A gain of 1.5% is 0.015,
  a loss of 8% is -0.08 and bankruptcy is -1. The 0.25% fee rate
  is 0.0025. Store the resulting fee in USD.
- Days 1 through 60 are playable. Only price history uses Day 0.
  Timestamps record technical activity. Status and category codes use
  checked VARCHAR values. IDs and request keys are UUIDs unless noted.
- Run-owned records cascade from their parent. Never delete run state
  during normal play, even on bankruptcy. Keep finished runs read-only.
  Account deletion cascades to its runs, sessions and progression.

## Accounts and permanent progression

| Table | Purpose and guarantees |
| --- | --- |
| users | Account identity, nickname, password hash and timestamps. Email is unique case-insensitively. |
| auth_sessions | Independent login sessions with absolute expiry and optional revocation time. |
| refresh_tokens | Unique lowercase SHA-256 hashes, expiry and consumption times. A partial unique index permits one unused token per session. |
| user_progress | One nonnegative lifetime XP counter per account. The backend derives level from XP. |
| achievements | Shared definitions with identity keys, unique codes, XP rewards, display metadata and activation flags. |
| user_achievements | Permanent unlock time keyed by account and achievement. A second unlock cannot insert another row. |

Normalize emails and create progress at registration. Create each session
and its first token atomically. Lock the session FOR UPDATE for rotation
and revocation. Apply a 365-day session limit and 30-day sliding token
expiry capped by the session. Keep consumed hashes until session expiry,
revoke on reuse and revoke all sessions on password change. Starting a
run leaves authentication and account progress intact.

## Runs, market and trading

| Table | Purpose and guarantees |
| --- | --- |
| simulation_runs | Owner, fixed $10,000 initial capital, cash, current day, BIGINT seed and global trend (BULL, BEAR or SIDEWAYS). A partial unique index permits one ACTIVE run per account. ACTIVE requires null ended_at, final_value_usd and completion_xp. WON and LOST require all three. Only Day 60 permits WON. Early losses award zero completion XP. |
| assets | Shared fictional companies with unique ticker, name, description, sector, LOW/MEDIUM/HIGH risk and positive base price. Keep catalog identities stable for archives. |
| game_asset_states | One market entry per run and asset. ACTIVE requires a positive price and BANKRUPT requires zero. Stores company trend and remaining duration. Zero remaining days marks an expired trend. |
| game_price_history | One price per market entry and day. Day 0 holds a positive starting price. Days 1–60 hold closing prices, including zero after bankruptcy. |
| holdings | Current positive share balance and average_cost_usd per market entry. Closing price and value are absent together or frozen together, including zero for bankruptcy. |
| transactions | Immutable BUY/SELL executions with day, server price, quantity, gross, fee and request key. Only sales carry signed realized P&L. History is indexed by run and descending day/time. |

Holdings, executions, price points and company event targets reference
the pair (simulation_id, asset_id) in game_asset_states. A catalog entry
alone cannot authorize a trade or a reference to another run's market.

## Day resolution and startups

| Table | Purpose and guarantees |
| --- | --- |
| portfolio_snapshots | Opening valuation at Day 0 and one closing valuation per completed game_day. Total equity equals cash plus holdings value plus locked startup principal. All components are required. |
| game_daily_reports | Saved Next Day response as a JSONB object, with creation time and request key. One row per run and completed day (1–60), unique request ID per run. References simulation_runs directly. |
| game_events | At most one realized event per run and day. Global effects have no target, sector effects require a sector and company effects require a market entry. Unexpected expenses store only actual cash lost, possibly zero. |
| startup_offers | A template code, category (ESTABLISHED, GROWTH or MOONSHOT) and inclusive availability window per offer. Start days are unique within a run. |
| startup_investments | One commitment per offer, linked by run and offer ID. Principal is $100–3,000. Maturity follows investment and cannot exceed Day 60. ACTIVE has no result. RESOLVED requires SUCCESS above principal, PARTIAL_LOSS strictly between zero and principal, or FAILURE with zero payout. Active maturities have a partial index. |

## Required backend transactions

Constraints enforce row consistency and uniqueness. The server must
ensure completeness, authorize actions and serialize state changes.

1. **Start game.** In one transaction create an ACTIVE Day 1 run with
   $10,000 cash, fresh seed and initialized trends. Populate every market
   entry and Day 0 price from the catalog. Insert the Day 0 cash snapshot and evaluate New Beginning.
   Handle competing starts using the active-run unique index.
2. **Lock and replay.** Begin a transaction and select the requested
   simulation_runs row by ID and authenticated owner FOR UPDATE. Use this
   same lock for trades, investments and Next Day. Look up the request
   before checking current status or day, including after game completion.
   Each operation has its own unique (simulation_id, client_request_id).
   Compare the original arguments and expected day. Return the stored
   execution, investment or report for a matching retry. Reject conflicting
   reuse. For a new request require ACTIVE and the expected current day.
   A stale day with a fresh key must never advance another day.
3. **Trade.** Require an ACTIVE asset and read its locked run's current
   price. Check available cash including commission or sufficient shares.
   SQL requires gross = round(quantity × unit price, 2) and a $1 minimum
   buy. Permit a full sale below $1. Guard zero-cent sales in the backend
   so only a full residual position can be cleared. Charge 0.25% on both
   sides. Include buy fees in WAC, preserve WAC on partial sales, subtract
   sale fees in realized P&L and remove fully sold positions. Write the
   execution, cash, position and any awards together.
4. **Invest.** Validate the template, unlock day, offer window, term,
   cash, unused offer and limit of three active investments. Enforce one
   open offer at a time, including overlapping windows with different
   start days. Debit principal and insert the investment atomically.
   Keep principal locked at cost until maturity. No early exit or fee.
5. **Next Day (full design).** Resolve exactly the current day using its difficulty
   and seeded randomness. Apply event eligibility, targeting, frequency
   and bankruptcy limits. Cap expenses at cash. Apply trend durations,
   volatility, the daily price cap and price floor. Bankruptcy is permanent.
   Write the event if any, market state and closing history. Resolve due
   ACTIVE investments once, crediting the full payout only for rows
   transitioned to RESOLVED. Revalue holdings and remaining commitments,
   insert the snapshot and evaluate the result. Advance by one day or
   freeze closing holdings and finish on the completed day. Save the
   report including awards in the same transaction. Roll back everything
   on failure. No scheduler or other action advances time.
6. **Completion and awards.** Apply the GDD thresholds after payouts.
   Equity at or below $100 before Day 60 loses immediately. Day 60 wins
   at $20,000 or above and otherwise loses. Match final value to the
   closing snapshot. Add completion XP once on transition from ACTIVE
   (100 for victory, 30 for a full-length loss, zero for an early loss).
   Evaluate achievements after creation, financial actions and day
   resolution. Use INSERT ... ON CONFLICT DO NOTHING RETURNING and
   increment lifetime XP only for newly inserted unlocks. Commit all
   awards with their triggering action.

## Integration gaps and open decisions

Game creation requires the seeded catalog of 20 assets.
Trading writes game_day and realized_pnl_usd. History orders by day, timestamp
and transaction ID. Portfolio history orders stored snapshots by game day. The backend
implements Basic Next Day and report replay. Existing game databases
using the snapshot foreign key need [migration 003](../database/migrations/003_basic_next_day.sql)
once before deployment. Then apply [migration 004](../database/migrations/004_portfolio_day_zero.sql)
to allow Day 0 and populate opening balances from initial cash. Fresh schemas
include both changes. Prior reports and missing closing valuations are left
untouched. Next Day writes at most one game_events row before closing
valuation. The signed effect_pct is the applied event component after
difficulty scaling and before the combined daily price cap. Bankruptcy
stores -1 and marks the market entry BANKRUPT. Expenses store the actual
cash debit. Events, closing snapshots, cash, prices and reports commit
atomically with startup settlements, offers, game completion and progression
awards. Apply [migration 005](../database/migrations/005_player_progression.sql)
to existing game databases before deploying the progression backend.
`transactions.progression_data` and `startup_investments.progression_data`
store the original operation award for replay. Earlier executions keep
NULL receipts and earlier game results keep their recorded completion XP.

Trading, portfolio valuations and startup payouts use HALF_UP.
Templates may repeat after an intervening offer. The investment request
key and normalized order fields support replay without a separate table. Balance values are provisional.
Revisit SQL amount checks if the configured limits change.
