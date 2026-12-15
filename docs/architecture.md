# PackMyBag Game architecture

## Current implementation

The Kotlin Android client uses Jetpack Compose and Navigation Compose.
Screens collect lifecycle-aware state from ViewModels. Repositories handle
HTTP requests and session storage. Ktor routes authenticate requests and
delegate work to services and repositories backed by PostgreSQL over JDBC.

[Routing.kt](../backend/src/main/kotlin/Routing.kt) registers authentication,
game creation and lookup, Basic Next Day, market reads, trading, startup investments, transaction history, profile and achievements.
Portfolio and portfolio history are available for active and archived games.
See the [API reference](api.md) for availability and adaptation notes.

### Authentication

Email and password login verifies an Argon2id hash and creates an independent
session. Multiple sessions can coexist for one account. The server signs
HS256 access tokens with a key supplied through configuration. Each JWT
identifies the user (`sub`), session (`sid`) and token (`jti`), with issuer
`packmybag`, audience `packmybag-api`, issue time and expiration.

Access tokens last up to 15 minutes. The server stores SHA-256 hashes of
opaque refresh tokens. Rotation renews the 30-day refresh lifetime within
the session's 365-day limit. Reusing a consumed token revokes that session.
Refresh and logout lock the same session row. Issued access tokens remain
valid until expiry. Keep credentials and raw tokens out of source and logs.

Android keeps the access token in memory and encrypts the refresh token
with an Android Keystore key. See [Android authentication](android-auth.md)
for recovery and navigation.

### Game lifecycle

[Game routes](api.md#5-game-lifecycle) use the JWT subject as the owner.
SimulationService supplies a SecureRandom seed generator and moves JDBC
work to the IO dispatcher. SimulationRepository draws a fresh 64-bit seed
inside the transaction. MarketInitializer uses the same Day 1 trend
generators as the market engine. Catalog tickers must stay stable within
a run. Existing saved trends remain valid, but the old sequential random
stream and the new generator can produce different starts for a seed.

The run insert targets the unique ACTIVE index. A conflict returns no row
and skips asset initialization. The winning transaction batches states at
base prices and copies them to Day 0 history. The same transaction records
the opening portfolio snapshot. An unexpected asset count
or write failure rolls back the entire game. The public DTO derives
difficulty from the stored day and uses configured duration and target.
Neither route writes account progress or changes archived games.

### Daily market calculation

The internal game/market package has no JDBC or HTTP dependencies.
MarketSimulationEngine.resolve takes a seed, the day being completed,
a market state keyed by ticker and optional fractional event modifiers.
It returns closing prices and remaining trends without advancing the
game clock. Next Day generates the completed day's event first. Ordinary
events supply signed modifiers for matching active tickers. Bankruptcy
passes a separate ticker and bypasses price calculation for that asset.

MarketRepository runs JDBC on the IO dispatcher. Under READ COMMITTED,
the shared simulation row lock serializes writers. After checking ownership,
advance replays a matching report or rejects a reused key before checking
status and day. It saves the event, cash, closing trends, prices, history,
portfolio snapshot and report atomically with either the next day or the
final result. Each market read uses one owner-filtered query
and exposes only public fields. See [API contracts](api.md#6-basic-next-day-and-market).

Each local SplittableRandom uses the first eight SHA-256 bytes as a
big-endian long. The UTF-8 key is `market-v1|seed|day|mechanic|ticker`,
with an empty ticker for GLOBAL and separate COMPANY and VOLATILITY
streams per ticker. Global weights follow MarketTrend declaration order.
Rates are sampled in integer steps at the configured rate scale.

A trend with zero days left regenerates before pricing. Each applied
trend consumes one day. Difficulty changes volatility immediately and
affects direction probabilities only at global renewal. For active assets
the engine adds both trend rates, volatility and the supplied effect
(default zero), caps the sum at +/-60%, applies it to the current price,
floors at $0.01 and rounds once to cents with HALF_UP. Bankrupt assets
stay at zero regardless of modifiers.

### Difficulty and random events

The completed day selects one DifficultyStage. The report compares that
stage with the next day's stage without resetting the market or portfolio.
RandomEventEngine uses a dedicated EVENT stream keyed by seed and completed
day. Its draws cannot advance global, company or volatility streams.
The engine checks event probability, then negative probability. It filters
templates by polarity, first day, remaining active targets and bankruptcy
count. Each eligible scope receives its configured weight once, normalized
over the remaining scopes. An empty pool yields no event. This keeps the
polarity probabilities intact when Market Crash is locked or a positive
personal event is unavailable.

Sector selection is uniform over represented active sectors. Company
selection is uniform over active tickers except for bankruptcy. Both lists
are sorted independently of SQL row order. Holdings are never inputs.
From Day 25, with fewer than three bankrupt assets, a negative company
event has a configurable 10% bankruptcy chance. Otherwise it produces
Corporate Scandal. Bankruptcy weights are 1, 3 and 6 for low, medium and
high risk. Permanent BANKRUPT states count toward the cap. Holdings stay
in place and closing history records zero on every subsequent day.

The engine samples inclusive rate ranges in eight-place increments.
Ordinary negative rates receive the stage multiplier and round HALF_UP
to eight places before pricing. Bankruptcy always sets price to zero.
Unexpected Expenses samples cents and deducts at most the locked run's
cash balance. Both special events ignore the negative effect multiplier.
The same JDBC transaction records the realized event, updates balances
and asset status, and captures closing equity before saving the report.
Matching requests return the stored report before generating any event.

### Trading

TradingService and Basic Next Day share Connection.lockSimulation, which
locks the simulation_runs row with SELECT FOR UPDATE. Within a READ COMMITTED
transaction, ownership is checked before reading a stored execution. Its
game_day records the validated expectedDay, so matching retries can return
the original result after a day change or archival. New requests check the
locked day and status before reading game_asset_states by run and asset.
If Next Day committed first, an old-day trade cannot use the new price.

TradeCalculations uses GameConfig and BigDecimal. HALF_UP rounds price,
gross and the fee on rounded gross to cents. BUY divides prior position
cost plus gross and fee by the new share balance, rounding WAC to eight
places. SELL preserves WAC on partial sales and rounds net proceeds minus
the unrounded sold basis to cents. TradingRepository writes cash, upserts
or deletes the holding and inserts the execution in one transaction.
A failure rolls back all three writes. Trading does not advance time.

### Portfolio valuation

The portfolio repository reads one consistent SQL statement per request.
The authenticated owner and optional run ID scope all reads. Each position
joins its asset state by both run and asset ID. Separate aggregates sum
active startup principal and realized sales without multiplying holdings.
The live valuation and closing snapshots share the same BigDecimal calculation.
Each position rounds quantity times price and quantity times WAC separately
to cents with HALF_UP before aggregation. Unrealized P&L subtracts those
amounts without a hypothetical sale fee. Percentage returns round to two
places after multiplication by 100.

Game creation and Next Day pass their existing JDBC connection to the
snapshot writer. Next Day reads the newly written prices before committing,
compares equity with the prior game day and saves the result in the report.
Replay returns that report before any market or snapshot writes. A duplicate
snapshot insert fails the transaction. Trades affect only live valuations.
History reads stored points without generating a live point.

## Planned game architecture

The [GDD](GDD.md) defines game rules and priorities. The following decisions
guide implementation. The full turn cycle is still pending.

- Android sends actions over REST and displays server results. It disables
  Next Day during submission and resynchronizes after an uncertain outcome.
- Ktor handles transport and identity. Server-side game logic validates
  actions and generates a separate market per run from its seed. Persistence
  and external integrations remain separate from rule evaluation.
- A [separate PostgreSQL database](database.md) is authoritative for game
  state. Each account has at most one active run. Finished runs remain
  available as read-only history. Starting again preserves account progress
  and authentication sessions.
- Only Next Day advances time. Prices, transactions, startup maturities
  and portfolio snapshots use game days. No background job advances a run.

### Startup investments

VentureRepository serializes reads and writes on the same simulation row
as trading and Next Day. Ownership precedes run-scoped request replay.
A single joined read covers at most 15 offer windows, keeping the active
count, prior template and immutable receipts consistent. A successful new
order debits cash and inserts ACTIVE principal in one transaction. Existing
portfolio reads include that principal at cost.

Next Day publishes on entry to Days 13, 16, ?, 55. STARTUP_OFFER samples
uniformly from unlocked templates that can mature by Day 60, excluding the
previous template. Three-day windows never overlap. Day 58 has no eligible
term. The last usable day is the earlier of window end and 61 minus term.
Maturity is invested day plus term minus one.

After expenses, before closing valuation, STARTUP_OUTCOME draws once per
due investment using the completed day and the offer start day in the
ticker slot. This keeps outcomes independent of UUID generation, market
events and row order. A guarded ACTIVE update records the outcome and
gross HALF_UP payout. Cash, released principal, new offers, snapshot and
public report commit together. Replay reads the saved report before any
draw or write. Day 60 maturities settle before the final valuation.

### Concurrent actions and retries

Game result evaluation uses the same portfolio equity for trades and day
resolution. On Day 60, closing equity of at least $20,000 wins. A lower
closing equity loses. Equity at or below $100 also loses during an open
day or at an earlier close. Trading evaluates after writing cash, holdings
and the execution under the shared run lock. A startup commitment transfers
cash to locked principal with zero equity change.

Completion freezes holdings and records status, equity and the completion
timestamp in the triggering transaction. The run stops on its current day,
releases the active-run slot, and retains its ledgers and pending investments.
Next Day stores the final result in the replayable report. The result endpoint
reads the archived outcome and counts recorded days and trades in one
owner-filtered query. The result includes the persisted completion bonus.

## Player progression

The achievement engine evaluates the ten seeded game achievements using
server-generated outcomes. Creation evaluates New Beginning. Trades use
the executed side and post-trade equity. Startup investment uses the
persisted commitment and resulting equity. Next Day uses closing equity,
successful settlements, entry into Day 25 or 49, and the final outcome.
Closing Day 60 earns Game Completed. A win also qualifies for First
Victory. The completion bonus is 100 XP for victory, 30 XP for defeat at
the close of Day 60, and zero for early defeat, including during open
Day 60.

The caller lends the engine its JDBC connection. Under the run lock,
progression locks the account's `user_progress` row. The unique
`user_achievements` key and `INSERT ... ON CONFLICT DO NOTHING RETURNING`
ensure only inserted unlocks contribute achievement XP. The guarded
ACTIVE-to-finished update records the completion bonus in the same
transaction as the account XP award. A failure rolls back the action and
its awards together. Levels still derive from lifetime XP using
`50 * L * (L - 1)` as the threshold for level `L`.

Trade and investment rows store the original progression response. Daily
reports already persist their response payload. After ownership validation,
replay returns that stored response before evaluating game rules or awards.
Profile and achievement reads use the authenticated account's persisted
state. The API filters the catalog to game achievement codes and preserves
existing lifetime XP.
