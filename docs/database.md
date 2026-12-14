# PackMyBag - Database Design

> This document describes the legacy simulator. For game requirements, see
> [GDD](GDD.md). For endpoints currently registered, see [API Reference](api.md).

## 1. Overview

PackMyBag uses PostgreSQL hosted on [Neon](https://neon.com/) to store user accounts, investment simulations, assets, transactions, and portfolio history.

The database design follows these principles:

- USD is the base currency.
- All supported assets allow fractional purchases.
- Users may have only one active simulation at a time.
- Reset archives previous simulations without deleting their financial history.
- User progression persists across simulation resets.
- Portfolio history uses daily end-of-day snapshots.
- Trading commissions are initially zero but supported by the schema.

The current schema contains 13 tables.

## 2. Database Tables

### 2.1 Users and Progression

| Table | Purpose |
|---|---|
| `users` | User accounts, credentials, and profile information |
| `user_progress` | Persistent experience points (XP) |
| `achievements` | Available achievements and their rewards |
| `user_achievements` | Achievements unlocked by individual users |

Registration creates the account and its one `user_progress` row in the
same transaction. The progress row's primary key is `user_id`. XP and
achievement unlocks persist across simulation changes. Level is derived from
`total_xp` using the [level formula](overview.md#5-achievements--progression).

#### Catalog seed

Run [seed_achievements.sql](../database/seed_achievements.sql) from the repository
root against the initialized Neon database. Set `DATABASE_URL` to the target
database's connection string through your local environment, then run:

```powershell
psql "$env:DATABASE_URL" -v ON_ERROR_STOP=1 -f database/seed_achievements.sql
```

The seed inserts missing codes and preserves all existing catalog rows,
including IDs, rewards, metadata, and activation flags. Existing XP and
unlock timestamps are unaffected. If an existing code differs from the
approved catalog, review it before making any explicit catalog change.
Deployment does not automatically run this script.

#### Atomic unlock and XP increment

An award transaction locks the user's progress row first. It resolves active
catalog rows by code, inserts unlock rows with
`ON CONFLICT (user_id, achievement_id) DO NOTHING`, and obtains rewards only
for the inserted rows. It atomically adds their sum to `total_xp` and updates
`updated_at` in the same transaction. If the transaction aborts, both
changes roll back. Concurrent award transactions serialize per account, while
different accounts can proceed independently. A duplicate changes neither XP
nor timestamps. Deactivating an achievement prevents future awards and keeps
previous unlocks visible. The read includes all active achievements and any
inactive achievements already earned by the account.

#### Manual PostgreSQL verification

Use a disposable initialized PostgreSQL database. Run the seed twice. Compare
`SELECT * FROM achievements ORDER BY code` after each run and confirm all IDs
and values are identical. A fresh catalog contains 14 rows totaling 2040 XP.
Optionally modify a reward on a disposable row before repeating the seed to
verify the existing value is preserved.

1. Register a disposable user. Confirm exactly one progress row at 0 XP.
   Create a simulation and check that `ACCOUNT_OPENED` and 20 XP appear
   together. Check `updated_at` on `user_progress` and `unlocked_at` on the
   joined `user_achievements` row before and after a repeated evaluation.
2. Invoke the service event from a local debugger or test harness twice
   concurrently with the same user and eligible asset. Confirm one
   `LONG_VIEW` unlock and one 20 XP increment. Repeat with two overlapping
   batches through `ProgressionRepository.unlock` for a disposable user, such
   as `FIRST_STEPS, ACTIVE_TRADER` and `FIRST_STEPS, FIRST_SALE`. Expect three
   distinct new unlocks and a combined XP increase of 200. Also check that
   an inactive candidate yields neither an unlock nor XP.
3. Set a disposable user's `total_xp` to PostgreSQL's integer maximum
   (2147483647). Invoke a positive-reward candidate that is still locked.
   The XP update must fail and the inserted unlock must roll back. Inspect
   from a separate connection to confirm the candidate stays locked and
   the XP and update timestamp stay unchanged. Restore the fixture's XP
   before retrying the same candidate and confirming a single award.

### 2.2 Investment Simulations

**Table:** `simulation_runs`

Each record represents one investment simulation.

Important fields:

| Column | Purpose |
|---|---|
| `id` | Unique simulation identifier |
| `user_id` | Simulation owner |
| `initial_cash_usd` | Selected starting balance |
| `cash_balance_usd` | Current available cash |
| `started_at` | Simulation creation time |
| `ended_at` | Simulation completion time |
| `final_value_usd` | Final portfolio valuation when available |

Rules:

- Initial balance must be between $100 and $20,000.
- Cash balance cannot be negative.
- Only one simulation per user may have `ended_at IS NULL`.
- Completed simulations remain stored as historical records.
- Archived simulations are read-only during normal application operations.

The one-active-simulation rule is enforced by a partial unique index on `user_id`.

### 2.3 Asset Catalog and Market Data

| Table | Purpose |
|---|---|
| `asset_types` | Supported asset categories |
| `assets` | Tradable asset definitions |
| `asset_quotes` | Latest stored market quote per asset |

The schema defines five asset categories:

- `STOCK`
- `ETF`
- `CURRENCY`
- `CRYPTO`
- `METAL`

The trading MVP focuses on stocks. The other categories are reserved for
future expansion.

Each asset has a ticker, market identifier, quote currency, unit, and `quantity_step` defining its supported quantity increment.

All asset prices used for trading and valuation are represented in USD.

**Market-data providers:**

- Stocks: Tiingo.
- Cryptocurrencies: provider not yet selected.

The in-memory cache is the primary source of current market prices.
The existing `asset_quotes` table can store one quote per asset UUID.
Bootstrap populates the cache from Tiingo REST. Periodic quote persistence is
deferred until after the MVP.
Asset identity in the catalog is unique by `(type_code, market_code, ticker)`.
The refresh path selects active stocks by UUID and uses a single
`INSERT ... ON CONFLICT (asset_id) DO UPDATE` statement guarded by
`EXCLUDED.quoted_at > asset_quotes.quoted_at`. Equal and older quotes leave
the existing row and its `updated_at` intact. PostgreSQL assigns
`updated_at` on a successful insert or update.

JDBC binds the price and percentage as `BigDecimal`. PostgreSQL applies the
existing `NUMERIC(24,10)` and `NUMERIC(12,6)` column scales. The percentage
and change basis are both null when no valid basis is available. Timestamp
comparisons use the microsecond resolution of PostgreSQL `TIMESTAMPTZ`.

Historical asset prices use a process-local, temporary cache and are never
written to PostgreSQL by the MVP history service.

### 2.4 Holdings

**Table:** `holdings`

Holdings represent the current asset positions within a simulation.

| Column | Purpose |
|---|---|
| `simulation_id` | Associated simulation |
| `asset_id` | Held asset |
| `quantity` | Current quantity |
| `average_cost_usd` | Average acquisition cost per unit |
| `close_price_usd` | Frozen closing price when archived |
| `close_value_usd` | Frozen position value when archived |
| `updated_at` | Last update timestamp |

The composite primary key `(simulation_id, asset_id)` ensures one holding record per asset within a simulation.

Quantities must be positive, and average costs cannot be negative.

The two `close_*` fields must either both be NULL or both contain values.

When a simulation is archived, these fields preserve its final asset valuations where reliable closing prices are available. Archived values must not change during normal application operations.

### 2.5 Transactions

**Table:** `transactions`

Each record represents an executed virtual trade.

| Column | Purpose |
|---|---|
| `id` | Unique transaction identifier |
| `simulation_id` | Associated simulation |
| `asset_id` | Traded asset |
| `client_request_id` | Idempotency identifier |
| `side` | `BUY` or `SELL` |
| `quantity` | Executed quantity |
| `unit_price_usd` | Execution price per unit |
| `gross_amount_usd` | Transaction amount before fees |
| `fee_usd` | Commission, initially zero |
| `executed_at` | Execution timestamp |

The combination `(simulation_id, client_request_id)` must be unique.

A client generates one request identifier for each logical trade and reuses it when retrying the same request.

This prevents repeated network requests from executing duplicate transactions.

Executed transactions are immutable during normal application operations.

#### Financial precision

| Value | PostgreSQL type | Backend convention |
|---|---|---|
| Quantity and quantity step | `NUMERIC(28,12)` | Require exact representation. Requested quantities must be positive multiples of the asset's step. |
| Execution price | `NUMERIC(24,10)` | Round the positive server quote to 10 places using HALF_UP before multiplying. Reject a price that rounds to zero. |
| Average acquisition cost | `NUMERIC(24,10)` | Round the resulting weighted average to 10 places using HALF_UP. |
| Gross amount, fee, and cash balance | `NUMERIC(20,2)` | Round the quantity times the normalized price to cents using HALF_UP. The fee is zero. Cash changes by the rounded gross amount. |

The gross calculation matches `ck_trades_gross_matches`. A trade is
rejected if the gross rounds to zero or any stored value exceeds its
column capacity. Requested quantities with nonzero digits beyond the
supported scale are rejected.

For buys, the backend adds the actual rounded debit to the existing
quantity times its stored average cost, then divides by the new quantity.
On a partial sell the average stays the same. A full sell returns a zero
remaining quantity in the domain, and trade persistence removes that holding
because stored holdings require positive quantities.

#### Live portfolio arithmetic

1. Use persisted quantity (12 places), average acquisition cost (10 places),
   and cash amounts (2 places). Round the cached unit price to 10 places
   using HALF_UP. A price that rounds to zero is unavailable.
2. Multiply quantity by average cost and by normalized price separately.
   Round each product to cents using HALF_UP to get cost basis and market value.
3. Subtract the rounded cost basis from rounded market value for unrealized
   P&L. Sum rounded holding market values, add cash for total value, and
   subtract initial cash for total P&L. An empty sum is `0.00`.
4. Multiply each P&L by 100 before dividing by its basis (the rounded holding
   cost basis or initial cash). Round the division directly to 2 places
   using HALF_UP. A zero denominator yields null.

Missing prices leave cost basis available and suppress price-dependent fields
for that holding and the portfolio aggregates. The live status names match
`portfolio_snapshots.valuation_status`. Portfolio reads write zero snapshots.

### 2.6 Portfolio Snapshots

**Table:** `portfolio_snapshots`

The backend stores one end-of-day portfolio valuation per simulation and
calendar date. Chart retrieval remains planned.

| Column | Purpose |
|---|---|
| `simulation_id` | Associated simulation |
| `snapshot_date` | Valuation date |
| `cash_balance_usd` | Available cash |
| `holdings_value_usd` | Total value of holdings |
| `total_value_usd` | Total portfolio value |
| `valuation_status` | Valuation reliability status |
| `recorded_at` | Record creation timestamp |

The composite primary key `(simulation_id, snapshot_date)` prevents duplicate daily snapshots.

Supported valuation statuses:

- `COMPLETE` means every holding has a fresh usable quote, or the portfolio is empty.
- `STALE_QUOTES` means every holding has a usable quote and at least one is stale.
- `UNAVAILABLE` means at least one holding has no usable quote. The row retains
  the actual cash balance and stores null for holdings value and total value.

The automatic job runs at 23:59 `Europe/Kyiv`, including weekends and holidays.
One statement captures active simulations, cash, and holdings from the same
PostgreSQL statement snapshot, including empty portfolios and holdings in
inactive assets. Quote and database captures occur separately during the
scheduled minute. Trading can change the live portfolio after that database
capture.

Each insert uses a separate transaction and the simulation row's existing
`SELECT ... FOR UPDATE` lock. It rechecks eligibility under the lock and
holds it through commit, so archival either makes the insert skip or follows
the committed insert. `ON CONFLICT DO NOTHING` preserves the first row for the
same simulation and date. `recorded_at` is the database insertion time and can
be after midnight when the underlying capture finished in time.
Missed snapshots stay missing. Initial and live
chart observations are computed for reads and never stored as snapshots.
Historical simulations and their snapshots are preserved.

A simulation reset does not create an additional intraday portfolio snapshot. Its closing valuation is stored separately in `simulation_runs` and `holdings`.

#### Manual PostgreSQL verification

Use a disposable PostgreSQL database with the current schema. Seed active
simulations with an empty portfolio and with a holding in an inactive asset,
plus an archived simulation. Invoke the job in a debugger with a clock fixed
inside the scheduled minute or observe a scheduled execution.

1. Query `portfolio_snapshots` for the execution date. Verify both active
   simulations have a row, the archived simulation has none, and the
   inactive asset's holding participates in valuation. Verify empty holdings
   are worth zero and an unavailable holding produces null aggregate values.
2. Attempt direct inserts in a transaction with an invalid status, non-null
   totals for `UNAVAILABLE`, and inconsistent totals for `COMPLETE`.
   Expect the valuation check to reject each case. Roll back between cases.
3. Run the job again with the same date and changed inputs. Compare the
   complete rows, including `recorded_at`. The original rows should remain.
4. Use a second connection to lock an active simulation row with
   `SELECT ... FOR UPDATE`. Start the job and confirm its insert waits.
   Update `ended_at` and commit in the second connection. Confirm the waiting
   insert skips that run. With the lock order reversed, archival waits for
   the insert transaction to finish.
5. Commit a trade through the normal backend path while the job captures
   portfolios. Check that the captured cash and quantity correspond to the
   same side of the trade commit.

### 2.7 Authentication Sessions and Refresh Tokens

| Table | Purpose |
|---|---|
| `auth_sessions` | Authentication session ownership, expiration, and revocation |
| `refresh_tokens` | Refresh token hashes and rotation history |

A user may have multiple independent authentication sessions.

**Authentication sessions**

| Column | Purpose |
|---|---|
| `id` | Unique session identifier |
| `user_id` | Session owner |
| `created_at` | Session creation time |
| `expires_at` | Absolute session expiration |
| `revoked_at` | Session revocation timestamp, when applicable |

**Refresh tokens**

| Column | Purpose |
|---|---|
| `id` | Unique token identifier |
| `session_id` | Associated authentication session |
| `token_hash` | Unique lowercase hexadecimal SHA-256 hash |
| `created_at` | Token issuance time |
| `expires_at` | Token expiration |
| `used_at` | Token consumption timestamp, when applicable |

Rules:

- Refresh tokens are generated using 256 bits of cryptographically secure randomness.
- Raw refresh tokens must never be stored in the database.
- Sessions have an absolute lifetime of 365 days.
- Refresh tokens have a sliding lifetime of 30 days, capped by session expiration.
- Each session may have at most one unconsumed refresh token, enforced by a partial unique index.
- Token rotation and session revocation must be serialized per session using PostgreSQL row-level locking.
- Reuse of a consumed refresh token revokes its session.
- Consumed tokens are retained until the session expires to support reuse detection.
- Session revocation must be committed before returning an authentication failure.
- Password changes revoke all sessions belonging to the user.
- Simulation resets do not affect authentication sessions.
- Session creation and initial refresh token insertion must be atomic.
- Refresh token state must be rechecked after acquiring the session row lock.
- Consumed token reuse must be detected even if the consumed token has expired, provided its session has not expired or been revoked.
- Token expiration must not exceed the absolute session expiration.

Deleting a user cascades to their authentication sessions. Deleting a session cascades to its refresh token history.

Access tokens are not persisted in PostgreSQL.

## 3. Main Relationships

- One user has one progression record.
- One user can unlock multiple achievements.
- One user can own multiple historical simulations, but only one active simulation.
- One simulation can contain multiple holdings, transactions, and daily snapshots.
- One asset belongs to one asset type.
- One asset has at most one current quote.
- One asset can appear in multiple simulations and transactions.
- One user can have multiple authentication sessions.
- One authentication session can have multiple historical
  refresh tokens, but at most one unconsumed refresh token.

Primary and foreign keys enforce these relationships.

## 4. Transaction Consistency

All operations affecting financial state must be processed by the trusted backend within PostgreSQL transactions.

For buy and sell operations, the backend must:

1. Lock the relevant simulation record to prevent conflicting financial operations.
2. Verify ownership, resolve idempotency, and require an active simulation for a new trade.
3. Validate asset availability, quantity, and execution price.
4. Verify sufficient cash or holdings.
5. Insert the transaction and update the affected financial state atomically.
6. Commit the operation only when all validations and updates succeed.

The backend must also enforce asset quantity increments and applicable trading limits.

Database constraints provide additional protection but do not replace application-level validation.

### Trade locking and idempotency

BUY and SELL execution use a single JDBC connection at PostgreSQL `READ COMMITTED`.
It locks the requested simulation with `SELECT ... FOR UPDATE` and checks
ownership before reading a transaction by `(simulation_id, client_request_id)`.
The original execution is replayed when asset, side, and numeric quantity
match. Replays perform no financial writes.

For a new trade, the asset row is locked with `FOR SHARE` so its eligibility
and quantity step stay stable through commit. For a BUY, the service sums BUY
quantities across all simulations belonging to the user, including archived
runs, over the exchange session's half-open UTC interval. Both sides write
the cash balance, holding change, and transaction before committing. Holding
updates preserve both closing valuation columns. A full SELL deletes the
holding. A financial write failure rolls back the entire trade.

The one-active-run unique index and the simulation row lock serialize
successful BUYs for a user. A subsequent BUY reads the aggregate in a
separate statement after acquiring the lock. Under `READ COMMITTED` it
sees trades committed by the previous lock holder. Future reset code must
lock and recheck the active simulation before measuring or writing any
closing state, archive it, and create its replacement in the same
transaction while retaining the lock until commit. A BUY queued on the
old run can then replay or observe archival, and a BUY on the new run
can see the old run's committed purchases. Future financial writers must
take the simulation lock before touching holdings or transactions.

#### Manual verification against PostgreSQL

Use a disposable local database initialized with `packmybag_schema.sql`.
From a local Kotlin test in the backend module, construct `TradingService`
with a PostgreSQL data source that allows at least three connections. Use a
clock fixed at `2026-11-27T15:00:00Z`, a connected quote cache with a current
USD quote at 10 per share, and a liquidity entry for `2026-11-27` with ADTV
of 1,000. Seed an active NASDAQ stock with quantity step 0.001, one user,
and their active simulation with 500 USD. Call the service directly.

1. **Concurrent allowance.** Launch two BUYs for 6 shares with different
   request IDs and the same simulation. Use a separate JDBC connection to
   hold the simulation row lock while starting both calls, then release it.
   Expect one new trade and one `PURCHASE_ALLOWANCE_EXCEEDED`. Query the
   tables and verify one execution, 440 USD cash, and 6 shares. Archive the
   old run and create another in one transaction under the old run's lock.
   On the new run, verify that a BUY of 4.001 fails and a BUY of 4 succeeds.
2. **Rollback.** On a fresh fixture, add a temporary test constraint using
   `ALTER TABLE transactions ADD CONSTRAINT test_reject_buy CHECK (side <> 'BUY')`.
   Execute an otherwise valid BUY and expect a JDBC exception. From a
   separate connection verify the cash is still 500 USD and both the
   holding and transaction are absent. Drop the test constraint and retry
   the same command. Expect exactly one new execution.
3. **Idempotency.** On a fresh fixture launch two identical BUYs concurrently.
   Expect a new execution and a replay with identical transaction IDs
   and persisted amounts. Archive the run and retry using an after-close
   clock, empty caches, and a numerically equal quantity with a different
   scale. Verify the original transaction is returned and cash, holdings,
   and transaction count stay unchanged. Retry with a changed quantity
   and expect `IDEMPOTENCY_CONFLICT`. Retry as another user and expect
   `SIMULATION_NOT_FOUND`.

### Active portfolio read consistency

The repository binds the authenticated user ID and selects only their active
simulation. One PostgreSQL SELECT joins cash, holdings, and asset metadata
in one statement snapshot, including holdings linked to inactive assets.
An ordinary SELECT acquires no row-level write locks. The trade transaction
commits the cash and holding changes atomically, so the read sees one side
of that commit consistently.

#### Manual portfolio verification against PostgreSQL

1. Use a disposable database initialized from the schema. Create two users,
   give each a distinct active simulation, and give the first user an
   archived simulation and a holding in an inactive asset. Run the repository
   query for each user and verify that only the matching active run is returned,
   that the inactive asset is included, and that an active run without
   holdings still returns its cash row. Try a user with only archived runs
   and expect no rows.
2. Open two database sessions. In the first, begin a transaction and change
   cash and a holding for the same run. Before commit, use the repository
   SELECT from the second session with the first user's ID bound. Expect
   the old cash and old holding with no wait on the row write locks.
3. Commit in the first session. Run the SELECT again at READ COMMITTED and
   expect the new cash and new holding. When repeated reads overlap the
   commit, each result must match either the complete old state or the
   complete new state.

## 5. Simulation Reset and Archival

Reset is an atomic operation.

The backend must:

1. Lock and validate the active simulation.
2. Preserve final holding valuations where reliable prices are available.
3. Record the final portfolio value when it can be determined.
4. Set `ended_at` to archive the simulation.
5. Create a new active simulation with the selected initial balance.

Previous transactions, holdings, and daily snapshots remain unchanged.

User XP and achievements are not reset.

## 6. Data Integrity and Security

- Monetary values use PostgreSQL `NUMERIC` types rather than floating-point types.
- User passwords are hashed using Argon2id with individually generated random salts.
- Password hashes and raw authentication tokens must never be exposed through API responses or logs.
- Email uniqueness is enforced case-insensitively.
- Database credentials are stored securely in the backend environment.
- Android clients never connect directly to PostgreSQL.
- Normal application operations must not modify archived financial records.
- Account deletion is a separate lifecycle operation and may remove associated records according to the defined foreign-key rules.

## 7. Open Decisions

- Database migration tooling and versioning.
- Neon connection pooling and connection limits.
- Backup and recovery policies.
- Historical asset-price storage, if required later.
- Detailed account deletion and data retention policies.
- Expired authentication session and refresh token cleanup scheduling.

## 8. Related Documentation

- [Project Overview](overview.md) - product requirements and business rules.
- [System Architecture](architecture.md) - system components and interactions.
- [PostgreSQL Schema](../database/packmybag_schema.sql) - SQL schema definition.
- [API Reference](api.md) - HTTP endpoints and client-facing contracts.
- [Authentication Sessions Migration](../database/migrations/002_auth_sessions.sql)

This document describes the agreed database model. Schema changes must remain consistent with the application's business rules.
