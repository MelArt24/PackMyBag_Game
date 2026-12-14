# PackMyBag Game architecture

## Current implementation

The Kotlin Android client uses Jetpack Compose and Navigation Compose.
Screens collect lifecycle-aware state from ViewModels. Repositories handle
HTTP requests and session storage. Ktor routes authenticate requests and
delegate work to services and repositories backed by PostgreSQL over JDBC.

[Routing.kt](../backend/src/main/kotlin/Routing.kt) registers authentication,
active game lookup and creation, transaction history, profile and achievements.
Trading and portfolio handlers remain in the source tree but are not registered.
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
inside the transaction. MarketInitializer uses a per-run SplittableRandom
stream, sampling the global direction with Day 1 difficulty weights, then
the global rate and duration. Company draws follow ticker order under the
PostgreSQL C collation so catalog UUIDs and insertion order do not affect
the result. Rates use integer steps at the configured decimal scale.

The run insert targets the unique ACTIVE index. A conflict returns no row
and skips asset initialization. The winning transaction batches states at
base prices and copies them to Day 0 history. An unexpected asset count
or write failure rolls back the entire game. The public DTO derives
difficulty from the stored day and uses configured duration and target.
Neither route writes account progress or changes archived games.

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

### Concurrent actions and retries

Trading and Next Day acquire the same simulation-level lock. A trade
checks the active run, expected day, asset status, amount and available cash
or holdings against the server's current game price. Cash, holdings and the
execution record change atomically. Replaying a `client_request_id` must
not execute the trade again. Buys update weighted average cost and partial
sales preserve it.

Next Day commits the entire transition in one PostgreSQL transaction.
This includes market changes, events, payouts, portfolio valuation,
progression and the new day or final result. A retry returns the recorded
outcome without advancing again, rerolling results or duplicating payouts
or XP. The storage design and HTTP contracts remain open.
