# PackMyBag - System Architecture

> This document describes the legacy simulator. For game requirements, see
> [GDD](GDD.md). For endpoints currently registered, see [API Reference](api.md).

## 1. Overview

PackMyBag is designed as a client-server investment simulation system.

The Android application provides the user interface, while the backend will manage accounts, simulations, trading operations, and persistent data.

All financial operations use virtual funds. No real trades are executed.

**Current status:** The Android application and Ktor backend are under
development. PostgreSQL integration, registration, login, token refresh, and
logout are implemented. The backend can initialize its in-memory stock
quote cache using Tiingo REST and WebSocket updates and evaluate quote
freshness and US equity sessions. The authenticated trade route supports
BUY and SELL execution. Cloud deployment remains planned.

## 2. High-Level Architecture

```text
Android Application
        |
        | HTTPS / JSON
        v
   Backend API
        |
        +---- PostgreSQL Database
        |
        +---- External Market Data API
```

The Android client communicates with the backend through an API.

The backend is responsible for enforcing business rules, managing persistent state, and integrating external market data.

## 3. System Components

### 3.1 Android Application

**Technology:** Kotlin, Jetpack Compose, Material 3, Navigation Compose.

Responsibilities:

- Display screens and navigation.
- Collect and validate user input.
- Present portfolio, holdings, market data, and transaction history.
- Register users, sign in, refresh sessions, and revoke the current session
  through the backend. See [Android authentication setup](android-auth.md).
- Handle loading, error, and unavailable-data states.

The Android client must not be the authoritative source for balances, holdings, or completed transactions.

The Android app is a single Gradle module, `:app`. Under
`com.am24.packmybag`, authentication is organized into these packages:

| Package | Responsibility |
|---|---|
| `presentation.auth` | Compose sign-in and registration screens and `AuthViewModel` |
| `domain` | `AuthRepository` interface and authentication state and error types |
| `data.auth` | HTTP client, repository implementation, and encrypted refresh-token storage |
| `navigation` | Selects the navigation graph based on session state |

`PackMyBagApplication` owns the shared authentication repository and market
quotes repository. `MainActivity` passes the shared authentication repository
to its ViewModels through factories.

#### Android market quote stream

The active simulation flow requests market quotes through the application.
Process lifecycle events stop the stream in the background and restore demand
in the foreground. Navigation and configuration changes share the same
repository and connection. Authentication session changes clear the cache.

The Ktor CIO client uses the configured backend URL, translates HTTP(S) to
WS(S), and sets the current bearer token on the upgrade. Ktor handles
WebSocket control frames. The repository applies the first snapshot and each
subsequent update atomically to a state keyed by asset ID. Wire decimal
strings become `BigDecimal` values before reaching the domain model.
Connection and synchronization status accompany the quote data. Cached prices
remain visible during reconnects with stale status and trading disabled.

After transport or protocol failures, retries use exponential backoff from 1
to 60 seconds. A connection synchronized for at least 30 seconds resets the
retry delay. Authentication rejections use the same serialized token rotation
as REST requests. A second rejection before synchronization ends recovery
for that token. Each connection requires its own initial snapshot. See the
[wire contract](api.md#game-data-integration).

#### Android asset catalog and details

Asset destinations use authenticated REST requests for static metadata. The
category screen loads one list per destination and filters ticker and name
locally. The details destination takes a UUID and loads that asset directly.
Both destination ViewModels merge metadata with the application-scoped
quote flow by UUID, so quote updates leave REST requests independent. The
ViewModels clear their displayed asset state when the authentication session
changes.

During stream interruptions, the catalog remains available and retained
prices are labeled stale. The details controls require a synchronized
stream, a fresh quote, an open market, and server-reported market eligibility.
See the [asset catalog endpoint reference](api.md#game-data-integration).

#### Android trade execution

The Buy and Sell forms validate the quantity increment and show an estimated
gross amount from the existing quote stream. Android sends the asset UUID,
active simulation UUID, side, quantity, and an idempotency UUID through the
shared authenticated HTTP client. The trade result displays the server's
persisted quantity, execution price, gross amount, fee, and execution time.
See the [trading endpoint reference](api.md#game-data-integration).

The activity-scoped trading ViewModel retains one unresolved request across
navigation and configuration changes. While execution is unconfirmed, new
orders are blocked and the user can explicitly resend the original payload
even when the quote stream is offline or the market is closed. The server
checks for a persisted execution before validating a new order. Pending
requests are held in memory and cleared when the authenticated session
changes or the activity's ViewModel is destroyed.

After execution or replay, the simulation ViewModel updates the shared cash
balance through the active simulation endpoint. A failed balance refresh
leaves the previous balance in shared state and shows a warning alongside the
successful receipt. The trade request is never repeated to refresh cash.

#### Android portfolio and transaction history

Home and Portfolio share an activity-scoped snapshot from
[the portfolio endpoint](api.md#game-data-integration). Portfolio refreshes on
entry, on demand, and every 30 seconds while its navigation entry is
resumed. The app displays server valuations and marks stale quotes,
unavailable values, and failed refreshes. Sell uses the latest known
position for a preliminary quantity check and fetches the portfolio when
the form opens. The backend validates the actual position at execution.

History uses [the transactions endpoint](api.md#132-list-transactions) and
shows the stored execution values. Load more requests the next 20 records.
The app retains server ordering, deduplicates transaction IDs, and advances
the offset by the number of rows received before deduplication. New trades
from other sessions can shift offsets. Refresh starts over at offset zero.

Confirmed executions and successful replays refresh the portfolio and
restart any previously loaded history independently of the trade result.
Session and simulation changes discard cached data and pending responses.

### 3.2 Backend Service

**Status:** Under development.

**Technology:** Kotlin, Ktor, Netty, JVM 21, PostgreSQL
JDBC, HikariCP, kotlinx.serialization.

Responsibilities:

- User authentication and authorization.
- Simulation creation, reset, and archival.
- Buy and sell transaction processing.
- Portfolio and holdings management.
- Market-data retrieval and validation.
- Achievement and progression management.
- Portfolio snapshot generation.

Business rules affecting financial state must be enforced on the server.

#### Asset catalog and live quotes

The authenticated asset catalog reads active metadata directly from
PostgreSQL using the application's connection pool. Catalog requests support
filtering by type and searching by ticker or name. Asset UUIDs identify
listings across the catalog and the quote stream. Quantity increments come
from the catalog's stored decimal values.

Current quotes come from the shared in-memory market quote cache and reach
Android through the quote WebSocket. Catalog queries read metadata tables
only and require no provider requests or subscriptions. See the
[asset catalog endpoints](api.md#game-data-integration) and
[quote stream contract](api.md#game-data-integration).

### 3.3 PostgreSQL Database

Hosting: Neon (managed PostgreSQL).

PostgreSQL is hosted on Neon and serves as the persistent storage for PackMyBag.

The backend accesses the database through a secure connection. Database credentials must remain on the server and must never be embedded in the Android application.

PostgreSQL will store:

- User accounts.
- Investment simulations.
- Asset information.
- Holdings and transactions.
- Daily portfolio snapshots.
- Achievements and user progression.
- Authentication sessions and refresh token hashes.

Historical simulations and their financial records must be preserved after a reset.

Detailed schema definitions belong in `database.md`.

### 3.4 External Market Data Provider

The `TiingoClient` fetches US equity quotes from Tiingo's 24x5 Consolidated
Real-time REST API using `getQuote(ticker)` or `getQuotes(tickers)`. It reads
`TIINGO_API_TOKEN` from the environment and sends it in the Authorization
header. Callers reuse one Ktor CIO client and close it at the end of its
lifetime. The client applies a 3-second connect timeout and a 10-second
request timeout. Provider errors surface as `TiingoException`.

The in-memory `MarketQuoteCache` is the primary source of current market
prices. `MarketDataService.bootstrap(cache)` loads active USD NASDAQ and
NYSE stocks from PostgreSQL, releases the database connection, and fetches
their initial quotes in one REST request. It matches quotes by normalized
ticker and updates the cache by asset UUID. Invalid or missing rows allow
partial initialization. The result reports updated, retained, and missing
asset IDs. Provider and database failures propagate to the caller for retry.
The cache accepts strictly newer prices. Previous closes are ordered by close
date and then by the REST quote timestamp. A single immutable cache entry
combines both values per asset. MarketQuoteCache.getQuote(assetId) derives
the percentage from that entry and preserves the price timestamp and source.

The client maps `tngoLast` to a USD `BigDecimal` and converts the quote's
offset timestamp to an `Instant`. It reports percentage change to six
decimal places when Tiingo provides a positive official `prevClose` and
a valid `prevDate`. Tiingo can publish the same day's official close
starting at 8 p.m. Eastern. A missing or invalid closing price or date
leaves both change fields null.
[Tiingo API documentation](https://www.tiingo.com/documentation/equity-realtime-stock-data)

`MarketDataService.refreshQuote(assetId)` looks up the active stock by UUID,
fetches a quote using the catalog ticker, checks the ticker in the response,
and delegates storage to `MarketDataRepository`. The MVP supports the
seeded USD stock markets (NASDAQ and NYSE). The database reads and writes
run on `Dispatchers.IO` and the lookup connection is closed before the Tiingo
request. Refresh reports whether the quote was stored, skipped because it
was equal or older, or failed because of the asset, provider, quote, or
database.

The internal `TiingoWebSocketClient` subscribes to Tiingo's consolidated
US equity reference prices at threshold level 6 using `TIINGO_API_TOKEN`.
It emits USD `MarketPriceUpdate` values with normalized tickers and UTC
instants. The collector owns one connection per client instance. Cancelling
collection releases the socket and HTTP client. WebSocket ping/pong checks
connection liveness even when prices are quiet. Transient failures trigger
automatic resubscription with exponential backoff capped at 60 seconds.
Authentication and subscription rejections terminate collection.
[Tiingo WebSocket documentation](https://www.tiingo.com/documentation/websockets/equity-realtime-stock-data)

Run `.\gradlew.bat tiingoWebSocket` from `backend/` with the token in the
environment to observe AAPL, MSFT, and NVDA updates during feed hours.
The stream runs on demand and has no persistence consumer.


Run `./gradlew bootstrapStockQuotes` from `backend/` (or
`.\gradlew.bat bootstrapStockQuotes` on Windows) with `TIINGO_API_TOKEN`,
`DB_JDBC_URL`, `DB_USERNAME`, and `DB_PASSWORD` in the environment. The task
prints initialized quotes, previous closes when available, and missing asset IDs.
The `tiingoQuote` and `refreshStockQuote` diagnostics remain available.
The latter uses the existing `asset_quotes` repository for manual storage.
Periodic persistence of current quotes is deferred until after the MVP.

Ktor starts one background synchronization job per application using the
existing database pool. The job builds its ticker subscription from the
active supported stock catalog at startup. Restart the application to pick up
catalog changes. Initial REST bootstrap runs alongside the shared WebSocket
subscription. REST also runs after a confirmed resubscription and on a
60-minute timer by default. Set MARKET_DATA_REFRESH_INTERVAL_MINUTES to a positive
integer to change the timer.

One REST worker coalesces pending refresh requests and waits at least
30 seconds after a synchronization cycle before starting the next one.
Transient REST errors receive up to two retries with backoff. HTTP 429
waits for Retry-After or defaults to 60 seconds. Partial batches preserve
available cached values. The Ktor shutdown lifecycle cancels the worker and
stream and releases the Tiingo clients. Synchronization writes to memory.

`MarketDataService.currentQuote` reads the latest valid cached quote and
evaluates freshness on demand. The maximum age defaults to 120 seconds
(inclusive) and is configurable with `MARKET_DATA_MAX_QUOTE_AGE_SECONDS`.
Missing or invalid quotes are `UNAVAILABLE` and carry no price. Future-dated
updates are discarded. Valid quotes remain available for display and become
`STALE` when too old, when the WebSocket subscription is unhealthy, or when
the asset's quote has yet to be confirmed after a reconnect. A valid update
or REST resynchronization must confirm the current price for each asset.
A REST request that began on an earlier connection cannot confirm prices
for the new connection. Only `FRESH` quotes are eligible under this policy.

`TradingSessionPolicy` independently reports the regular session status for
supported US-listed stocks and ETFs. Both buys and sells must eventually
require an open session and a fresh quote. The regular session runs weekdays
from 09:30 inclusive until 16:00 exclusive in `America/New_York`, with
daylight saving handled by the time zone. Scheduled holidays are closed
and scheduled early closures end the session at 13:00 Eastern. Quote
collection and display run independently of session hours.

The local calendar covers 2026 and 2027. Outside those years, the policy
reports `CALENDAR_UNAVAILABLE` and trading must be rejected. Before the
coverage ends, verify and add the next year's holidays and early closes
and update the boundary tests. Apply schedule revisions through code
updates. Sources are the [NYSE schedule](https://www.nyse.com/trade/hours-calendars),
[Nasdaq 2026 schedule](https://www.nasdaq.com/holidayandtradinghours), and
[Nasdaq 2027 calendar](https://www.nasdaq.com/docs/2027-trading-calendar).

### Backend-to-Android quote streaming

One application-scoped broadcaster serves the authenticated quote WebSocket.
It loads active asset IDs and tickers from PostgreSQL at startup and samples
the current quote state through MarketDataService. It uses the shared
in-memory quote cache, QuoteFreshnessPolicy, and TradingSessionPolicy.
The broadcast loop performs no database or provider requests. Each
connection consumes the same Tiingo ingestion stream indirectly through
the cache. Restart the application to pick up active-catalog changes.

The sampling interval defaults to 1,000 milliseconds and can be overridden
with the positive integer MARKET_DATA_BROADCAST_INTERVAL_MILLIS. A sample
includes policy-derived statuses, so time-based eligibility changes can
produce updates without new prices. Each cycle publishes at most one batch
containing changed quote states. The broadcaster registers each session and
queues its snapshot under the same lock used for publishing, so subsequent
batches follow the snapshot in order.

Each session has a bounded queue. The broadcaster never waits for a client
write. A full queue disconnects that client, which can reconnect to obtain
a new snapshot. Ktor applies heartbeats, and the session has a separate
write deadline and access-token deadline. During shutdown the broadcaster
stops, discards per-session queues, and cancels its sampling job. Ktor
closes the WebSocket connections. See [API Reference](api.md#game-data-integration)
for the wire protocol.

### Historical equity prices

`HistoricalPriceService` resolves active assets through the catalog and
releases the database connection before requesting Tiingo data. It uses the
same regular-session policy as market data and trading. Historical session
dates are covered from November 1, 2025 through December 31, 2027. Trading
eligibility continues to use 2026 and 2027. Requests that need dates outside
historical coverage fail explicitly. The 2025 holiday and early-close dates
follow the [published NYSE schedule](https://ir.theice.com/press/news-details/2024/NYSE-Group-Announces-2025-2026-and-2027-Holiday-and-Early-Closings-Calendar/default.aspx).

History uses the application-scoped `TiingoClient` created by the market data
lifecycle. Intraday uses the [consolidated prices endpoint](https://www.tiingo.com/documentation/equity-realtime-stock-data)
with `startDate`, `endDate`, and `resampleFreq`. Daily uses the
[EOD prices endpoint](https://www.tiingo.com/documentation/end-of-day)
with `startDate` and `endDate`. Both use Raw Close. The same request
gate accounts for quotes, ADTV, and history using the existing request spacing,
rolling quota, and upstream 429 cooldowns. History waits at most 12 seconds
for its interactive operation, including quota wait and HTTP, and issues no
automatic provider retries. An upstream 429 applies the shared cooldown.
The lifecycle owns the history service and its client through shutdown.

The in-memory history cache uses the asset ID, ticker, period, and inclusive
date window. It shares a single in-flight fetch per key and retains up to
256 successful results with least-recently-used eviction. Up to 256 distinct
loads can be in flight. TTL starts at fetch completion. Expired entries and
superseded windows for the requested asset and period are removed on access. Provider
failures are retriable by a subsequent request. EOD data can be published
after session close, so a daily series fetched soon after close may lack the
latest date until refresh. The authenticated asset history route delegates
to this application-scoped service. See the
[API contract](api.md#game-data-integration) for boundaries, intervals,
and TTLs.

Cryptocurrency provider selection remains planned.

## 4. Core Data Flows

### 4.1 Authentication

PackMyBag uses email and password authentication with short-lived JWT access tokens and rotating opaque refresh tokens.

Detailed endpoint definitions, request and response models, HTTP status codes,
and client integration requirements are documented in [API Reference](api.md).

Passwords are verified against existing Argon2id hashes without modifying the
submitted password. Successful login creates a session and its initial refresh
token in a single database transaction.

**Access tokens**

- Format: signed JWT.
- Lifetime: up to 15 minutes.
- Transmitted using the `Authorization: Bearer` header.
- Contain `sub` (user UUID), `jti` (unique token UUID), `iss` (`packmybag`),
  `aud` (`packmybag-api`), `iat` (issued-at time), `exp` (expiration), and
  `sid` (authentication session UUID). Rotation keeps the same `sid` and
  issues a new `jti`.
- Are validated by the backend without persisting individual access tokens.
- JWTs are signed using HS256.
- The signing key must contain at least 256 bits of
  cryptographically secure randomness.
- The signing key is supplied through an environment
  variable and must never be hardcoded.
- The backend must validate the signature, issuer,
  audience, expiration, and required identity claims.
- Missing or invalid signing configuration must prevent
  production startup.

**Refresh tokens**

- Generated using 256 bits of cryptographically secure randomness.
- Stored securely on the Android client.
- Persisted as SHA-256 hashes on the backend.
- Rotated after every successful refresh request.
- Have a sliding lifetime of 30 days.

**Session lifecycle**

1. Successful login creates an independent authentication session and issues a token pair.
2. Refresh requests validate the session and atomically consume the current refresh token before issuing a new token pair.
3. Reuse of a consumed refresh token revokes the associated session.
4. Logout revokes the current session. Logout and refresh serialize on the
   same session row lock. The client clears its session tokens after logout.
5. Password changes revoke all sessions belonging to the user.
6. Expired or revoked sessions require reauthentication.

Sessions have a maximum lifetime of 365 days. Token expiration must not exceed the absolute session expiration.

Multiple concurrent sessions per user are supported. Simulation resets do not affect authentication sessions.

Previously issued access tokens remain valid until their expiration after
session revocation.

The Android client must serialize refresh requests to avoid unintended token reuse. Under strict rotation, a lost refresh response may require reauthentication.

Android uses a ViewModel and a domain repository interface for authentication.
The data layer owns HTTP requests, token rotation, and secure storage. The
access token stays in memory. The refresh token is encrypted using an Android
Keystore key and stored in the app's no-backup directory, scoped to the
configured API URL. Android restores the session with a refresh on cold
start and refreshes near access-token expiry when returning to the
foreground or before logout.

All authentication requests must use HTTPS in production. Passwords, raw tokens, and signing secrets must never be written to logs.

Invalid login credentials must produce a generic authentication failure regardless of whether the email exists.

Registration, login, refresh, and logout are implemented. Password-change
session revocation remains planned.

### 4.2 Buy or Sell Operation

The `trading` package calculates market-order amounts, cash, holdings,
weighted average cost, and the remaining stock purchase allowance. It takes
decimal values as inputs and has no HTTP, database, or provider dependencies.
See the [financial precision rules](database.md#financial-precision).

The authenticated [trade endpoint](api.md#game-data-integration) validates the
HTTP request and passes the JWT subject and trade command to the service.
It returns the persisted execution. The service uses the existing database
pool and the same application-scoped caches as market data synchronization.

`TradingService.execute` accepts the authenticated user ID separately
from the trade command. It locks the requested simulation and verifies
ownership before looking up the request ID. An identical replay returns
the original immutable transaction and a replay flag, including after
archival or market close. Conflicting reuse of the request ID fails.

A new trade requires an active simulation and a supported active stock.
After taking the database locks, the service captures one execution
instant for the exchange calendar, quote freshness, liquidity lookup,
and persisted timestamp. Quotes and liquidity are read from the
application caches, so execution makes no provider HTTP requests.
Execution uses virtual USD and zero fees. Slippage tolerance is outside
the MVP.

The backend's application-scoped stock liquidity cache supplies ADTV and
the initial purchase limit by asset UUID during the applicable regular
session. Entries include the target session, coverage dates, and calculation
time. A missing entry prevents a BUY. A SELL does not depend on this cache.
Liquidity data is kept in memory.

The background worker loads supported active US stocks at startup and
refreshes on trading days at 07:00 America/New_York, after the previous
session's EOD publication window. It retries transient requests and retries
incomplete refreshes on a bounded schedule. The quote and liquidity workers
share a serial Tiingo REST request budget and honor rate-limit cooldowns.
The worker uses the same exchange calendar as regular-session trade checks.

For each ticker, approximately 45 calendar days of Tiingo EOD data supply
the 20 calendar-verified sessions strictly before the target session. The
worker validates adjusted volumes against raw volume and split factors
through the previous completed session. Incomplete or inconsistent
history leaves the limit unavailable. ADTV is the exact mean of the
validated volumes. The initial allowance is 1% of ADTV, rounded down to
the asset's quantity step.

The MVP uses Tiingo EOD history alone. A split effective in the target
session may be absent from the completed history, so that session's limit
can use the prior share denomination. For example, a 1-for-10 reverse
split can make an otherwise valid limit ten times too high, while a
2-for-1 split can make it half as high. If Tiingo adjusts the history
before publishing the corresponding split factor, validation may make
the limit unavailable for that session. Restoring target-session
verification requires a corporate-actions feed available before the open.

BUY execution sums successful purchases per user, asset, and session
across both active and archived simulations using PostgreSQL transaction
history. Sales do not restore allowance. BUY checks the remaining allowance
and cash. SELL checks the held quantity and credits sale proceeds. A partial
sale preserves the weighted average acquisition cost, and a full sale
deletes the holding. Both sides write the balance, holding change, and
immutable transaction atomically. See the [database locking protocol and manual
verification](database.md#trade-locking-and-idempotency).

### 4.3 Portfolio Retrieval

The backend exposes authenticated portfolio retrieval through
[`GET /portfolio`](api.md#game-data-integration). Android integration is implemented.

1. Android requests the active portfolio on screen entry, after a successful
   trade, on manual refresh, and every 30 seconds while the screen is active.
2. One read-only SQL statement scoped to the authenticated user reads the
   active simulation, cash, holdings, and asset metadata together.
3. The service captures one evaluation time and reads the requested quote
   states under the shared cache lock. Retrieval makes zero provider requests.
4. The service applies the [portfolio rounding rules](database.md#live-portfolio-arithmetic)
   and produces the valuations described in the
   [portfolio response contract](api.md#game-data-integration).

The cache retains last known prices on disconnection and marks them stale.
During market closure, freshness still depends on age and connection
confirmation. Portfolio valuation runs independently of the trading calendar.
A restart clears in-memory prices. The runtime repopulates the cache through
market synchronization for supported active stocks, without loading prices
from `asset_quotes`. Holdings outside that coverage can remain unavailable.

The portfolio history service reads the authenticated user's active
simulation, cash, holdings, and date-filtered daily snapshots in a read-only
PostgreSQL `REPEATABLE READ` transaction. Both queries see the same database
snapshot. The service evaluates shared in-memory quotes once using the same
instant for the Kyiv date range and live valuation. It combines the stored
daily valuations with the simulation's initial cash and live valuation.
Unavailable totals remain chart gaps.

The backend runs the daily portfolio snapshot job at 23:59
Europe/Kyiv every calendar day, including weekends and holidays. One
application-scoped coroutine starts on Ktor's ApplicationStarted event and
is cancelled on ApplicationStopping. It runs dates sequentially and
recomputes the next local execution using Java Time and Kyiv time-zone rules.
An in-flight JDBC operation can finish during cancellation.

Startup or a delayed wake-up within the scheduled minute can run that
day's job. Once midnight passes, a missed execution is skipped.
The run fixes the Kyiv date and captures the database state and shared
in-memory quotes during that minute, with one quote evaluation instant.
If capture finishes after midnight, the job discards it. If capture finishes
in time, writes may finish after midnight with the original date. A missed
or failed snapshot leaves a gap and the scheduler continues on future dates.

Snapshot valuation uses the same pricing and rounding rules as the live
portfolio, without a trading-session requirement. The quote cache limits
coverage, particularly after a restart and for assets outside market
synchronization. Each backend replica runs its own scheduler. The database
keeps the first successful insert for each simulation and date.
See the [portfolio history contract](api.md#game-data-integration)
and [snapshot persistence rules](database.md#26-portfolio-snapshots).

[`GET /transactions`](api.md#132-list-transactions) reads the authenticated
user's active simulation and a page of its executions in one read-only
SQL statement. It joins catalog metadata to the stored execution values
independently of holdings, asset activity, and the market quote cache.

### Android historical charts

Android uses [Vico Compose 2.4.3](https://github.com/patrykandpatrick/vico/releases/tag/v2.4.3)
for historical line charts and keeps the existing portfolio allocation
chart. The version catalog pins Vico, which declares minSdk 23. The app keeps
its existing SDK configuration. Core library desugaring supplies
the Java Time APIs used by the charts on API 24 and 25.

The asset details screen places Price history between the quote header
and asset metadata. It loads `1D` by default and also offers `1W`, `1M`,
and `1Y`. The portfolio screen places Portfolio performance above
allocation, P&L, and holdings. It loads `1W` by default and also offers
`1M`, `1Y`, and `ALL`. Both charts use the authenticated
[history endpoints](api.md#game-data-integration) and the existing token
refresh. The app keeps only the selected result for each chart in memory.
Asset history refreshes on entry, asset or period changes, and user request.
The portfolio chart also refreshes after a successful trade or replay.
While Portfolio is resumed, the app checks for Kyiv date changes every
30 seconds and refreshes stored history on rollover.

Asset intraday observations use provider instants displayed in
America/New_York. The 1D chart labels the actual exchange session date,
including when the endpoint returns the prior session. Daily asset
observations keep exchange calendar dates as date labels. Both charts
space observations evenly by their response order. The distance between
points therefore does not encode elapsed time. Intraday lines break
between sessions and when a time gap exceeds the requested bar cadence.
Daily asset charts connect available exchange sessions in provider order.
Asset values use raw close, so splits and dividends may affect comparisons.

Portfolio observations preserve the API order, including multiple
observations on one Europe/Kyiv calendar date. Only consecutive complete
daily snapshots are joined. Missing dates and unavailable totals break the
line. Stale valuations are isolated amber points, and initial and live
observations are isolated and identified in markers. The initial and live
markers use their actual timestamps, while snapshots keep their stored
calendar dates. The ordinary 30-second portfolio refresh can replace the
live point when it has a newer server valuation timestamp on the same
Kyiv date for the same simulation. The update copies the server total
and valuation status, including an unavailable total. A new date needs a
history refresh because it can change period membership. Chart coordinates
use floating-point values at render time, while markers use decimal values.

Temporary request failures can display the last successful matching result
with an outdated message. Retry is available manually after any server
cooldown. The chart shares the history endpoints' provider coverage and
snapshot availability. WebSocket data continues to drive the existing quote
header and trading UI.

### 4.4 Simulation Reset

1. The user requests a reset and selects a new starting balance.
2. The backend archives the active simulation.
3. The backend creates a new simulation.
4. User progression remains unchanged.
5. Previous simulations remain accessible in read-only mode.

### 4.5 Account Progression

The achievement engine evaluates server-side facts and passes eligible codes
to the progression repository. PostgreSQL supplies catalog IDs, active flags,
and rewards. Unlocks and XP belong to the account.

| Trigger | Conditions evaluated |
|---|---|
| Successful simulation creation | First simulation |
| Committed BUY or SELL | Account activity and current diversification, return, and duration |
| Daily portfolio capture at 23:59 Europe/Kyiv | Return and duration at capture time |
| Authenticated `GET /profile` or `GET /achievements` | Currently verifiable account activity, diversification, return, and duration |
| Valid `ASSET_HISTORY_VIEWED` event with `1Y` | One-year chart view |

Trade and simulation callbacks run after their transactions complete. Replays
skip the callback. Callback failures are logged without user identifiers and
leave committed operation responses successful. Cancellation propagates.
Snapshot checks use the same in-memory portfolio capture as the scheduled
snapshot, independently of insert results. Snapshot writes finish before
progression checks run. Historical snapshot data is excluded from awards.
Only COMPLETE valuations qualify for return achievements. Duration can
qualify with stale or missing quotes. Valuation reuses the portfolio
calculator and the shared quote cache, and quote stream updates do not trigger
progression checks.

The one-year chart event uses the historical service's active asset eligibility
rules (USD stocks on NASDAQ or NYSE). Actual viewing and nonempty display are
client-reported. Event processing makes no Tiingo request. Refresh cannot
recover a transient diversification or return condition that is no longer
true. The [database design](database.md#21-users-and-progression) describes
the award transaction and seed procedure. Apply the existing achievement
catalog seed before testing the progression endpoints against Neon. See the
[Progression API reference](api.md#15-profile-and-progression) for HTTP contracts.

#### Android progression

An Activity-scoped ViewModel owns the profile, achievement catalog, and
notification queue. It uses the authenticated session ID from the existing
token refresh infrastructure. Session changes cancel outstanding work and
clear account state. The ViewModel serializes progression requests and
coalesces refreshes. A successful mutation during a refresh schedules a
follow-up read so the transaction can be observed. Profile and catalog
failures keep their own status and last valid data for that session.

The initial refresh starts as soon as credentials become active, including
during first-simulation setup. The app refreshes after successful simulation
creation, trade execution (including replay), and progression events.
Profile and Milestones request missing or failed data on entry and provide
manual refresh. A single 30-second poll runs while the Android process is
in the foreground and authenticated. Market quote updates are independent.

Profile uses server progression and the existing active-portfolio state
and Vico history. It is also accessible during initial simulation setup
and shows when there is no active simulation. Milestones presents the
server-visible catalog, including previously unlocked inactive achievements.

The asset details screen reports a one-year view after a successful matching
history response has a usable observation and its Vico plot is visible on
the resumed destination. Eligibility is checked again before submitting
queued work. The ViewModel limits submissions to one in flight per session,
suppresses duplicates after acceptance or a known LONG_VIEW unlock, and
allows manual retry for temporary failures. The server handles valid
duplicate events idempotently.

Initial successful reads establish an in-memory baseline without replaying
existing unlocks or levels. Explicit event unlocks enter the queue even if
a baseline read has failed. Catalog comparisons use stable achievement
codes. Counts can delay a level banner when the profile and catalog
disagree, so the catalog can supply achievement banners first. The global
host displays each item for about four seconds and opens Milestones on an
achievement tap. Its state survives destination changes and the transition
into the main app after simulation creation.

See [Android progression verification](android-progression.md) for the
manual checks and MVP delivery limitations.

## 5. Architectural Principles

- **Server authority:** The backend is authoritative for financial state and trading decisions.
- **Data consistency:** Trading and simulation lifecycle operations must preserve database consistency.
- **Idempotency:** Repeated trade requests must not produce duplicate executions.
- **Separation of concerns:** UI, business rules, persistence, and external integrations should remain logically separated.
- **Secure communication:** Client-server communication must use HTTPS.
- **Failure handling:** External service failures must not corrupt simulation state.
- **Historical integrity:** Completed simulations and transaction records must remain preserved.

## 6. Infrastructure

The backend is planned for deployment on Google Cloud.

PostgreSQL is hosted on Neon, independently of the backend infrastructure.

Stock market data is provided by Tiingo. The cryptocurrency market-data provider has not yet been selected.

Monitoring, backup policies, deployment automation, and infrastructure capacity will be defined as development progresses.

## 7. Open Architectural Decisions

- API endpoint structure and versioning.
- Cryptocurrency market-data provider and caching policy.
- Background jobs for portfolio snapshots and market-data updates.
- Neon database backup, recovery, and connection management policies.
- Monitoring, logging, and deployment automation.

These decisions must be documented when finalized rather than assumed in advance.

## 8. Related Documentation

- [Project Overview](overview.md) — product requirements and business rules.
- [Database Design](database.md) — database schema and persistence rules.
- [API Reference](api.md) — HTTP endpoints and client-facing contracts.

This document describes the intended architecture and should be updated as implementation decisions are finalized.
