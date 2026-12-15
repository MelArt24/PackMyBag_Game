# Android game foundation

The Android app uses the existing Compose theme, typed Navigation Compose
destinations, bearer-token refresh and Android Keystore token storage.
Use the game database and seed from the [database setup](../docs/database.md#initialization)
with the connection settings in the [backend README](../backend/README.md).
The [Android authentication guide](../docs/android-auth.md#local-setup) describes
the debug base URL and device setup.

## Game flow

After sign-in or session restoration, the activity-scoped GameViewModel
loads the active run. The documented absence response opens Start Game.
An active run opens Home, including when its cash balance is zero. The
authenticated graph includes Market, Portfolio, Ventures, Transactions,
Milestones, Profile, Settings and Game Result.

The game repository follows the implemented route contracts in the
[API reference](../docs/api.md). The simulator wording in its introduction
and in the older Android guides predates these contracts. Market
prices, equity, venture amounts and quantities use decimal strings on the
wire and BigDecimal in Android. Gameplay displays server day, balances
and outcomes. The market and portfolio history lists use game days.

Game mutations run one at a time. A failed or uncertain create triggers
an active-run lookup before another create is allowed. For an uncertain
Next Day, trade or venture investment, the retry sends the original
request ID and expected day with the original payload. A rejection such
as STALE_DAY reloads the active run and requires a new action. An active
run reload also refreshes screen reads, and mutations refresh permanent
progression. If a known run ends, the server result opens Game Result.
Profile and Milestones load account-scoped progression on sign-in and
offer manual refresh.

Pending mutations, the daily report and the known run ID live in the
activity ViewModel. They survive configuration changes and clear on
logout or run replacement. Process restart restores the active run.
The API provides neither a latest archived-run lookup nor a daily report
lookup by day, so after process death the app can only restore an active
run through the current API.

## Verification

Run `.\gradlew.bat test --console=plain` from this directory. The game
repository and ViewModel tests use simulated HTTP responses. Auth tests
exercise session rotation with a local HTTP server.
